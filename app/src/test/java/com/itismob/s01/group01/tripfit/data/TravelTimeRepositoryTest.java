package com.itismob.s01.group01.tripfit.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.itismob.s01.group01.tripfit.prototype.TripSnapshot;
import com.itismob.s01.group01.tripfit.prototype.LegTimes;
import com.itismob.s01.group01.tripfit.prototype.TravelMode;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

public class TravelTimeRepositoryTest {
    private static final String URL = "https://example.supabase.co";

    // a-b ~1.1 km (WALK); a-c ~3.3 km and b-c ~2.2 km (CYCLE); a-far ~12 km (TRANSIT)
    private final TripSnapshot.Stop a = stop(14.59, 120.98);
    private final TripSnapshot.Stop b = stop(14.60, 120.98);
    private final TripSnapshot.Stop c = stop(14.62, 120.98);
    private final TripSnapshot.Stop far = stop(14.70, 120.98);

    private final List<String> bodies = new ArrayList<>();
    private final AtomicInteger calls = new AtomicInteger();
    private Function<String, String> responder;
    private int status = 200;
    private final LegTimes target = new LegTimes();
    private final AtomicLong now = new AtomicLong(1_000_000L);

    @Before
    public void setUp() {
        responder = profile -> matrix(3, 600.0);
    }

    private static TripSnapshot.Stop stop(double lat, double lng) {
        TripSnapshot.Stop s = new TripSnapshot.Stop();
        s.hasLocation = true; s.lat = lat; s.lng = lng;
        return s;
    }

    private static String matrix(int n, double seconds) {
        StringBuilder sb = new StringBuilder("{\"durations\":[");
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append(',');
            sb.append('[');
            for (int j = 0; j < n; j++) {
                if (j > 0) sb.append(',');
                sb.append(i == j ? "0.0" : Double.toString(seconds));
            }
            sb.append(']');
        }
        return sb.append("]}").toString();
    }

    private OrsDataSource source(String url) {
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            calls.incrementAndGet();
            Buffer buffer = new Buffer();
            chain.request().body().writeTo(buffer);
            String body = buffer.readUtf8();
            bodies.add(body);
            String profile = JsonParser.parseString(body).getAsJsonObject().get("profile").getAsString();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(status).message("x")
                    .body(ResponseBody.create(responder.apply(profile), MediaType.parse("application/json")))
                    .build();
        }).build();
        return new OrsDataSource(client, url);
    }

    private TravelTimeRepository repo() {
        return new TravelTimeRepository(source(URL), target, now::get, Runnable::run, Runnable::run);
    }

    private List<String> profilesRequested() {
        List<String> out = new ArrayList<>();
        for (String body : bodies) {
            out.add(JsonParser.parseString(body).getAsJsonObject().get("profile").getAsString());
        }
        return out;
    }

    @Test
    public void refreshSyncStoresCeilMinutesFromDurationSeconds() {
        responder = p -> matrix(2, 61.0);
        Result<Integer> result = repo().refreshSync(Arrays.asList(a, b));
        assertTrue(result.isSuccess());
        assertEquals(2, (int) result.getData());
        assertEquals(2, target.minutes(a.lat, a.lng, b.lat, b.lng, TravelMode.WALK).getAsInt());
    }

    @Test
    public void refreshSyncStoresAtLeastOneMinuteForSubMinuteSeconds() {
        responder = p -> matrix(2, 1.0);
        repo().refreshSync(Arrays.asList(a, b));
        assertEquals(1, target.minutes(a.lat, a.lng, b.lat, b.lng, TravelMode.WALK).getAsInt());
    }

    @Test
    public void refreshSyncSkipsZeroSecondDurationBetweenDistinctStops() {
        responder = p -> matrix(2, 0.0);
        Result<Integer> result = repo().refreshSync(Arrays.asList(a, b));
        assertTrue(result.isSuccess());
        assertEquals(0, (int) result.getData());
        assertFalse(target.minutes(a.lat, a.lng, b.lat, b.lng, TravelMode.WALK).isPresent());
    }

    @Test
    public void refreshSyncIgnoresMatrixWithWrongRowCount() {
        responder = p -> matrix(3, 600.0);
        Result<Integer> result = repo().refreshSync(Arrays.asList(a, b));
        assertTrue(result.isSuccess());
        assertEquals(0, (int) result.getData());
        assertFalse(target.minutes(a.lat, a.lng, b.lat, b.lng, TravelMode.WALK).isPresent());
    }

    @Test
    public void refreshSyncIgnoresAbsurdlyLongDuration() {
        responder = p -> matrix(2, 25 * 3600.0);
        Result<Integer> result = repo().refreshSync(Arrays.asList(a, b));
        assertTrue(result.isSuccess());
        assertEquals(0, (int) result.getData());
        assertFalse(target.minutes(a.lat, a.lng, b.lat, b.lng, TravelMode.WALK).isPresent());
    }

    @Test
    public void refreshSyncSendsCoordinatesAsLongitudeThenLatitudeOnTheWire() {
        responder = p -> matrix(2, 60.0);
        repo().refreshSync(Arrays.asList(a, b));
        assertEquals(1, bodies.size());
        JsonObject root = JsonParser.parseString(bodies.get(0)).getAsJsonObject();
        assertEquals("matrix", root.get("endpoint").getAsString());
        JsonArray locations = root.getAsJsonObject("body").getAsJsonArray("locations");
        assertEquals(2, locations.size());
        assertEquals(120.98, locations.get(0).getAsJsonArray().get(0).getAsDouble(), 1e-9);
        assertEquals(14.59, locations.get(0).getAsJsonArray().get(1).getAsDouble(), 1e-9);
        assertEquals(14.60, locations.get(1).getAsJsonArray().get(1).getAsDouble(), 1e-9);
    }

    @Test
    public void refreshSyncMakesOneRequestPerModeNotPerLeg() {
        Result<Integer> result = repo().refreshSync(Arrays.asList(a, b, c));
        List<String> profiles = profilesRequested();
        assertEquals(2, profiles.size());
        assertTrue(profiles.contains("foot-walking"));
        assertTrue(profiles.contains("cycling-regular"));
        for (String body : bodies) {
            JsonElement locations = JsonParser.parseString(body).getAsJsonObject()
                    .getAsJsonObject("body").get("locations");
            assertEquals(3, locations.getAsJsonArray().size());
        }
        assertEquals(6, (int) result.getData());
    }

    @Test
    public void refreshSyncStoresAllOrderedPairsSoReorderedDaysStayCached() {
        responder = p -> "{\"durations\":[[0.0,60.0],[120.0,0.0]]}";
        repo().refreshSync(Arrays.asList(a, b));
        assertEquals(1, target.minutes(a.lat, a.lng, b.lat, b.lng, TravelMode.WALK).getAsInt());
        assertEquals(2, target.minutes(b.lat, b.lng, a.lat, a.lng, TravelMode.WALK).getAsInt());
    }

    @Test
    public void refreshSyncDoesNotStorePairResolvedToOtherMode() {
        repo().refreshSync(Arrays.asList(a, b, c));
        assertFalse(target.minutes(a.lat, a.lng, c.lat, c.lng, TravelMode.WALK).isPresent());
        assertTrue(target.minutes(a.lat, a.lng, c.lat, c.lng, TravelMode.CYCLE).isPresent());
        assertFalse(target.minutes(a.lat, a.lng, b.lat, b.lng, TravelMode.CYCLE).isPresent());
    }

    @Test
    public void refreshSyncUsesDrivingProfileForExplicitDrivingLegs() {
        b.mode = "Driving";
        responder = p -> matrix(2, 600.0);
        repo().refreshSync(Arrays.asList(a, b));
        assertTrue(profilesRequested().contains("driving-car"));
        assertTrue(target.minutes(a.lat, a.lng, b.lat, b.lng, TravelMode.DRIVE).isPresent());
    }

    @Test
    public void refreshSyncNeverRequestsTransitLegs() {
        Result<Integer> result = repo().refreshSync(Arrays.asList(a, far));
        assertTrue(result.isSuccess());
        assertEquals(0, (int) result.getData());
        assertEquals(0, calls.get());
    }

    @Test
    public void refreshSyncSkipsNullDurationAndLeavesEstimate() {
        responder = p -> "{\"durations\":[[0.0,null],[-5.0,0.0]]}";
        Result<Integer> result = repo().refreshSync(Arrays.asList(a, b));
        assertTrue(result.isSuccess());
        assertEquals(0, (int) result.getData());
        assertEquals(0, target.size());
    }

    @Test
    public void refreshSyncStoresNothingForNaNOrInfiniteDurations() {
        // Gson rejects these tokens, so the whole response is treated as a failed request.
        responder = p -> "{\"durations\":[[0.0,\"NaN\"],[1e999,0.0]]}";
        repo().refreshSync(Arrays.asList(a, b));
        assertEquals(0, target.size());
    }

    @Test
    public void refreshSyncIgnoresRaggedOrMissingMatrix() {
        responder = p -> "{\"durations\":[[0.0]]}";
        assertEquals(0, (int) repo().refreshSync(Arrays.asList(a, b)).getData());
        responder = p -> "{}";
        assertEquals(0, (int) repo().refreshSync(Arrays.asList(a, b)).getData());
        assertEquals(0, target.size());
    }

    @Test
    public void refreshSyncHttpErrorLeavesLegTimesEmpty() {
        status = 500;
        Result<Integer> result = repo().refreshSync(Arrays.asList(a, b));
        assertFalse(result.isSuccess());
        assertNotNull(result.getErrorMessage());
        assertEquals(0, target.size());
    }

    @Test
    public void refreshSyncWithBlankSupabaseUrlLeavesEstimates() {
        TravelTimeRepository repo = new TravelTimeRepository(source(""), target, now::get, Runnable::run, Runnable::run);
        Result<Integer> result = repo.refreshSync(Arrays.asList(a, b));
        assertFalse(result.isSuccess());
        assertEquals(0, target.size());
        assertEquals(0, calls.get());
    }

    @Test
    public void refreshSyncSkipsModeWhenAllPairsAlreadyCached() {
        TravelTimeRepository repo = repo();
        repo.refreshSync(Arrays.asList(a, b, c));
        int before = calls.get();
        repo.refreshSync(Arrays.asList(a, b, c));
        assertEquals(before, calls.get());
    }

    @Test
    public void refreshSyncReturnsZeroWhenNothingNew() {
        TravelTimeRepository repo = repo();
        repo.refreshSync(Arrays.asList(a, b));
        Result<Integer> again = repo.refreshSync(Arrays.asList(a, b));
        assertTrue(again.isSuccess());
        assertEquals(0, (int) again.getData());
    }

    @Test
    public void refreshSyncWithFewerThanTwoLocatedStopsMakesNoRequest() {
        TripSnapshot.Stop unlocated = new TripSnapshot.Stop();
        TripSnapshot.Stop sameSpot = stop(a.lat, a.lng);
        assertEquals(0, (int) repo().refreshSync(Arrays.asList(a, unlocated)).getData());
        assertEquals(0, (int) repo().refreshSync(Arrays.asList(a, sameSpot)).getData());
        assertEquals(0, (int) repo().refreshSync(new ArrayList<>()).getData());
        assertEquals(0, calls.get());
    }

    @Test
    public void refreshSyncCapsLocationsAtMaxStops() {
        List<TripSnapshot.Stop> many = new ArrayList<>();
        for (int i = 0; i < TravelTimeRepository.MAX_STOPS + 10; i++) many.add(stop(14.59 + i * 0.0005, 120.98));
        responder = p -> matrix(TravelTimeRepository.MAX_STOPS, 60.0);
        repo().refreshSync(many);
        for (String body : bodies) {
            int size = JsonParser.parseString(body).getAsJsonObject().getAsJsonObject("body")
                    .getAsJsonArray("locations").size();
            assertEquals(TravelTimeRepository.MAX_STOPS, size);
        }
    }

    @Test
    public void refreshSyncAfterFailureSkipsRequestsDuringCooldown() {
        status = 500;
        TravelTimeRepository repo = repo();
        assertFalse(repo.refreshSync(Arrays.asList(a, b)).isSuccess());
        assertEquals(1, calls.get());

        status = 200;
        responder = p -> matrix(2, 600.0);
        now.addAndGet(TravelTimeRepository.FAILURE_COOLDOWN_MS - 1);
        Result<Integer> cooling = repo.refreshSync(Arrays.asList(a, b));
        assertFalse(cooling.isSuccess());
        assertEquals(1, calls.get());

        now.addAndGet(2);
        Result<Integer> recovered = repo.refreshSync(Arrays.asList(a, b));
        assertTrue(recovered.isSuccess());
        assertEquals(2, calls.get());
        assertEquals(2, (int) recovered.getData());
    }

    @Test
    public void refreshAsyncDeliversOnTheMainExecutor() {
        responder = p -> matrix(2, 600.0);
        AtomicBoolean onMain = new AtomicBoolean();
        AtomicBoolean inCallbackOnMain = new AtomicBoolean();
        AtomicReference<Result<Integer>> received = new AtomicReference<>();
        TravelTimeRepository repo = new TravelTimeRepository(source(URL), target, now::get, Runnable::run,
                command -> { onMain.set(true); command.run(); });
        repo.refreshAsync(Arrays.asList(a, b), result -> {
            inCallbackOnMain.set(onMain.get());
            received.set(result);
        });
        assertTrue(inCallbackOnMain.get());
        assertTrue(received.get().isSuccess());
        assertEquals(2, (int) received.get().getData());
    }
}
