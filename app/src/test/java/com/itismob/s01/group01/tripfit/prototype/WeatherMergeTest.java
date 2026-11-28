package com.itismob.s01.group01.tripfit.prototype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.prototype.WeatherPlanning.Condition;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public class WeatherMergeTest {

    private static final List<String> NONE = Collections.emptyList();

    @Test
    public void liveDaysFillEmptyForecastAndPadEarlierDaysAsSample() {
        WeatherMerge.Merged merged = WeatherMerge.merge(NONE, NONE, Map.of(2, Condition.STORM));

        // Day 1 and 2 fall back to Clear, Rain; day 3 is the live Storm.
        assertEquals(Arrays.asList("Clear", "Rain", "Storm"), merged.labels());
        assertEquals(Arrays.asList("", "", "live"), merged.sources());
        assertTrue(merged.changed());
    }

    @Test
    public void manualDaysAreNeverOverwritten() {
        List<String> labels = Arrays.asList("Storm", "Clear");
        List<String> sources = Arrays.asList("manual", "");

        WeatherMerge.Merged merged = WeatherMerge.merge(labels, sources,
                Map.of(0, Condition.CLEAR, 1, Condition.RAIN));

        assertEquals(Arrays.asList("Storm", "Rain"), merged.labels());
        assertEquals(Arrays.asList("manual", "live"), merged.sources());
    }

    @Test
    public void legacyManualDaysAreProtectedAndKeptManual() {
        WeatherMerge.Merged merged = WeatherMerge.merge(Arrays.asList("Storm", "Rain"), NONE,
                Map.of(0, Condition.CLEAR, 1, Condition.CLEAR));

        assertEquals(Arrays.asList("Storm", "Clear"), merged.labels());
        assertEquals(Arrays.asList("manual", "live"), merged.sources());
    }

    @Test
    public void unchangedForecastReportsNoChange() {
        List<String> labels = Arrays.asList("Rain", "Clear");
        List<String> sources = Arrays.asList("live", "live");

        WeatherMerge.Merged merged = WeatherMerge.merge(labels, sources,
                Map.of(0, Condition.RAIN, 1, Condition.CLEAR));

        assertFalse(merged.changed());
        assertEquals(labels, merged.labels());
        assertEquals(sources, merged.sources());
    }

    @Test
    public void sameLabelButSampleSourceCountsAsChanged() {
        WeatherMerge.Merged merged = WeatherMerge.merge(Arrays.asList("Clear"), Arrays.asList(""),
                Map.of(0, Condition.CLEAR));

        assertTrue(merged.changed());
        assertEquals(Arrays.asList("live"), merged.sources());
    }

    @Test
    public void emptyForecastChangesNothing() {
        List<String> labels = Arrays.asList("Storm");

        WeatherMerge.Merged merged = WeatherMerge.merge(labels, NONE, Collections.emptyMap());

        assertFalse(merged.changed());
        assertEquals(labels, merged.labels());
    }

    @Test
    public void daysOutsideTheForecastKeepTheirSource() {
        WeatherMerge.Merged merged = WeatherMerge.merge(Arrays.asList("Clear", "Rain", "Clear"),
                Arrays.asList("live", "", "live"), Map.of(1, Condition.STORM));

        assertEquals(Arrays.asList("live", "live", "live"), merged.sources());
        assertEquals(Arrays.asList("Clear", "Storm", "Clear"), merged.labels());
    }

    @Test
    public void inputsAreNotMutated() {
        List<String> labels = new ArrayList<>(Arrays.asList("Clear"));
        List<String> sources = new ArrayList<>(Arrays.asList(""));

        WeatherMerge.merge(labels, sources, Map.of(0, Condition.STORM, 2, Condition.RAIN));

        assertEquals(Arrays.asList("Clear"), labels);
        assertEquals(Arrays.asList(""), sources);
    }
}
