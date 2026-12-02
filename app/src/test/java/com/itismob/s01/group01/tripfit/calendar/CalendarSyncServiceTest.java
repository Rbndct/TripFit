package com.itismob.s01.group01.tripfit.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.itismob.s01.group01.tripfit.prototype.InMemoryKeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;
import com.itismob.s01.group01.tripfit.prototype.TripSnapshot;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class CalendarSyncServiceTest {

    private static final String USER = "user-1";
    private static final String EMAIL = "ana@example.com";
    private static final String SUMMARY = "Trippings - Ana";

    private MockWebServer server;
    private FakeGoogleCalendar google;
    private CalendarSyncStore store;
    private FakeTokens tokens;
    private final List<Long> slept = new ArrayList<>();
    private CalendarSyncService service;
    private String summary = SUMMARY;

    private static class FakeTokens implements CalendarTokenSource {
        int reauthorized;
        String stale;
        CalendarSyncException failure;

        @Override
        public String current() throws CalendarSyncException {
            if (failure != null) {
                throw failure;
            }
            return "tok-1";
        }

        @Override
        public String reauthorize(String staleToken) throws CalendarSyncException {
            reauthorized++;
            stale = staleToken;
            if (failure != null) {
                throw failure;
            }
            return "tok-2";
        }
    }

    @Before
    public void setUp() throws IOException {
        google = new FakeGoogleCalendar();
        server = new MockWebServer();
        server.setDispatcher(google);
        server.start();
        store = new PrefsCalendarSyncStore(new InMemoryKeyValueStorage());
        tokens = new FakeTokens();
        service = new CalendarSyncService(CalendarHttp.create(server.url("/calendar/v3/")), store,
                tokens, email -> summary, slept::add);
    }

    @After
    public void tearDown() throws IOException {
        server.shutdown();
    }

    private static TripSnapshot trip(String... stopIds) {
        TripSnapshot trip = new TripSnapshot();
        trip.id = "trip-1";
        trip.name = "Tokyo";
        trip.city = "Tokyo";
        trip.startDate = "2026-12-01";
        trip.days = 2;
        for (String id : stopIds) {
            TripSnapshot.Stop stop = new TripSnapshot.Stop();
            stop.id = id;
            stop.name = "Stop " + id;
            trip.stops.add(stop);
        }
        return trip;
    }

    private SyncReport sync(TripSnapshot trip) throws CalendarSyncException {
        return service.sync(trip, USER, EMAIL);
    }

    private CalendarSyncError failureOf(TripSnapshot trip) {
        return assertThrows(CalendarSyncException.class, () -> sync(trip)).kind();
    }

    // ---- happy paths ----

    @Test
    public void firstSyncCreatesTheCalendarAndEveryEvent() throws Exception {
        SyncReport report = sync(trip("a", "b", "c"));
        assertTrue(report.calendarCreated);
        assertEquals(3, report.inserted);
        assertEquals(0, report.updated + report.deleted + report.unchanged);
        assertEquals(1, google.calendars.size());
        assertEquals(SUMMARY, google.calendars.values().iterator().next());
        assertEquals(3, google.events.size());
        assertEquals(google.calendars.keySet().iterator().next(), store.calendarId(USER));
        assertEquals(1, google.count("GET", "calendarList"));
        assertEquals(1, google.countExact("POST", "calendars"));
    }

    @Test
    public void newCalendarCarriesDescriptionAndTheCityZone() throws Exception {
        sync(trip("a"));
        JsonObject body = JsonParser.parseString(google.seen.get(1).body).getAsJsonObject();
        assertEquals("Created by Trippings", body.get("description").getAsString());
        assertEquals("Asia/Tokyo", body.get("timeZone").getAsString());
    }

    @Test
    public void secondSyncDoesNothingButRead() throws Exception {
        TripSnapshot trip = trip("a", "b", "c");
        sync(trip);
        google.seen.clear();
        summary = "Trippings - Renamed Ana";
        SyncReport again = sync(trip);
        assertFalse(again.calendarCreated);
        assertEquals(3, again.unchanged);
        assertEquals(0, google.writes());
        assertEquals(0, google.count("GET", "calendarList"));
        assertEquals(1, google.calendars.size());
        assertEquals(SUMMARY, google.calendars.values().iterator().next());
    }

    @Test
    public void anEditedStopIsOnePut() throws Exception {
        TripSnapshot trip = trip("a", "b");
        sync(trip);
        google.seen.clear();
        trip.stops.get(0).name = "Renamed";
        SyncReport report = sync(trip);
        assertEquals(1, report.updated);
        assertEquals(1, report.unchanged);
        assertEquals(1, google.writes());
        FakeGoogleCalendar.Seen put = google.seen.get(1);
        assertEquals("PUT", put.method);
        assertTrue(put.query.contains("sendUpdates=none"));
        assertTrue(put.path.endsWith("/events/" + EventIds.forStop("trip-1", "a")));
    }

    @Test
    public void aRemovedStopIsOneDelete() throws Exception {
        TripSnapshot trip = trip("a", "b");
        sync(trip);
        google.seen.clear();
        trip.stops.remove(1);
        SyncReport report = sync(trip);
        assertEquals(1, report.deleted);
        assertEquals(1, google.count("DELETE", "/events/" + EventIds.forStop("trip-1", "b")));
        assertEquals(1, google.writes());
        assertEquals(1, google.events.size());
    }

    @Test
    public void otherTripsAndForeignEventsOnTheCalendarAreLeftAlone() throws Exception {
        TripSnapshot first = trip("a");
        sync(first);
        TripSnapshot second = trip("x");
        second.id = "trip-2";
        sync(second);
        first.stops.clear();
        sync(first);
        assertEquals(1, google.events.size());
        assertTrue(google.events.containsKey(EventIds.forStop("trip-2", "x")));
    }

    @Test
    public void followsPagesWhenListingEvents() throws Exception {
        TripSnapshot trip = trip("a", "b", "c", "d", "e");
        sync(trip);
        google.pageSize = 2;
        google.seen.clear();
        SyncReport again = sync(trip);
        assertEquals(5, again.unchanged);
        assertEquals(0, google.writes());
        assertEquals(3, google.count("GET", "/events"));
    }

    // ---- calendar resolution ----

    @Test
    public void adoptsAnExistingCalendarWithTheExactName() throws Exception {
        google.addCalendar("Trippings - Ana Reyes");
        String mine = google.addCalendar(SUMMARY);
        SyncReport report = sync(trip("a"));
        assertFalse(report.calendarCreated);
        assertEquals(mine, store.calendarId(USER));
        assertEquals(0, google.countExact("POST", "calendars"));
        assertEquals(1, google.events.size());
    }

    @Test
    public void aForbiddenLookupJustCreatesTheCalendar() throws Exception {
        google.failNext("GET", "calendarList", FakeGoogleCalendar.error(403, "insufficientPermissions"));
        SyncReport report = sync(trip("a"));
        assertTrue(report.calendarCreated);
        assertEquals(1, google.calendars.size());
    }

    @Test
    public void aDeletedCalendarIsRecreatedOnceForNotFoundOrGone() throws Exception {
        for (int status : new int[]{404, 410}) {
            google.calendars.clear();
            google.events.clear();
            store.clearCalendarId(USER);
            TripSnapshot trip = trip("a", "b");
            sync(trip);
            String old = store.calendarId(USER);
            google.failNext("GET", "/events", FakeGoogleCalendar.error(status, "notFound"));
            google.calendars.remove(old);
            google.events.clear();
            SyncReport report = sync(trip);
            assertTrue(String.valueOf(status), report.calendarCreated);
            assertEquals(2, report.inserted);
            assertEquals(1, google.calendars.size());
            assertEquals(google.calendars.keySet().iterator().next(), store.calendarId(USER));
        }
    }

    @Test
    public void aCalendarThatKeepsVanishingFailsInsteadOfLooping() {
        for (int i = 0; i < 4; i++) {
            google.failNext("GET", "/events", FakeGoogleCalendar.error(404, "notFound"));
        }
        assertEquals(CalendarSyncError.UNKNOWN, failureOf(trip("a")));
        assertTrue(google.count("GET", "/events") <= 2);
    }

    // ---- insert conflicts and delete races ----

    @Test
    public void anInsertThatHitsADeletedEventIsRevivedWithAPut() throws Exception {
        google.failNext("POST", "/events", FakeGoogleCalendar.error(409, "duplicate"));
        SyncReport report = sync(trip("a"));
        assertEquals(1, report.inserted);
        FakeGoogleCalendar.Seen put = google.seen.get(google.seen.size() - 1);
        assertEquals("PUT", put.method);
        assertEquals("confirmed", JsonParser.parseString(put.body).getAsJsonObject()
                .get("status").getAsString());
    }

    @Test
    public void deletingAnEventThatIsAlreadyGoneIsSuccess() throws Exception {
        TripSnapshot trip = trip("a", "b");
        sync(trip);
        trip.stops.remove(1);
        for (int status : new int[]{404, 410}) {
            google.failNext("DELETE", "/events/", FakeGoogleCalendar.error(status, "notFound"));
            SyncReport report = sync(trip);
            assertEquals(1, report.deleted);
            sync(trip("a", "b"));
        }
    }

    // ---- auth ----

    @Test
    public void everyCallCarriesTheBearerToken() throws Exception {
        sync(trip("a"));
        for (FakeGoogleCalendar.Seen s : google.seen) {
            assertEquals("Bearer tok-1", s.auth);
        }
    }

    @Test
    public void a401ReauthorizesOnceAndReplays() throws Exception {
        google.failNext("GET", "calendarList", FakeGoogleCalendar.error(401, "authError"));
        SyncReport report = sync(trip("a"));
        assertEquals(1, report.inserted);
        assertEquals(1, tokens.reauthorized);
        assertEquals("tok-1", tokens.stale);
        assertEquals("Bearer tok-1", google.seen.get(0).auth);
        assertEquals("Bearer tok-2", google.seen.get(1).auth);
        assertEquals("Bearer tok-2", google.seen.get(google.seen.size() - 1).auth);
    }

    @Test
    public void aSecond401IsTokenExpired() {
        google.failNext("GET", "calendarList", FakeGoogleCalendar.error(401, "authError"));
        google.failNext("GET", "calendarList", FakeGoogleCalendar.error(401, "authError"));
        assertEquals(CalendarSyncError.TOKEN_EXPIRED, failureOf(trip("a")));
        assertEquals(1, tokens.reauthorized);
    }

    @Test
    public void aFailedReauthorizationSurfacesItsReason() {
        google.failNext("GET", "calendarList", FakeGoogleCalendar.error(401, "authError"));
        FakeTokens failing = new FakeTokens() {
            @Override
            public String reauthorize(String staleToken) throws CalendarSyncException {
                throw new CalendarSyncException(CalendarSyncError.CONSENT_CANCELLED);
            }
        };
        CalendarSyncService other = new CalendarSyncService(
                CalendarHttp.create(server.url("/calendar/v3/")), store, failing,
                email -> summary, slept::add);
        assertEquals(CalendarSyncError.CONSENT_CANCELLED, assertThrows(CalendarSyncException.class,
                () -> other.sync(trip("a"), USER, EMAIL)).kind());
    }

    @Test
    public void noTokenMeansNoRequests() {
        tokens.failure = new CalendarSyncException(CalendarSyncError.NOT_SIGNED_IN);
        assertEquals(CalendarSyncError.NOT_SIGNED_IN, failureOf(trip("a")));
        assertEquals(0, google.seen.size());
    }

    // ---- backoff ----

    @Test
    public void a429WaitsForRetryAfterThenSucceeds() throws Exception {
        google.failNext("GET", "calendarList", FakeGoogleCalendar.error(429, "rateLimitExceeded")
                .setHeader("Retry-After", "2"));
        SyncReport report = sync(trip("a"));
        assertEquals(1, report.inserted);
        assertEquals(java.util.Collections.singletonList(2_000L), slept);
    }

    @Test
    public void rateLimitedThreeTimesGivesUp() {
        for (int i = 0; i < 3; i++) {
            google.failNext("GET", "calendarList", FakeGoogleCalendar.error(429, "rateLimitExceeded"));
        }
        assertEquals(CalendarSyncError.RATE_LIMITED, failureOf(trip("a")));
        assertEquals(3, google.count("GET", "calendarList"));
        assertEquals(2, slept.size());
    }

    @Test
    public void aForbiddenRateLimitIsRetried() throws Exception {
        google.failNext("POST", "/calendars", FakeGoogleCalendar.error(403, "userRateLimitExceeded"));
        assertEquals(1, sync(trip("a")).inserted);
        assertEquals(1, slept.size());
    }

    @Test
    public void serverErrorsAreRetriedThenReported() throws Exception {
        google.failNext("GET", "calendarList", FakeGoogleCalendar.error(503, "backendError"));
        assertEquals(1, sync(trip("a")).inserted);
        store.clearCalendarId(USER);
        for (int i = 0; i < 3; i++) {
            google.failNext("GET", "calendarList", FakeGoogleCalendar.error(500, "backendError"));
        }
        assertEquals(CalendarSyncError.SERVER, failureOf(trip("a")));
    }

    // ---- errors ----

    @Test
    public void offlineIsReported() throws Exception {
        server.shutdown();
        assertEquals(CalendarSyncError.OFFLINE, failureOf(trip("a")));
    }

    @Test
    public void apiNotEnabledIsReportedWithoutRetry() {
        google.failNext("POST", "/calendars", FakeGoogleCalendar.error(403, "accessNotConfigured"));
        assertEquals(CalendarSyncError.API_NOT_ENABLED, failureOf(trip("a")));
        assertEquals(1, google.countExact("POST", "calendars"));
        assertTrue(slept.isEmpty());
    }

    @Test
    public void aBlockedAccountIsAccessBlocked() {
        google.failNext("POST", "/calendars", FakeGoogleCalendar.error(403, "forbidden"));
        assertEquals(CalendarSyncError.ACCESS_BLOCKED, failureOf(trip("a")));
    }

    @Test
    public void unexpectedStatusesAreUnknownAndLeakNothing() {
        google.failNext("POST", "/calendars",
                FakeGoogleCalendar.json(400, "{\"error\":{\"message\":\"bad tok-1 Stop a\"}}"));
        CalendarSyncException error = assertThrows(CalendarSyncException.class,
                () -> sync(trip("a")));
        assertEquals(CalendarSyncError.UNKNOWN, error.kind());
        assertEquals("UNKNOWN", error.getMessage());
        assertNull(error.getCause());
    }

    @Test
    public void aStoreThatCannotSaveIsUnknown() {
        CalendarSyncStore broken = new CalendarSyncStore() {
            @Override
            public String calendarId(String userId) {
                return null;
            }

            @Override
            public void saveCalendarId(String userId, String calendarId) {
                throw new IllegalStateException("disk");
            }

            @Override
            public void clearCalendarId(String userId) {
            }
        };
        CalendarSyncService other = new CalendarSyncService(
                CalendarHttp.create(server.url("/calendar/v3/")), broken, tokens,
                email -> summary, slept::add);
        assertEquals(CalendarSyncError.UNKNOWN, assertThrows(CalendarSyncException.class,
                () -> other.sync(trip("a"), USER, EMAIL)).kind());
    }

    // ---- guards ----

    @Test
    public void theSampleTripIsRejectedBeforeAnyRequest() {
        TripSnapshot flagged = trip("a");
        flagged.sample = true;
        assertEquals(CalendarSyncError.SAMPLE_TRIP, failureOf(flagged));
        TripSnapshot seeded = trip("a");
        seeded.id = SampleTripSeed.SEED_TRIP_ID;
        assertEquals(CalendarSyncError.SAMPLE_TRIP, failureOf(seeded));
        assertEquals(0, google.seen.size());
    }

    @Test
    public void anInvalidDateIsRejectedBeforeAnyRequest() {
        TripSnapshot bad = trip("a");
        bad.startDate = "";
        assertEquals(CalendarSyncError.INVALID_TRIP_DATE, failureOf(bad));
        assertEquals(0, google.seen.size());
    }

    // ---- bounded paging ----

    private String preseedCalendar() {
        String id = google.addCalendar(SUMMARY);
        store.saveCalendarId(USER, id);
        return id;
    }

    @Test(timeout = 20_000)
    public void aRepeatedEventPageTokenEndsTheSync() {
        preseedCalendar();
        google.stuckPageToken = "same";
        assertEquals(CalendarSyncError.UNKNOWN, failureOf(trip("a")));
        assertTrue(google.count("GET", "/events") <= 2);
        assertEquals(0, google.writes());
    }

    @Test(timeout = 20_000)
    public void endlessEventPagesStopAtFortyRequests() {
        preseedCalendar();
        google.endlessPages = true;
        assertEquals(CalendarSyncError.UNKNOWN, failureOf(trip("a")));
        assertEquals(40, google.count("GET", "/events"));
        assertEquals(0, google.writes());
    }

    @Test(timeout = 20_000)
    public void aRepeatedCalendarListTokenEndsTheLookupWithoutCreatingACalendar() {
        google.stuckPageToken = "same";
        assertEquals(CalendarSyncError.UNKNOWN, failureOf(trip("a")));
        assertTrue(google.count("GET", "calendarList") <= 2);
        assertEquals(0, google.countExact("POST", "calendars"));
    }

    @Test(timeout = 20_000)
    public void endlessCalendarListPagesStopAtFortyRequests() {
        google.endlessPages = true;
        assertEquals(CalendarSyncError.UNKNOWN, failureOf(trip("a")));
        assertEquals(40, google.count("GET", "calendarList"));
        assertEquals(0, google.countExact("POST", "calendars"));
    }

    @Test
    public void aCalendarFoundOnTheSecondListPageIsAdopted() throws Exception {
        google.addCalendar("Trippings - Someone Else");
        google.addCalendar("Work");
        String mine = google.addCalendar(SUMMARY);
        google.calendarPageSize = 2;
        SyncReport report = sync(trip("a"));
        assertFalse(report.calendarCreated);
        assertEquals(mine, store.calendarId(USER));
        assertEquals(2, google.count("GET", "calendarList"));
        assertEquals(0, google.countExact("POST", "calendars"));
    }

    // ---- response size cap ----

    @Test
    public void anOversizedResponseIsAFailureNotAnOutOfMemory() {
        StringBuilder pad = new StringBuilder("{\"items\":[],\"pad\":\"");
        for (int i = 0; i < 5 * 1024 * 1024; i++) {
            pad.append('x');
        }
        pad.append("\"}");
        google.failNext("GET", "calendarList", FakeGoogleCalendar.json(200, pad.toString()));
        assertEquals(CalendarSyncError.UNKNOWN, failureOf(trip("a")));
        assertEquals(0, google.countExact("POST", "calendars"));
    }

    // ---- a vanished event is not a vanished calendar ----

    @Test
    public void anEventDeletedBetweenListAndPutIsRecreatedAndTheCalendarKept() throws Exception {
        sync(trip("a"));
        String calendarId = store.calendarId(USER);
        for (int status : new int[]{404, 410}) {
            TripSnapshot changed = trip("a");
            changed.stops.get(0).name = "Renamed " + status;
            google.failNext("PUT", "/events/", FakeGoogleCalendar.error(status, "notFound"));
            google.seen.clear();
            SyncReport report = sync(changed);
            assertEquals(String.valueOf(status), 1, report.updated);
            assertFalse(report.calendarCreated);
            assertEquals(calendarId, store.calendarId(USER));
            assertEquals(1, google.calendars.size());
            assertEquals(1, google.events.size());
            assertTrue(google.events.toString().contains("Renamed " + status));
            assertEquals(1, google.count("POST", "/events"));
        }
    }

    // ---- sign-out mid-sync ----

    @Test
    public void signingOutMidSyncStopsFurtherRequests() {
        CalendarTokenHolder holder = new CalendarTokenHolder(new CalendarAuthorizer() {
            @Override
            public void authorize(String email, String staleToken, Listener listener) {
            }

            @Override
            public void resultFromIntent(android.content.Intent data, Listener listener) {
            }
        }, 100);
        holder.set(EMAIL, "tok-1");
        CalendarSyncStore signsOutAfterSaving = new CalendarSyncStore() {
            @Override
            public String calendarId(String userId) {
                return store.calendarId(userId);
            }

            @Override
            public void saveCalendarId(String userId, String calendarId) {
                store.saveCalendarId(userId, calendarId);
                holder.clear(); // the user signs out right after the calendar is created
            }

            @Override
            public void clearCalendarId(String userId) {
                store.clearCalendarId(userId);
            }
        };
        CalendarSyncService other = new CalendarSyncService(
                CalendarHttp.create(server.url("/calendar/v3/")), signsOutAfterSaving, holder,
                email -> summary, slept::add);
        assertEquals(CalendarSyncError.NOT_SIGNED_IN, assertThrows(CalendarSyncException.class,
                () -> other.sync(trip("a", "b"), USER, EMAIL)).kind());
        assertEquals(1, google.writes()); // only the calendar itself
        assertEquals(0, google.count("GET", "/events"));
        assertTrue(google.events.isEmpty());
    }

    // ---- calendar creation is attempted once ----

    @Test
    public void aServerErrorOnCreateIsNotRetriedAndTheNextSyncAdoptsTheCalendar() throws Exception {
        google.failNext("POST", "/calendars", FakeGoogleCalendar.error(503, "backendError"));
        assertEquals(CalendarSyncError.SERVER, failureOf(trip("a")));
        assertEquals(1, google.countExact("POST", "calendars"));
        assertTrue(slept.isEmpty());

        google.addCalendar(SUMMARY); // the create had actually gone through
        SyncReport next = sync(trip("a"));
        assertFalse(next.calendarCreated);
        assertEquals(1, google.countExact("POST", "calendars"));
        assertEquals(1, google.calendars.size());
    }

    @Test
    public void aRateLimitOnCreateIsNotRetried() {
        google.failNext("POST", "/calendars", FakeGoogleCalendar.error(429, "rateLimitExceeded"));
        assertEquals(CalendarSyncError.RATE_LIMITED, failureOf(trip("a")));
        assertEquals(1, google.countExact("POST", "calendars"));
        assertTrue(slept.isEmpty());
    }
}
