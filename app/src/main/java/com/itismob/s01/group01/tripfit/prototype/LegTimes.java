package com.itismob.s01.group01.tripfit.prototype;

import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Live leg minutes (from a routing service) keyed by rounded coordinates and mode. Directions and
 * modes are separate entries. Thread-safe: written from a network thread, read from the UI thread.
 */
public final class LegTimes {
    /** Read side used by the planner: live minutes for a leg when known. */
    public interface Lookup {
        OptionalInt minutes(double fromLat, double fromLng, double toLat, double toLng, TravelMode mode);
    }

    private static final double SCALE = 1e5;
    private static final LegTimes SHARED = new LegTimes();

    private final Map<Key, Integer> entries = new ConcurrentHashMap<>();

    /** The app-wide cache; tests should use their own instance. */
    public static LegTimes shared() { return SHARED; }

    /** Read-only view for the planner (a class cannot implement its own nested interface). */
    public Lookup asLookup() { return this::minutes; }

    public OptionalInt minutes(double fromLat, double fromLng, double toLat, double toLng, TravelMode mode) {
        Integer value = entries.get(new Key(fromLat, fromLng, toLat, toLng, mode));
        return value == null ? OptionalInt.empty() : OptionalInt.of(value);
    }

    /** Stores a leg; non-positive minutes are ignored so the estimate stays in force. */
    public void put(double fromLat, double fromLng, double toLat, double toLng, TravelMode mode, int minutes) {
        if (minutes <= 0) return;
        entries.put(new Key(fromLat, fromLng, toLat, toLng, mode), minutes);
    }

    public void clear() { entries.clear(); }

    public int size() { return entries.size(); }

    private static final class Key {
        private final long fromLat, fromLng, toLat, toLng;
        private final TravelMode mode;

        Key(double fromLat, double fromLng, double toLat, double toLng, TravelMode mode) {
            this.fromLat = round(fromLat);
            this.fromLng = round(fromLng);
            this.toLat = round(toLat);
            this.toLng = round(toLng);
            this.mode = mode;
        }

        private static long round(double degrees) { return Math.round(degrees * SCALE); }

        @Override public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Key)) return false;
            Key k = (Key) o;
            return fromLat == k.fromLat && fromLng == k.fromLng && toLat == k.toLat
                    && toLng == k.toLng && mode == k.mode;
        }

        @Override public int hashCode() { return Objects.hash(fromLat, fromLng, toLat, toLng, mode); }
    }
}
