package com.itismob.s01.group01.tripfit.prototype;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Where a day's stored forecast label came from: the built-in sample, the live API or the user. */
public final class WeatherSource {

    public static final String SAMPLE = "";
    public static final String LIVE = "live";
    public static final String MANUAL = "manual";

    /** A live day older than this is no longer shown as live (mirrors the currency rate cache). */
    public static final long STALE_AFTER_MS = 12L * 60L * 60L * 1000L;
    /** Fetch time of a day that was never fetched, or was stored before fetch times existed. */
    public static final long UNKNOWN_TIME = 0L;

    private WeatherSource() { }

    /**
     * Source of day {@code day} (1-based). A doc saved before sources existed (labels but no source
     * list) counts a label that differs from the sample fallback as the user's own pick.
     */
    public static String at(List<String> labels, List<String> sources, int day) {
        if (labels == null || day < 1 || day > labels.size()) {
            return SAMPLE;
        }
        if (sources == null || sources.isEmpty()) {
            return isFallbackLabel(labels, day) ? SAMPLE : MANUAL;
        }
        if (day > sources.size()) {
            return SAMPLE;
        }
        String source = sources.get(day - 1);
        return LIVE.equals(source) || MANUAL.equals(source) ? source : SAMPLE;
    }

    /** True when a live day fetched at {@code fetchedAtMs} should no longer be labelled live. */
    public static boolean isStale(long fetchedAtMs, long nowMs) {
        return fetchedAtMs <= UNKNOWN_TIME || nowMs - fetchedAtMs >= STALE_AFTER_MS;
    }

    /** Source of every day that has a stored label, in order. */
    public static List<String> effective(List<String> labels, List<String> sources) {
        int count = labels == null ? 0 : labels.size();
        List<String> result = new ArrayList<>(count);
        for (int day = 1; day <= count; day++) {
            result.add(at(labels, sources, day));
        }
        return Collections.unmodifiableList(result);
    }

    private static boolean isFallbackLabel(List<String> labels, int day) {
        String fallback = WeatherPlanning.conditionAt(Collections.emptyList(), day).storedLabel;
        return fallback.equals(labels.get(day - 1));
    }
}
