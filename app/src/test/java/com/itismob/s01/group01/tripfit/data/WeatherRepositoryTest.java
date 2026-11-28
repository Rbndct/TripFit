package com.itismob.s01.group01.tripfit.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.prototype.WeatherMerge;
import com.itismob.s01.group01.tripfit.prototype.WeatherPlanning;
import com.itismob.s01.group01.tripfit.prototype.WeatherSource;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Unit tests for {@link WeatherRepository} over a fake HTTP client and an in-memory forecast store. */
public class WeatherRepositoryTest {

    private static final String TRIP = "t1";
    private static final String START = "2026-12-01";

    /** Same merge rules as PrototypeStore, over plain lists. */
    private static final class FakeStore implements WeatherRepository.ForecastStore {
        List<String> labels = new ArrayList<>();
        List<String> sources = new ArrayList<>();
        int applyCalls;
        String lastTripId;

        @Override
        public boolean applyLiveForecast(String tripId, Map<Integer, WeatherPlanning.Condition> live) {
            applyCalls++;
            lastTripId = tripId;
            WeatherMerge.Merged merged = WeatherMerge.merge(labels, sources, live);
            if (merged.changed()) {
                labels = new ArrayList<>(merged.labels());
                sources = new ArrayList<>(merged.sources());
            }
            return merged.changed();
        }
    }

    private FakeStore store;
    private AtomicInteger requests;
    private AtomicReference<String> body;
    private AtomicInteger status;
    private AtomicLong now;
    private WeatherRepository repository;

    @Before
    public void setUp() {
        store = new FakeStore();
        requests = new AtomicInteger();
        body = new AtomicReference<>(forecast(new String[]{"2026-12-01", "2026-12-02", "2026-12-03"}, "0,61,95"));
        status = new AtomicInteger(200);
        now = new AtomicLong(1_000L);
        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    requests.incrementAndGet();
                    return new Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(status.get())
                            .message("x")
                            .body(ResponseBody.create(body.get(), MediaType.parse("application/json")))
                            .build();
                })
                .build();
        repository = new WeatherRepository(new OpenMeteoDataSource(client), store, now::get);
    }

    private static String forecast(String[] dates, String codes) {
        StringBuilder times = new StringBuilder();
        for (String date : dates) {
            times.append(times.length() == 0 ? "" : ",").append('"').append(date).append('"');
        }
        return "{\"daily\":{\"time\":[" + times + "],\"weathercode\":[" + codes + "]}}";
    }

    @Test
    public void successFillsInWindowDaysAsLive() {
        Result<Boolean> result = repository.refreshSync(TRIP, "Tokyo", START, 3);

        assertTrue(result.isSuccess());
        assertTrue(result.getData());
        assertEquals(Arrays.asList("Clear", "Rain", "Storm"), store.labels);
        assertEquals(Arrays.asList("live", "live", "live"), store.sources);
        assertEquals(TRIP, store.lastTripId);
        assertEquals(1, requests.get());
    }

    @Test
    public void outOfWindowDaysStaySample() {
        Result<Boolean> result = repository.refreshSync(TRIP, "Tokyo", "2026-12-03", 4);

        assertTrue(result.getData());
        assertEquals(Arrays.asList("Storm"), store.labels);
        assertEquals(WeatherSource.LIVE, WeatherSource.at(store.labels, store.sources, 1));
        for (int day = 2; day <= 4; day++) {
            assertEquals(WeatherSource.SAMPLE, WeatherSource.at(store.labels, store.sources, day));
        }
    }

    @Test
    public void nullCodeOnTheLastForecastDayIsSkipped() {
        body.set(forecast(new String[]{"2026-12-01", "2026-12-02", "2026-12-03"}, "61,95,null"));

        Result<Boolean> result = repository.refreshSync(TRIP, "Tokyo", START, 3);

        assertTrue(result.isSuccess());
        assertEquals(Arrays.asList("Rain", "Storm"), store.labels);
    }

    @Test
    public void failureChangesNothing() {
        store.labels = new ArrayList<>(Arrays.asList("Rain"));
        store.sources = new ArrayList<>(Arrays.asList("live"));
        status.set(500);

        Result<Boolean> result = repository.refreshSync(TRIP, "Tokyo", START, 3);

        assertFalse(result.isSuccess());
        assertNotNull(result.getErrorMessage());
        assertEquals(0, store.applyCalls);
        assertEquals(Arrays.asList("Rain"), store.labels);
        assertEquals(Arrays.asList("live"), store.sources);
    }

    @Test
    public void responseWithoutDailyArraysIsAnErrorAndChangesNothing() {
        body.set("{}");

        Result<Boolean> result = repository.refreshSync(TRIP, "Tokyo", START, 3);

        assertFalse(result.isSuccess());
        assertEquals(0, store.applyCalls);
    }

    @Test
    public void failedFetchIsNotThrottled() {
        status.set(500);
        repository.refreshSync(TRIP, "Tokyo", START, 3);
        status.set(200);

        Result<Boolean> retry = repository.refreshSync(TRIP, "Tokyo", START, 3);

        assertTrue(retry.getData());
        assertEquals(2, requests.get());
    }

    @Test
    public void manualDaysAreNeverOverwritten() {
        store.labels = new ArrayList<>(Arrays.asList("Storm"));
        store.sources = new ArrayList<>(Arrays.asList("manual"));

        repository.refreshSync(TRIP, "Tokyo", START, 3);

        assertEquals(Arrays.asList("Storm", "Rain", "Storm"), store.labels);
        assertEquals(Arrays.asList("manual", "live", "live"), store.sources);
    }

    @Test
    public void unknownCityMakesNoRequest() {
        Result<Boolean> result = repository.refreshSync(TRIP, "Atlantis", START, 3);

        assertTrue(result.isSuccess());
        assertFalse(result.getData());
        assertEquals(0, requests.get());
        assertEquals(0, store.applyCalls);
    }

    @Test
    public void blankOrMalformedStartDateMakesNoRequest() {
        for (String start : new String[]{"", "   ", null, "12/01/2026", "2026-13-40"}) {
            Result<Boolean> result = repository.refreshSync(TRIP, "Tokyo", start, 3);

            assertTrue(String.valueOf(start), result.isSuccess());
            assertFalse(result.getData());
        }
        assertEquals(0, requests.get());
        assertEquals(0, store.applyCalls);
    }

    @Test
    public void emptyForecastChangesNothing() {
        body.set(forecast(new String[]{}, ""));

        Result<Boolean> result = repository.refreshSync(TRIP, "Tokyo", START, 3);

        assertTrue(result.isSuccess());
        assertFalse(result.getData());
        assertTrue(store.labels.isEmpty());
    }

    @Test
    public void unchangedForecastReportsNoChange() {
        assertTrue(repository.refreshSync(TRIP, "Tokyo", START, 3).getData());
        now.addAndGet(WeatherRepository.FRESH_FOR_MS);

        Result<Boolean> again = repository.refreshSync(TRIP, "Tokyo", START, 3);

        assertTrue(again.isSuccess());
        assertFalse(again.getData());
        assertEquals(2, requests.get());
    }

    @Test
    public void repeatedRefreshOfTheSameTripWithinTheFreshWindowSkipsTheRequest() {
        repository.refreshSync(TRIP, "Tokyo", START, 3);
        now.addAndGet(WeatherRepository.FRESH_FOR_MS - 1);

        Result<Boolean> again = repository.refreshSync(TRIP, "Tokyo", START, 3);

        assertFalse(again.getData());
        assertEquals(1, requests.get());
    }

    @Test
    public void changingTheStartDateRefetchesImmediately() {
        repository.refreshSync(TRIP, "Tokyo", START, 3);

        repository.refreshSync(TRIP, "Tokyo", "2026-12-02", 3);

        assertEquals(2, requests.get());
    }

    @Test
    public void asyncFetchesOnNetworkExecutorAndMergesOnMainExecutor() {
        List<Runnable> networkQueue = new ArrayList<>();
        List<Runnable> mainQueue = new ArrayList<>();
        Executor network = networkQueue::add;
        Executor main = mainQueue::add;
        WeatherRepository async = new WeatherRepository(
                repositoryClient(), store, now::get, network, main);
        AtomicReference<Result<Boolean>> delivered = new AtomicReference<>();

        async.refreshAsync(TRIP, "Tokyo", START, 3, delivered::set);

        assertEquals(0, requests.get());
        networkQueue.get(0).run();
        assertEquals(1, requests.get());
        assertEquals("nothing merged before the main thread runs", 0, store.applyCalls);
        assertEquals(1, mainQueue.size());
        mainQueue.get(0).run();
        assertEquals(1, store.applyCalls);
        assertTrue(delivered.get().getData());
    }

    @Test
    public void asyncFailureStillDeliversAnErrorOnTheMainExecutor() {
        status.set(500);
        List<Runnable> mainQueue = new ArrayList<>();
        WeatherRepository async = new WeatherRepository(
                repositoryClient(), store, now::get, Runnable::run, mainQueue::add);
        AtomicReference<Result<Boolean>> delivered = new AtomicReference<>();

        async.refreshAsync(TRIP, "Tokyo", START, 3, delivered::set);
        mainQueue.get(0).run();

        assertFalse(delivered.get().isSuccess());
        assertEquals(0, store.applyCalls);
    }

    private OpenMeteoDataSource repositoryClient() {
        return new OpenMeteoDataSource(new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    requests.incrementAndGet();
                    return new Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(status.get())
                            .message("x")
                            .body(ResponseBody.create(body.get(), MediaType.parse("application/json")))
                            .build();
                })
                .build());
    }
}
