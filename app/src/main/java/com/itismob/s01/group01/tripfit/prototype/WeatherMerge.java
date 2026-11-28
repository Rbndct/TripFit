package com.itismob.s01.group01.tripfit.prototype;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Pure merge of a live forecast into the stored per-day labels; never touches manual picks. */
public final class WeatherMerge {

    /** Immutable merge result; {@code changed} is false when labels and sources are as before. */
    public static final class Merged {
        private final List<String> labels;
        private final List<String> sources;
        private final boolean changed;

        Merged(List<String> labels, List<String> sources, boolean changed) {
            this.labels = labels;
            this.sources = sources;
            this.changed = changed;
        }

        public List<String> labels() {
            return labels;
        }

        public List<String> sources() {
            return sources;
        }

        public boolean changed() {
            return changed;
        }
    }

    private WeatherMerge() { }

    /**
     * Writes each live condition (keyed by 0-based day index) over the sample and live days, padding
     * missing earlier days with the sample fallback. Inputs are left untouched.
     */
    public static Merged merge(List<String> labels, List<String> sources,
                               Map<Integer, WeatherPlanning.Condition> live) {
        List<String> outLabels = new ArrayList<>(labels);
        List<String> outSources = new ArrayList<>(WeatherSource.effective(labels, sources));
        boolean changed = false;
        for (Map.Entry<Integer, WeatherPlanning.Condition> entry : new TreeMap<>(live).entrySet()) {
            int index = entry.getKey();
            if (index < 0) {
                continue;
            }
            while (outLabels.size() <= index) {
                outLabels.add(WeatherPlanning.conditionAt(outLabels, outLabels.size() + 1).storedLabel);
                outSources.add(WeatherSource.SAMPLE);
            }
            if (WeatherSource.MANUAL.equals(outSources.get(index))) {
                continue;
            }
            String label = entry.getValue().storedLabel;
            if (!label.equals(outLabels.get(index)) || !WeatherSource.LIVE.equals(outSources.get(index))) {
                outLabels.set(index, label);
                outSources.set(index, WeatherSource.LIVE);
                changed = true;
            }
        }
        return new Merged(Collections.unmodifiableList(outLabels),
                Collections.unmodifiableList(outSources), changed);
    }
}
