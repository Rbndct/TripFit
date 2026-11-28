package com.itismob.s01.group01.tripfit.data;

import com.itismob.s01.group01.tripfit.prototype.TripSnapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Screen-side glue for live travel times: asks for a stop set at most once, and asks the screen to
 * re-render once on any success for a newly requested set (even 0 new legs, so a recreated screen
 * drops stale estimates), so a render that prefetches again can never loop. Main
 * thread only (callers and callbacks both run there).
 */
public final class TravelPrefetcher {
    /** What actually fetches; {@link TravelTimeRepository#refreshAsync} in the app. */
    public interface Refresher {
        void refreshAsync(List<TripSnapshot.Stop> stops, Result.Callback<Integer> callback);
    }

    private static final double COORD_SCALE = 1e5;

    private final Refresher refresher;
    private final Set<String> requested = new HashSet<>();

    public TravelPrefetcher(Refresher refresher) {
        this.refresher = refresher;
    }

    /**
     * Requests live times for {@code stops} unless this exact located set was already requested.
     * {@code rerender} runs once on success, and only while {@code isAlive} is true.
     */
    public void prefetch(List<TripSnapshot.Stop> stops, BooleanSupplier isAlive, Runnable rerender) {
        String key = keyFor(stops);
        if (key == null || !requested.add(key)) {
            return;
        }
        refresher.refreshAsync(new ArrayList<>(stops), result -> {
            if (!result.isSuccess()) {
                requested.remove(key); // a later render may retry; the repository cools down
                return;
            }
            if (isAlive.getAsBoolean()) {
                rerender.run();
            }
        });
    }

    /** Order-independent key of the located stops and their explicit modes; null with fewer than two. */
    private static String keyFor(List<TripSnapshot.Stop> stops) {
        List<String> parts = new ArrayList<>();
        for (TripSnapshot.Stop stop : stops) {
            if (stop.hasLocation) {
                parts.add(Math.round(stop.lat * COORD_SCALE) + "," + Math.round(stop.lng * COORD_SCALE)
                        + "," + stop.mode);
            }
        }
        if (parts.size() < 2) {
            return null;
        }
        Collections.sort(parts);
        StringBuilder key = new StringBuilder();
        for (String part : parts) {
            key.append(part).append('|');
        }
        return key.toString();
    }
}
