package com.itismob.s01.group01.tripfit.data;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.data.remote.dto.OpenMeteoResponse;
import com.itismob.s01.group01.tripfit.prototype.DemoCatalog;
import com.itismob.s01.group01.tripfit.prototype.PrototypeStore;
import com.itismob.s01.group01.tripfit.prototype.TripFormRules;
import com.itismob.s01.group01.tripfit.prototype.WeatherCodes;
import com.itismob.s01.group01.tripfit.prototype.WeatherPlanning;

import java.io.IOException;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.LongSupplier;

/**
 * Fetches the live Open-Meteo forecast for a trip and merges it into the stored per-day weather.
 * Only the fetch and parse run on the network thread; the merge runs on the main thread (or inline
 * in {@link #refreshSync}). On any failure, an unknown city or a missing start date nothing changes
 * and the sample or manual labels stay in force.
 */
public class WeatherRepository {

    /** Where the aligned live forecast is merged; {@code PrototypeStore::applyLiveForecast} in the app. */
    public interface ForecastStore {
        /** Merges 0-based day index to condition; returns true when anything changed. */
        boolean applyLiveForecast(String tripId, Map<Integer, WeatherPlanning.Condition> live);
    }

    /** A forecast fetched this recently for the same trip, city, dates and length is not fetched again. */
    static final long FRESH_FOR_MS = 30L * 60L * 1000L;

    /** Its own thread, so a slow request never stalls the shared diskIO executor. */
    private static final Executor NETWORK = Executors.newSingleThreadExecutor();

    private final OpenMeteoDataSource source;
    private final ForecastStore store;
    private final LongSupplier clock;
    @Nullable
    private final Executor network;
    @Nullable
    private final Executor main;
    private final Map<String, Long> fetchedAt = new ConcurrentHashMap<>();

    private static volatile WeatherRepository instance;

    /** App-wide instance, so the fresh-window throttle survives leaving and reopening a screen. */
    public static WeatherRepository getInstance() {
        if (instance == null) {
            synchronized (WeatherRepository.class) {
                if (instance == null) {
                    instance = new WeatherRepository(new OpenMeteoDataSource(),
                            (tripId, live) -> PrototypeStore.get().applyLiveForecast(tripId, live), System::currentTimeMillis);
                }
            }
        }
        return instance;
    }

    public WeatherRepository(OpenMeteoDataSource source, ForecastStore store, LongSupplier clock) {
        this(source, store, clock, NETWORK, null);
    }

    /** Test seam: explicit executors; a null {@code main} means the app's main-thread executor. */
    WeatherRepository(OpenMeteoDataSource source, ForecastStore store, LongSupplier clock,
                      Executor network, @Nullable Executor main) {
        this.source = source;
        this.store = store;
        this.clock = clock;
        this.network = network;
        this.main = main;
    }

    /** Blocking fetch and merge. The result's data is true when stored labels changed. */
    public Result<Boolean> refreshSync(String tripId, String city, String startIso, int tripDays) {
        Result<Map<Integer, WeatherPlanning.Condition>> fetched = fetch(tripId, city, startIso, tripDays);
        return merge(tripId, fetched);
    }

    /**
     * Fetches off the main thread, then merges and calls {@code callback} on the main thread, so the
     * store is only ever written from there.
     */
    public void refreshAsync(String tripId, String city, String startIso, int tripDays,
                             @Nullable Result.Callback<Boolean> callback) {
        network.execute(() -> {
            Result<Map<Integer, WeatherPlanning.Condition>> fetched = fetch(tripId, city, startIso, tripDays);
            mainExecutor().execute(() -> {
                Result<Boolean> result = merge(tripId, fetched);
                if (callback != null) {
                    callback.onResult(result);
                }
            });
        });
    }

    private Executor mainExecutor() {
        return main != null ? main : AppExecutors.getInstance().mainThread();
    }

    private Result<Map<Integer, WeatherPlanning.Condition>> fetch(String tripId, String city,
                                                                  String startIso, int tripDays) {
        double[] coords = DemoCatalog.coordsOrNull(city);
        if (coords == null || tripDays < 1 || !TripFormRules.isValidIsoDate(startIso)) {
            return Result.success(Collections.emptyMap());
        }
        String key = tripId + '|' + city.trim().toLowerCase(Locale.ROOT) + '|' + startIso + '|' + tripDays;
        Long last = fetchedAt.get(key);
        if (last != null && clock.getAsLong() - last < FRESH_FOR_MS) {
            return Result.success(Collections.emptyMap());
        }
        try {
            OpenMeteoResponse.Daily daily = source.fetchForecastSync(coords[0], coords[1]).getDaily();
            Map<Integer, WeatherPlanning.Condition> aligned = WeatherCodes.alignToTripDays(
                    startIso, tripDays, daily.getTime(), daily.getWeatherCode());
            fetchedAt.put(key, clock.getAsLong());
            return Result.success(aligned);
        } catch (IOException | RuntimeException e) {
            return Result.error("Could not refresh the forecast: " + e.getMessage());
        }
    }

    private Result<Boolean> merge(String tripId, Result<Map<Integer, WeatherPlanning.Condition>> fetched) {
        if (!fetched.isSuccess()) {
            return Result.error(fetched.getErrorMessage());
        }
        Map<Integer, WeatherPlanning.Condition> live = fetched.getData();
        return Result.success(!live.isEmpty() && store.applyLiveForecast(tripId, live));
    }
}
