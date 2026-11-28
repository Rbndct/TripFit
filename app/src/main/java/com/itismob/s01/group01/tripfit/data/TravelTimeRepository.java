package com.itismob.s01.group01.tripfit.data;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.data.remote.dto.OrsMatrixResponse;
import com.itismob.s01.group01.tripfit.prototype.TripSnapshot;
import com.itismob.s01.group01.tripfit.prototype.LegTimes;
import com.itismob.s01.group01.tripfit.prototype.RoutePreview;
import com.itismob.s01.group01.tripfit.prototype.TravelMode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.LongSupplier;

/**
 * Fetches ORS matrix travel times for a day's located stops and stores them in {@link LegTimes}.
 * One matrix request per travel mode (never per leg); TRANSIT legs are never requested. Any failure
 * leaves the deterministic estimates in force and pauses further requests for a cooldown so the
 * free ORS quota is protected.
 */
public class TravelTimeRepository {

    /** Matrix size is stops squared; keeps one request small and inside the free tier. */
    static final int MAX_STOPS = 25;
    /** After a failed request, no further request is sent for this long. */
    static final long FAILURE_COOLDOWN_MS = 5L * 60L * 1000L;

    private static final double COORD_SCALE = 1e5;
    private static final int SECONDS_PER_MINUTE = 60;
    /** Durations above this are treated as garbage and ignored. */
    static final double MAX_DURATION_SECONDS = 24 * 3600.0;

    /** Its own thread, so a slow request never stalls the shared diskIO executor. */
    private static final Executor NETWORK = Executors.newSingleThreadExecutor();

    private static volatile TravelTimeRepository instance;

    private final OrsDataSource source;
    private final LegTimes target;
    private final LongSupplier clock;
    private final Executor network;
    @Nullable
    private final Executor main;
    private long lastFailureAt = Long.MIN_VALUE;
    private boolean hasFailed;

    /** App-wide instance writing into {@link LegTimes#shared()}. */
    public static TravelTimeRepository getInstance() {
        if (instance == null) {
            synchronized (TravelTimeRepository.class) {
                if (instance == null) {
                    instance = new TravelTimeRepository(new OrsDataSource(), LegTimes.shared(),
                            System::currentTimeMillis, NETWORK, null);
                }
            }
        }
        return instance;
    }

    /** Test seam: explicit executors; a null {@code main} means the app's main-thread executor. */
    TravelTimeRepository(OrsDataSource source, LegTimes target, LongSupplier clock,
                         Executor network, @Nullable Executor main) {
        this.source = source;
        this.target = target;
        this.clock = clock;
        this.network = network;
        this.main = main;
    }

    /** Blocking fetch and store. The result's data is the number of new legs stored. */
    public synchronized Result<Integer> refreshSync(List<TripSnapshot.Stop> stops) {
        List<TripSnapshot.Stop> located = locatedDistinct(stops);
        if (located.size() < 2) {
            return Result.success(0);
        }
        Set<TravelMode> modes = modesWithUncachedPairs(located);
        if (modes.isEmpty()) {
            return Result.success(0);
        }
        if (hasFailed && clock.getAsLong() - lastFailureAt < FAILURE_COOLDOWN_MS) {
            return Result.error("Travel times paused after a recent failure.");
        }
        List<double[]> points = new ArrayList<>();
        for (TripSnapshot.Stop stop : located) {
            points.add(new double[]{stop.lat, stop.lng}); // OrsProxyRequest swaps to [lon, lat]
        }
        int stored = 0;
        for (TravelMode mode : modes) {
            try {
                OrsMatrixResponse response = source.fetchMatrixSync(mode, points);
                stored += store(located, mode, response);
            } catch (IOException | RuntimeException e) {
                hasFailed = true;
                lastFailureAt = clock.getAsLong();
                return Result.error("Could not refresh travel times: " + e.getMessage());
            }
        }
        hasFailed = false;
        return Result.success(stored);
    }

    /** Fetches off the main thread and delivers {@code callback} on the main thread. */
    public void refreshAsync(List<TripSnapshot.Stop> stops, @Nullable Result.Callback<Integer> callback) {
        List<TripSnapshot.Stop> snapshot = new ArrayList<>(stops);
        network.execute(() -> {
            Result<Integer> result = refreshSync(snapshot);
            if (callback != null) {
                mainExecutor().execute(() -> callback.onResult(result));
            }
        });
    }

    private Executor mainExecutor() {
        return main != null ? main : AppExecutors.getInstance().mainThread();
    }

    /** Located stops, one per distinct rounded coordinate, capped at {@link #MAX_STOPS}. */
    private static List<TripSnapshot.Stop> locatedDistinct(List<TripSnapshot.Stop> stops) {
        List<TripSnapshot.Stop> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (TripSnapshot.Stop stop : stops) {
            if (!stop.hasLocation || result.size() >= MAX_STOPS) {
                continue;
            }
            String key = Math.round(stop.lat * COORD_SCALE) + "," + Math.round(stop.lng * COORD_SCALE);
            if (seen.add(key)) {
                result.add(stop);
            }
        }
        return result;
    }

    /** Non-transit modes that still have at least one ordered pair missing from the cache. */
    private Set<TravelMode> modesWithUncachedPairs(List<TripSnapshot.Stop> located) {
        Set<TravelMode> modes = EnumSet.noneOf(TravelMode.class);
        for (int i = 0; i < located.size(); i++) {
            for (int j = 0; j < located.size(); j++) {
                if (i == j) continue;
                TravelMode mode = RoutePreview.modeBetween(located.get(i), located.get(j));
                if (mode != TravelMode.TRANSIT && !isCached(located.get(i), located.get(j), mode)) {
                    modes.add(mode);
                }
            }
        }
        return modes;
    }

    private boolean isCached(TripSnapshot.Stop from, TripSnapshot.Stop to, TravelMode mode) {
        return target.minutes(from.lat, from.lng, to.lat, to.lng, mode).isPresent();
    }

    /** Stores valid durations for pairs resolved to {@code mode}; malformed cells are skipped. */
    private int store(List<TripSnapshot.Stop> located, TravelMode mode, @Nullable OrsMatrixResponse response) {
        List<List<Double>> durations = response == null ? null : response.getDurations();
        if (durations == null || durations.size() != located.size()) {
            return 0;
        }
        int stored = 0;
        for (int i = 0; i < located.size() && i < durations.size(); i++) {
            List<Double> row = durations.get(i);
            if (row == null) continue;
            for (int j = 0; j < located.size() && j < row.size(); j++) {
                TripSnapshot.Stop from = located.get(i);
                TripSnapshot.Stop to = located.get(j);
                Double seconds = row.get(j);
                if (i == j || seconds == null || seconds.isNaN() || seconds.isInfinite() || seconds <= 0
                        || seconds > MAX_DURATION_SECONDS
                        || RoutePreview.modeBetween(from, to) != mode || isCached(from, to, mode)) {
                    continue;
                }
                int minutes = (int) Math.ceil(seconds / SECONDS_PER_MINUTE);
                target.put(from.lat, from.lng, to.lat, to.lng, mode, minutes);
                stored++;
            }
        }
        return stored;
    }
}
