package com.itismob.s01.group01.tripfit.prototype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.prototype.WeatherPlanning.Condition;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

public class PrototypeStoreWeatherTest {

    private InMemoryKeyValueStorage storage;
    private PrototypeStore store;

    @Before
    public void setUp() {
        storage = new InMemoryKeyValueStorage();
        store = PrototypeStore.forStorage(storage);
    }

    private PrototypeStore reload() {
        return PrototypeStore.forStorage(storage);
    }

    @Test
    public void newTripHasNoWeatherSources() {
        assertTrue(store.weatherSource("t1").isEmpty());
    }

    @Test
    public void manualPickMarksThatDayManualAndPadsEarlierDaysAsSample() {
        store.setForecastCondition("t1", 3, Condition.STORM);

        assertEquals(Arrays.asList("Clear", "Rain", "Storm"), store.weather("t1"));
        assertEquals(Arrays.asList("", "", "manual"), store.weatherSource("t1"));
    }

    @Test
    public void manualPickKeepsOtherDaysSources() {
        store.applyLiveForecast("t1", Map.of(0, Condition.RAIN, 1, Condition.STORM));

        store.setForecastCondition("t1", 1, Condition.CLEAR);

        assertEquals(Arrays.asList("manual", "live"), store.weatherSource("t1"));
    }

    @Test
    public void liveForecastFillsDaysAndReportsChange() {
        assertTrue(store.applyLiveForecast("t1", Map.of(0, Condition.RAIN, 1, Condition.STORM)));

        assertEquals(Arrays.asList("Rain", "Storm"), store.weather("t1"));
        assertEquals(Arrays.asList("live", "live"), store.weatherSource("t1"));
    }

    @Test
    public void sameLiveForecastAgainReportsNoChange() {
        Map<Integer, Condition> live = Map.of(0, Condition.RAIN);
        store.applyLiveForecast("t1", live);

        assertFalse(store.applyLiveForecast("t1", live));
    }

    @Test
    public void liveForecastNeverOverwritesManualPick() {
        store.setForecastCondition("t1", 1, Condition.STORM);

        store.applyLiveForecast("t1", Map.of(0, Condition.CLEAR));

        assertEquals(Arrays.asList("Storm"), store.weather("t1"));
        assertEquals(Arrays.asList("manual"), store.weatherSource("t1"));
    }

    @Test
    public void emptyLiveForecastChangesNothing() {
        assertFalse(store.applyLiveForecast("t1", Collections.emptyMap()));
        assertTrue(store.weather("t1").isEmpty());
    }

    @Test
    public void sourcesSurviveReload() {
        store.applyLiveForecast("t1", Map.of(0, Condition.RAIN));
        store.setForecastCondition("t1", 2, Condition.STORM);

        PrototypeStore fresh = reload();

        assertEquals(Arrays.asList("Rain", "Storm"), fresh.weather("t1"));
        assertEquals(Arrays.asList("live", "manual"), fresh.weatherSource("t1"));
    }

    @Test
    public void legacyDocumentWithoutSourcesInfersManualFromLabels() {
        storage.putString("trip.t1", "{\"weather\":[\"Storm\",\"Rain\"]}");

        PrototypeStore fresh = reload();

        assertEquals(Arrays.asList("manual", ""), fresh.weatherSource("t1"));
        fresh.applyLiveForecast("t1", Map.of(0, Condition.CLEAR, 1, Condition.CLEAR));
        assertEquals(Arrays.asList("Storm", "Clear"), fresh.weather("t1"));
    }

    @Test
    public void nullSourceListInJsonIsTreatedAsMissing() {
        storage.putString("trip.t1", "{\"weather\":[\"Clear\"],\"weatherSource\":null}");

        assertEquals(Arrays.asList(""), reload().weatherSource("t1"));
    }

    @Test
    public void nullEntriesInStoredSourceListBecomeSample() {
        storage.putString("trip.t1",
                "{\"weather\":[\"Clear\",\"Rain\"],\"weatherSource\":[null,\"live\"]}");

        assertEquals(Arrays.asList("", "live"), reload().weatherSource("t1"));
    }

    @Test
    public void liveDaysRecordWhenTheyWereFetched() {
        long[] now = {1_000L};
        PrototypeStore timed = PrototypeStore.forStorage(storage, () -> now[0]);

        timed.applyLiveForecast("t1", Map.of(0, Condition.RAIN, 1, Condition.STORM));

        assertEquals(Arrays.asList(1_000L, 1_000L), timed.weatherFetchedAt("t1"));
    }

    @Test
    public void refetchingTheSameForecastRefreshesTheFetchTime() {
        long[] now = {1_000L};
        PrototypeStore timed = PrototypeStore.forStorage(storage, () -> now[0]);
        timed.applyLiveForecast("t1", Map.of(0, Condition.RAIN));

        now[0] = 9_000L;
        boolean changed = timed.applyLiveForecast("t1", Map.of(0, Condition.RAIN));

        assertFalse(changed);
        assertEquals(Arrays.asList(9_000L), timed.weatherFetchedAt("t1"));
    }

    @Test
    public void manualAndSampleDaysHaveNoFetchTime() {
        long[] now = {1_000L};
        PrototypeStore timed = PrototypeStore.forStorage(storage, () -> now[0]);
        timed.setForecastCondition("t1", 2, Condition.STORM);
        timed.applyLiveForecast("t1", Map.of(0, Condition.CLEAR, 1, Condition.CLEAR));

        assertEquals(Arrays.asList(1_000L, WeatherSource.UNKNOWN_TIME), timed.weatherFetchedAt("t1"));
    }

    @Test
    public void fetchTimesSurviveReload() {
        PrototypeStore timed = PrototypeStore.forStorage(storage, () -> 4_000L);
        timed.applyLiveForecast("t1", Map.of(0, Condition.RAIN));

        assertEquals(Arrays.asList(4_000L), reload().weatherFetchedAt("t1"));
    }

    @Test
    public void legacyLiveDayWithoutAFetchTimeReadsAsUnknown() {
        storage.putString("trip.t1", "{\"weather\":[\"Rain\"],\"weatherSource\":[\"live\"]}");

        assertEquals(Arrays.asList(WeatherSource.UNKNOWN_TIME), reload().weatherFetchedAt("t1"));
    }
}
