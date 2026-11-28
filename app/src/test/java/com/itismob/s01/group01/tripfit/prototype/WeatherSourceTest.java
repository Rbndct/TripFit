package com.itismob.s01.group01.tripfit.prototype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class WeatherSourceTest {

    private static final List<String> NONE = Collections.emptyList();

    @Test
    public void readsTheStoredSourcePerDay() {
        List<String> labels = Arrays.asList("Clear", "Rain", "Storm");
        List<String> sources = Arrays.asList("live", "manual", "");

        assertEquals(WeatherSource.LIVE, WeatherSource.at(labels, sources, 1));
        assertEquals(WeatherSource.MANUAL, WeatherSource.at(labels, sources, 2));
        assertEquals(WeatherSource.SAMPLE, WeatherSource.at(labels, sources, 3));
    }

    @Test
    public void daysBeyondTheLabelsAreSample() {
        assertEquals(WeatherSource.SAMPLE, WeatherSource.at(Arrays.asList("Clear"), Arrays.asList("live"), 2));
        assertEquals(WeatherSource.SAMPLE, WeatherSource.at(NONE, NONE, 1));
        assertEquals(WeatherSource.SAMPLE, WeatherSource.at(Arrays.asList("Clear"), Arrays.asList("live"), 0));
    }

    @Test
    public void shortSourceListMakesTheExtraDaysSample() {
        List<String> labels = Arrays.asList("Clear", "Storm", "Rain");

        assertEquals(WeatherSource.MANUAL,
                WeatherSource.at(labels, Collections.singletonList("manual"), 1));
        assertEquals(WeatherSource.SAMPLE,
                WeatherSource.at(labels, Collections.singletonList("manual"), 2));
        assertEquals(WeatherSource.SAMPLE,
                WeatherSource.at(labels, Collections.singletonList("manual"), 3));
    }

    @Test
    public void unknownOrNullSourceValueIsSample() {
        List<String> labels = Arrays.asList("Storm", "Storm");

        assertEquals(WeatherSource.SAMPLE, WeatherSource.at(labels, Arrays.asList("bogus", null), 1));
        assertEquals(WeatherSource.SAMPLE, WeatherSource.at(labels, Arrays.asList("bogus", null), 2));
    }

    @Test
    public void legacyLabelDifferingFromTheFallbackIsManual() {
        // Fallback for day 1 is Clear, day 2 is Rain, day 3 is Clear.
        List<String> labels = Arrays.asList("Storm", "Rain", "Rain");

        assertEquals(WeatherSource.MANUAL, WeatherSource.at(labels, NONE, 1));
        assertEquals(WeatherSource.SAMPLE, WeatherSource.at(labels, NONE, 2));
        assertEquals(WeatherSource.MANUAL, WeatherSource.at(labels, NONE, 3));
    }

    @Test
    public void legacyCheckTreatsNullSourcesLikeEmpty() {
        assertEquals(WeatherSource.MANUAL, WeatherSource.at(Arrays.asList("Storm"), null, 1));
        assertEquals(WeatherSource.SAMPLE, WeatherSource.at(Arrays.asList("Clear"), null, 1));
    }

    @Test
    public void effectiveCoversEveryLabel() {
        assertEquals(Arrays.asList("manual", "", ""),
                WeatherSource.effective(Arrays.asList("Storm", "Rain", "Clear"),
                        Collections.singletonList("manual")));
        assertEquals(Collections.emptyList(), WeatherSource.effective(NONE, NONE));
    }

    @Test
    public void liveDayIsFreshJustUnderTwelveHours() {
        long fetched = 1_000_000L;

        assertFalse(WeatherSource.isStale(fetched, fetched + WeatherSource.STALE_AFTER_MS - 1));
    }

    @Test
    public void liveDayIsStaleAtTwelveHours() {
        long fetched = 1_000_000L;

        assertTrue(WeatherSource.isStale(fetched, fetched + WeatherSource.STALE_AFTER_MS));
    }

    @Test
    public void liveDayWithoutAFetchTimeIsStale() {
        assertTrue(WeatherSource.isStale(WeatherSource.UNKNOWN_TIME, 5_000L));
    }
}
