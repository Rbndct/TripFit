package com.itismob.s01.group01.tripfit.prototype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.prototype.WeatherPlanning.Condition;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class WeatherCodesTest {

    private static void assertMaps(Condition expected, int... codes) {
        for (int code : codes) {
            assertEquals("code " + code, Optional.of(expected), WeatherCodes.toCondition(code));
        }
    }

    @Test
    public void codes0To3MapToClear() {
        assertMaps(Condition.CLEAR, 0, 1, 2, 3);
    }

    @Test
    public void fogDrizzleRainAndShowersMapToRain() {
        assertMaps(Condition.RAIN, 45, 48, 51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82);
    }

    @Test
    public void snowMapsToRain() {
        assertMaps(Condition.RAIN, 71, 73, 75, 77, 85, 86);
    }

    @Test
    public void thunderstormCodesMapToStorm() {
        assertMaps(Condition.STORM, 95, 96, 99);
    }

    @Test
    public void unknownCodesMapToEmpty() {
        for (int code : new int[]{-1, 4, 44, 46, 49, 50, 58, 60, 68, 70, 78, 79, 83, 84, 87, 94, 97, 98, 100}) {
            assertFalse("code " + code, WeatherCodes.toCondition(code).isPresent());
        }
    }

    // ---- alignToTripDays ----

    private static final List<String> DATES = Arrays.asList("2026-12-01", "2026-12-02", "2026-12-03");

    @Test
    public void alignKeysByZeroBasedTripDayIndex() {
        Map<Integer, Condition> aligned = WeatherCodes.alignToTripDays("2026-12-02", 2,
                DATES, Arrays.asList(0, 61, 95));

        assertEquals(2, aligned.size());
        assertEquals(Condition.RAIN, aligned.get(0));
        assertEquals(Condition.STORM, aligned.get(1));
    }

    @Test
    public void alignSkipsDaysOutsideTheForecastWindow() {
        Map<Integer, Condition> aligned = WeatherCodes.alignToTripDays("2026-12-03", 4,
                DATES, Arrays.asList(0, 61, 95));

        assertEquals(Map.of(0, Condition.STORM), aligned);
    }

    @Test
    public void alignSkipsNullAndUnknownCodesAndNullDates() {
        Map<Integer, Condition> aligned = WeatherCodes.alignToTripDays("2026-12-01", 3,
                Arrays.asList("2026-12-01", null, "2026-12-03"),
                Arrays.asList(null, 61, 78));

        assertTrue(aligned.isEmpty());
        Map<Integer, Condition> partial = WeatherCodes.alignToTripDays("2026-12-01", 3,
                DATES, Arrays.asList(0, null, 99));
        assertEquals(Map.of(0, Condition.CLEAR, 2, Condition.STORM), partial);
    }

    @Test
    public void alignToleratesRaggedArrays() {
        assertEquals(Map.of(0, Condition.CLEAR), WeatherCodes.alignToTripDays("2026-12-01", 3,
                DATES, Collections.singletonList(0)));
        assertEquals(Map.of(0, Condition.CLEAR), WeatherCodes.alignToTripDays("2026-12-01", 3,
                Collections.singletonList("2026-12-01"), Arrays.asList(0, 61, 95)));
    }

    @Test
    public void alignReturnsEmptyForBlankMalformedOrNullInputs() {
        List<Integer> codes = Arrays.asList(0, 61, 95);
        assertTrue(WeatherCodes.alignToTripDays("", 3, DATES, codes).isEmpty());
        assertTrue(WeatherCodes.alignToTripDays(null, 3, DATES, codes).isEmpty());
        assertTrue(WeatherCodes.alignToTripDays("12/01/2026", 3, DATES, codes).isEmpty());
        assertTrue(WeatherCodes.alignToTripDays("2026-12-01", 0, DATES, codes).isEmpty());
        assertTrue(WeatherCodes.alignToTripDays("2026-12-01", 3, null, codes).isEmpty());
        assertTrue(WeatherCodes.alignToTripDays("2026-12-01", 3, DATES, null).isEmpty());
    }
}
