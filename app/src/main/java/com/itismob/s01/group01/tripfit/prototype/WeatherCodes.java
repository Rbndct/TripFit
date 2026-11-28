package com.itismob.s01.group01.tripfit.prototype;

import com.itismob.s01.group01.tripfit.prototype.WeatherPlanning.Condition;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Pure WMO weather-code mapping and forecast-to-trip-day alignment. */
public final class WeatherCodes {

    private WeatherCodes() { }

    /** Maps a WMO code to a planning condition; snow counts as rain. Unknown codes yield empty. */
    public static Optional<Condition> toCondition(int code) {
        if (code >= 0 && code <= 3) {
            return Optional.of(Condition.CLEAR);
        }
        if (code == 45 || code == 48 || inRange(code, 51, 57) || inRange(code, 61, 67)
                || inRange(code, 80, 82) || inRange(code, 71, 77) || code == 85 || code == 86) {
            return Optional.of(Condition.RAIN);
        }
        if (code == 95 || code == 96 || code == 99) {
            return Optional.of(Condition.STORM);
        }
        return Optional.empty();
    }

    /**
     * Matches forecast dates to trip days. Keys are 0-based day indexes; days with no forecast,
     * a null date or a null/unknown code are left out.
     */
    public static Map<Integer, Condition> alignToTripDays(String startIso, int tripDays,
                                                          List<String> dates, List<Integer> codes) {
        Map<Integer, Condition> aligned = new HashMap<>();
        if (dates == null || codes == null || tripDays < 1) {
            return aligned;
        }
        Map<String, Integer> indexByDate = new HashMap<>();
        for (int day = 1; day <= tripDays; day++) {
            String iso = TripDates.isoForDay(startIso, day);
            if (iso.isEmpty()) {
                return aligned;
            }
            indexByDate.put(iso, day - 1);
        }
        int count = Math.min(dates.size(), codes.size());
        for (int i = 0; i < count; i++) {
            String date = dates.get(i);
            Integer code = codes.get(i);
            Integer index = date == null ? null : indexByDate.get(date);
            if (index != null && code != null) {
                toCondition(code).ifPresent(condition -> aligned.put(index, condition));
            }
        }
        return aligned;
    }

    private static boolean inRange(int code, int low, int high) {
        return code >= low && code <= high;
    }
}
