package com.itismob.s01.group01.tripfit.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.itismob.s01.group01.tripfit.auth.AuthRepository;
import com.itismob.s01.group01.tripfit.auth.AuthRepositoryTestFactory;
import com.itismob.s01.group01.tripfit.auth.InMemorySessionStore;
import com.itismob.s01.group01.tripfit.auth.Session;
import com.itismob.s01.group01.tripfit.auth.SessionEvents;
import com.itismob.s01.group01.tripfit.auth.SessionStore;
import com.itismob.s01.group01.tripfit.data.remote.SupabaseHttpTestSupport;
import com.itismob.s01.group01.tripfit.data.remote.dto.TripDocumentDeletion;
import com.itismob.s01.group01.tripfit.data.remote.UserScope;
import com.itismob.s01.group01.tripfit.data.remote.dto.TripDocumentRow;
import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.ResponseBody;
import retrofit2.Call;

public class TripBackupRepositoryTest {

    private static final String KEY = "legacy.fake.anon-key";
    private static final long NOW_MS = 1_000_000_000_000L;
    private static final long NOW_SEC = NOW_MS / 1000L;
    private static final String TRIP_ID = "123e4567-e89b-12d3-a456-426614174000";
    private static final String USER = "user-1";
    private static final String ACCESS = "old-access-token-xyz";
    private static final String TITLE_MARKER = "Secret-Honeymoon-Title";
    private static final String REFRESHED_SESSION = "{\"access_token\":\"new-access\",\"token_type\":\"bearer\","
            + "\"expires_in\":3600,\"refresh_token\":\"new-refresh\","
            + "\"user\":{\"id\":\"user-1\",\"email\":\"traveler@example.test\"}}";
    private static final String DEAD_REFRESH = "{\"code\":400,\"error_code\":\"refresh_token_not_found\","
            + "\"msg\":\"Invalid Refresh Token: Refresh Token Not Found\"}";

    private MockWebServer server;
    private HttpUrl base;
    private InMemorySessionStore store;
    private final SessionEvents events = new SessionEvents();
    private final List<String> logLines = new ArrayList<>();
    private final List<String> errorLogs = new ArrayList<>();
    private final AtomicBoolean enabled = new AtomicBoolean(true);
    private TripBackupRepository repo;

    @Before
    public void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        base = server.url("/");
        store = new InMemorySessionStore();
        store.save(session(USER, ACCESS));
        repo = repoOver(store, store);
    }

    @After
    public void tearDown() throws IOException {
        server.shutdown();
    }

    private static Session session(String userId, String access) {
        return new Session(access, access + "-refresh", NOW_SEC + 3600, userId, "traveler@example.test");
    }

    /** {@code refresherStore} feeds the HTTP chain; {@code repoStore} is what the repository reads. */
    private TripBackupRepository repoOver(SessionStore refresherStore, SessionStore repoStore) {
        AuthRepository auth = AuthRepositoryTestFactory.forServer(base.toString(), KEY, refresherStore, () -> NOW_MS);
        OkHttpClient client = SupabaseHttpTestSupport.userOrAnonFor(base, KEY, auth, events,
                line -> { synchronized (logLines) { logLines.add(line); } }, () -> NOW_MS);
        TripBackupApi api = TripBackupRepository.apiFor(client, base.toString());
        return new TripBackupRepository(api, repoStore, () -> NOW_MS, enabled::get, errorLogs::add);
    }

    private static TripSnapshot snapshot() {
        String json = "{\"schema\":1,\"trip\":{\"id\":\"" + TRIP_ID + "\",\"name\":\"" + TITLE_MARKER
                + "\",\"placeId\":null},\"items\":[],\"doc\":{\"note\":\"hi\"}}";
        return TripSnapshot.ok(TRIP_ID, json, json.length(), json.length() + 8);
    }

    private RecordedRequest take() throws InterruptedException {
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull("expected a request", request);
        return request;
    }

    private JsonObject body(RecordedRequest request) {
        return JsonParser.parseString(request.getBody().readUtf8()).getAsJsonObject();
    }

    private void respond(int code) {
        server.enqueue(new MockResponse().setResponseCode(code));
    }

    private void respondBody(int code, String body) {
        server.enqueue(new MockResponse().setResponseCode(code).setBody(body));
    }

    private AuthRepository refresher() {
        return AuthRepositoryTestFactory.forServer(base.toString(), KEY, store, () -> NOW_MS);
    }

    private static SessionStore flippingStore(InMemorySessionStore store) {
        return new SessionStore() {
            @Override
            public Session get() {
                Session seen = store.get();
                store.save(session("user-2", "other-access"));
                return seen;
            }

            @Override
            public void save(Session session) {
                store.save(session);
            }

            @Override
            public void clear() {
                store.clear();
            }
        };
    }

    /** A Call whose execute() throws {@code error}. */
    @SuppressWarnings("unchecked")
    private static Call<ResponseBody> throwingCall(RuntimeException error) {
        return (Call<ResponseBody>) Proxy.newProxyInstance(Call.class.getClassLoader(),
                new Class<?>[]{Call.class}, (proxy, method, args) -> {
                    if (method.getName().equals("execute")) {
                        throw error;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private TripBackupRepository repoWithApi(TripBackupApi api) {
        return new TripBackupRepository(api, store, () -> NOW_MS, enabled::get, errorLogs::add);
    }

    // ---- request shape ----

    @Test
    public void upload_postsToTripDocumentsWithOnConflictUserIdTripId() throws Exception {
        respond(201);

        assertEquals(UploadOutcome.SUCCESS, repo.uploadNow(USER, snapshot()));

        RecordedRequest request = take();
        assertEquals("POST", request.getMethod());
        assertEquals("/rest/v1/trip_documents", request.getRequestUrl().encodedPath());
        assertEquals("user_id,trip_id", request.getRequestUrl().queryParameter("on_conflict"));
    }

    @Test
    public void upload_sendsMergeDuplicatesReturnMinimalPrefer() throws Exception {
        respond(201);
        repo.uploadNow(USER, snapshot());

        RecordedRequest request = take();
        assertEquals("resolution=merge-duplicates,return=minimal", request.getHeader("Prefer"));
        assertTrue(request.getHeader("Content-Type").startsWith("application/json"));
    }

    @Test
    public void upload_bodyHasNoUserIdOrUpdatedAtKey() throws Exception {
        respond(201);
        repo.uploadNow(USER, snapshot());

        JsonObject row = body(take());
        assertFalse(row.has("user_id"));
        assertFalse(row.has("updated_at"));
        assertFalse(row.has("deleted_at"));
        assertEquals(3, row.size());
    }

    @Test
    public void upload_bodyDocIsJsonObjectAndSchema1AndTripId() throws Exception {
        respond(201);
        repo.uploadNow(USER, snapshot());

        JsonObject row = body(take());
        assertEquals(TRIP_ID, row.get("trip_id").getAsString());
        assertEquals(1, row.get("schema").getAsInt());
        JsonElement doc = row.get("doc");
        assertTrue("doc must be a JSON object, not a string", doc.isJsonObject());
        assertEquals(TITLE_MARKER, doc.getAsJsonObject().getAsJsonObject("trip").get("name").getAsString());
        assertTrue("nulls inside the doc must survive",
                doc.getAsJsonObject().getAsJsonObject("trip").has("placeId"));
    }

    @Test
    public void upload_sendsUserBearerAndApikey() throws Exception {
        respond(201);
        repo.uploadNow(USER, snapshot());

        RecordedRequest request = take();
        assertEquals("Bearer " + ACCESS, request.getHeader("Authorization"));
        assertEquals(KEY, request.getHeader("apikey"));
    }

    // ---- 401 handling ----

    @Test(timeout = 60_000)
    public void upload_401_refreshesThenRetriesOnceAndSucceeds() throws Exception {
        AtomicInteger tokenCalls = new AtomicInteger();
        AtomicInteger restCalls = new AtomicInteger();
        List<String> restAuth = new ArrayList<>();
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                if (request.getPath().startsWith("/auth/v1/token")) {
                    tokenCalls.incrementAndGet();
                    return new MockResponse().setResponseCode(200).setBody(REFRESHED_SESSION);
                }
                restCalls.incrementAndGet();
                synchronized (restAuth) {
                    restAuth.add(request.getHeader("Authorization"));
                }
                return "Bearer new-access".equals(request.getHeader("Authorization"))
                        ? new MockResponse().setResponseCode(201)
                        : new MockResponse().setResponseCode(401);
            }
        });

        assertEquals(UploadOutcome.SUCCESS, repo.uploadNow(USER, snapshot()));

        assertEquals(1, tokenCalls.get());
        assertEquals(2, restCalls.get());
        assertEquals("Bearer " + ACCESS, restAuth.get(0));
        assertEquals("Bearer new-access", restAuth.get(1));
    }

    @Test(timeout = 60_000)
    public void upload_401ThenRefreshInvalid_returnsSignedOut_andNoLoop() throws Exception {
        AtomicInteger tokenCalls = new AtomicInteger();
        AtomicInteger restCalls = new AtomicInteger();
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                if (request.getPath().startsWith("/auth/v1/token")) {
                    tokenCalls.incrementAndGet();
                    return new MockResponse().setResponseCode(400).setBody(DEAD_REFRESH);
                }
                restCalls.incrementAndGet();
                return new MockResponse().setResponseCode(401);
            }
        });

        assertEquals(UploadOutcome.SIGNED_OUT, repo.uploadNow(USER, snapshot()));

        assertEquals(1, tokenCalls.get());
        assertEquals(1, restCalls.get());
    }

    @Test(timeout = 60_000)
    public void upload_401WhileSessionRemains_isRetryable() throws Exception {
        // Refresh succeeds but the server keeps rejecting: one retry only, then RETRYABLE.
        AtomicInteger restCalls = new AtomicInteger();
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                if (request.getPath().startsWith("/auth/v1/token")) {
                    return new MockResponse().setResponseCode(200).setBody(REFRESHED_SESSION);
                }
                restCalls.incrementAndGet();
                return new MockResponse().setResponseCode(401);
            }
        });

        assertEquals(UploadOutcome.RETRYABLE, repo.uploadNow(USER, snapshot()));
        assertEquals(2, restCalls.get());
    }

    // ---- error mapping ----

    @Test(timeout = 30_000)
    public void upload_connectionRefused_isRetryable() throws Exception {
        server.shutdown(); // nothing listens any more: ConnectException, deterministically

        assertEquals(UploadOutcome.RETRYABLE, repo.uploadNow(USER, snapshot()));
    }

    @Test
    public void upload_5xxAnd429And402_areRetryable() {
        for (int code : new int[]{500, 502, 503, 504, 429, 402}) {
            respond(code);
            assertEquals("HTTP " + code, UploadOutcome.RETRYABLE, repo.uploadNow(USER, snapshot()));
        }
    }

    @Test(timeout = 30_000)
    public void upload_408_isRetryable_afterOkHttpResendsOnce() {
        // OkHttp transparently re-sends a request once after a 408, so two responses are consumed.
        respond(408);
        respond(408);

        assertEquals(UploadOutcome.RETRYABLE, repo.uploadNow(USER, snapshot()));
        assertEquals(2, server.getRequestCount());
    }

    @Test
    public void upload_409_serializationOrDeadlock_isRetryable() {
        respondBody(409, "{\"code\":\"40001\",\"message\":\"could not serialize\"}");
        respondBody(409, "{\"code\":\"40P01\",\"message\":\"deadlock detected\"}");

        assertEquals(UploadOutcome.RETRYABLE, repo.uploadNow(USER, snapshot()));
        assertEquals(UploadOutcome.RETRYABLE, repo.uploadNow(USER, snapshot()));
    }

    @Test
    public void upload_409ForeignKey23503_accountGone_isPermanent() {
        respondBody(409, "{\"code\":\"23503\",\"message\":\"violates foreign key constraint\"}");

        assertEquals(UploadOutcome.PERMANENT, repo.uploadNow(USER, snapshot()));
    }

    @Test
    public void upload_409OtherOrNoCode_isRetryable() {
        respondBody(409, "{\"code\":\"23505\",\"message\":\"duplicate key\"}");
        respond(409);

        assertEquals(UploadOutcome.RETRYABLE, repo.uploadNow(USER, snapshot()));
        assertEquals(UploadOutcome.RETRYABLE, repo.uploadNow(USER, snapshot()));
    }

    @Test
    public void upload_413_isTooLarge() {
        respond(413);

        assertEquals(UploadOutcome.TOO_LARGE, repo.uploadNow(USER, snapshot()));
    }

    @Test
    public void upload_404MissingTableDuringDeploy_isRetryable() {
        respondBody(404, "{\"code\":\"PGRST205\",\"message\":\"Could not find the table\"}");
        respond(404);

        assertEquals(UploadOutcome.RETRYABLE, repo.uploadNow(USER, snapshot()));
        assertEquals(UploadOutcome.RETRYABLE, repo.uploadNow(USER, snapshot()));
    }

    @Test
    public void upload_schemaCacheStaleColumn_PGRST204_isRetryable() {
        respondBody(400, "{\"code\":\"PGRST204\",\"message\":\"Could not find the column in the schema cache\"}");

        assertEquals(UploadOutcome.RETRYABLE, repo.uploadNow(USER, snapshot()));
    }

    @Test
    public void upload_redirect3xx_isPermanent_andNotFollowed() {
        server.enqueue(new MockResponse().setResponseCode(302).setHeader("Location", "http://elsewhere.invalid/x"));

        assertEquals(UploadOutcome.PERMANENT, repo.uploadNow(USER, snapshot()));
        assertEquals(1, server.getRequestCount());
    }

    @Test
    public void upload_retryAfterHeader_doesNotChangeOutcome() {
        server.enqueue(new MockResponse().setResponseCode(429).setHeader("Retry-After", "120"));

        assertEquals(UploadOutcome.RETRYABLE, repo.uploadNow(USER, snapshot()));
    }

    @Test
    public void upload_400_403_422_418_arePermanent() {
        for (int code : new int[]{400, 403, 422, 418}) {
            respond(code);
            assertEquals("HTTP " + code, UploadOutcome.PERMANENT, repo.uploadNow(USER, snapshot()));
        }
    }

    @Test
    public void upload_23514Body_isTooLarge() {
        server.enqueue(new MockResponse().setResponseCode(400).setBody(
                "{\"code\":\"23514\",\"details\":\"Failing row contains (" + TITLE_MARKER + ")\","
                        + "\"hint\":null,\"message\":\"new row violates check constraint\"}"));

        assertEquals(UploadOutcome.TOO_LARGE, repo.uploadNow(USER, snapshot()));
    }

    @Test
    public void upload_emptyErrorBody_isPermanent() {
        respond(400);

        assertEquals(UploadOutcome.PERMANENT, repo.uploadNow(USER, snapshot()));
    }

    @Test
    public void upload_errorCodeBeyond4096Bytes_isIgnored() {
        StringBuilder padding = new StringBuilder("{\"message\":\"");
        for (int i = 0; i < 5000; i++) {
            padding.append('x');
        }
        padding.append("\",\"code\":\"23514\"}");
        respondBody(400, padding.toString());

        assertEquals(UploadOutcome.PERMANENT, repo.uploadNow(USER, snapshot()));
    }

    @Test
    public void upload_errorCodeWithinFirst4096Bytes_isReadFromLargeBody() {
        StringBuilder body = new StringBuilder("{\"code\":\"23514\",\"message\":\"");
        for (int i = 0; i < 10_000; i++) {
            body.append('x');
        }
        body.append("\"}");
        respondBody(400, body.toString());

        assertEquals(UploadOutcome.TOO_LARGE, repo.uploadNow(USER, snapshot()));
    }

    @Test
    public void upload_22P05Body_isPermanent() {
        server.enqueue(new MockResponse().setResponseCode(400).setBody(
                "{\"code\":\"22P05\",\"message\":\"unsupported Unicode escape sequence\"}"));

        assertEquals(UploadOutcome.PERMANENT, repo.uploadNow(USER, snapshot()));
    }

    // ---- local guards: no network ----

    @Test
    public void upload_noSession_doesNotTouchNetwork() {
        store.clear();

        assertEquals(UploadOutcome.SIGNED_OUT, repo.uploadNow(USER, snapshot()));
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void upload_sessionBelongsToOtherUser_returnsSignedOut_andSendsNothing() {
        store.save(session("user-2", "other-access"));

        assertEquals(UploadOutcome.SIGNED_OUT, repo.uploadNow(USER, snapshot()));
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void upload_accountSwitchesAfterCheck_sessionChanged_mapsToSignedOut() {
        // The repository's own check sees user-1; the account then flips before the request goes out.
        SessionStore flipping = new SessionStore() {
            @Override
            public Session get() {
                Session seen = store.get();
                store.save(session("user-2", "other-access"));
                return seen;
            }

            @Override
            public void save(Session session) {
                store.save(session);
            }

            @Override
            public void clear() {
                store.clear();
            }
        };
        TripBackupRepository racing = repoOver(store, flipping);

        assertEquals(UploadOutcome.SIGNED_OUT, racing.uploadNow(USER, snapshot()));
        assertEquals("nothing may reach the server under another user's token", 0, server.getRequestCount());
    }

    @Test
    public void upload_ineligibleTrip_returnsPermanentWithoutNetwork() {
        String sampleId = SampleTripSeed.SEED_TRIP_ID;
        TripSnapshot sample = TripSnapshot.ok(sampleId, "{}", 2, 2);
        TripSnapshot notUuid = TripSnapshot.ok("trip-1", "{}", 2, 2);

        assertEquals(UploadOutcome.PERMANENT, repo.uploadNow(USER, sample));
        assertEquals(UploadOutcome.PERMANENT, repo.uploadNow(USER, notUuid));
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void upload_snapshotTooLarge_returnsTooLargeWithoutNetwork() {
        assertEquals(UploadOutcome.TOO_LARGE, repo.uploadNow(USER, TripSnapshot.tooLarge(TRIP_ID, 2_000_000, 2_100_000)));
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void upload_snapshotInvalid_returnsInvalidWithoutNetwork() {
        assertEquals(UploadOutcome.INVALID, repo.uploadNow(USER, TripSnapshot.invalid(TRIP_ID)));
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void upload_nullArguments_areHandledWithoutNetwork() {
        assertEquals(UploadOutcome.INVALID, repo.uploadNow(USER, null));
        assertEquals(UploadOutcome.SIGNED_OUT, repo.uploadNow(null, snapshot()));
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void upload_sessionStoreThrows_isSignedOut() {
        SessionStore broken = new SessionStore() {
            @Override
            public Session get() {
                throw new IllegalStateException("boom " + ACCESS);
            }

            @Override
            public void save(Session session) {
            }

            @Override
            public void clear() {
            }
        };

        assertEquals(UploadOutcome.SIGNED_OUT, repoOver(store, broken).uploadNow(USER, snapshot()));
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void upload_okSnapshotWithNullJson_isInvalid_withoutNetwork() {
        assertEquals(UploadOutcome.INVALID, repo.uploadNow(USER, TripSnapshot.ok(TRIP_ID, null, 0, 0)));
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void upload_okSnapshotWithMalformedOrNonObjectJson_isInvalid_withoutNetwork() {
        for (String json : new String[]{"{not json", "[]", "null", "\"text\"", "42", ""}) {
            assertEquals(json, UploadOutcome.INVALID,
                    repo.uploadNow(USER, TripSnapshot.ok(TRIP_ID, json, json.length(), json.length())));
        }
        assertEquals(0, server.getRequestCount());
    }

    // ---- runtime failures ----

    @Test
    public void upload_runtimeExceptionBuildingCall_isRetryable_andLogsOnlyClassName() {
        TripBackupApi api = new TripBackupApi() {
            @Override
            public Call<ResponseBody> upsert(TripDocumentRow row, UserScope scope) {
                throw new IllegalStateException("parse error with " + ACCESS + " " + TITLE_MARKER);
            }

            @Override
            public Call<ResponseBody> markDeleted(String filter, TripDocumentDeletion body, UserScope scope) {
                throw new IllegalArgumentException("bad " + ACCESS);
            }
        };
        TripBackupRepository throwing = repoWithApi(api);

        assertEquals(UploadOutcome.RETRYABLE, throwing.uploadNow(USER, snapshot()));
        assertEquals(UploadOutcome.RETRYABLE, throwing.markDeletedNow(USER, TRIP_ID));

        assertEquals(2, errorLogs.size());
        assertTrue(errorLogs.get(0).contains("IllegalStateException"));
        assertTrue(errorLogs.get(1).contains("IllegalArgumentException"));
        for (String line : errorLogs) {
            assertFalse(line, line.contains(ACCESS));
            assertFalse(line, line.contains(TITLE_MARKER));
            assertFalse(line, line.contains("parse error"));
        }
    }

    @Test
    public void upload_runtimeExceptionDuringExecute_isRetryable() {
        TripBackupApi api = new TripBackupApi() {
            @Override
            public Call<ResponseBody> upsert(TripDocumentRow row, UserScope scope) {
                return throwingCall(new UnsupportedOperationException("secret " + ACCESS));
            }

            @Override
            public Call<ResponseBody> markDeleted(String filter, TripDocumentDeletion body, UserScope scope) {
                return throwingCall(new UnsupportedOperationException("secret " + ACCESS));
            }
        };

        assertEquals(UploadOutcome.RETRYABLE, repoWithApi(api).uploadNow(USER, snapshot()));
        assertEquals(UploadOutcome.RETRYABLE, repoWithApi(api).markDeletedNow(USER, TRIP_ID));
        assertTrue(errorLogs.get(0).contains("UnsupportedOperationException"));
        assertFalse(errorLogs.get(0).contains(ACCESS));
    }

    // ---- consent gate ----

    @Test
    public void upload_backupDisabled_returnsDisabled_withoutNetwork() {
        enabled.set(false);

        assertEquals(UploadOutcome.DISABLED, repo.uploadNow(USER, snapshot()));
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void markDeleted_backupDisabled_returnsDisabled_withoutNetwork() {
        enabled.set(false);

        assertEquals(UploadOutcome.DISABLED, repo.markDeletedNow(USER, TRIP_ID));
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void disabled_winsOverSignedOutAndOtherGuards() {
        enabled.set(false);
        store.clear();

        assertEquals(UploadOutcome.DISABLED, repo.uploadNow(USER, null));
        assertEquals(UploadOutcome.DISABLED, repo.markDeletedNow(null, null));
    }

    @Test
    public void backupEnabledSupplierThrows_isTreatedAsDisabled() {
        TripBackupRepository broken = new TripBackupRepository(
                TripBackupRepository.apiFor(new OkHttpClient(), base.toString()), store, () -> NOW_MS,
                () -> { throw new IllegalStateException("prefs"); }, errorLogs::add);

        assertEquals(UploadOutcome.DISABLED, broken.uploadNow(USER, snapshot()));
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void reEnabled_afterDisabled_sendsAgain() {
        enabled.set(false);
        assertEquals(UploadOutcome.DISABLED, repo.uploadNow(USER, snapshot()));
        enabled.set(true);
        respond(201);

        assertEquals(UploadOutcome.SUCCESS, repo.uploadNow(USER, snapshot()));
    }

    // ---- create() ----
    // create() uses the real clock, so these tests store a session that is valid right now;
    // an expired one would trigger a proactive refresh against the mock auth endpoint.

    private void useSessionValidAgainstRealClock() {
        store.save(new Session(ACCESS, ACCESS + "-refresh", System.currentTimeMillis() / 1000L + 3600,
                USER, "traveler@example.test"));
    }

    @Test(timeout = 30_000)
    public void create_httpUrl_usesPlaceholderHost_andLeaksNoCredentials() {
        useSessionValidAgainstRealClock();
        TripBackupRepository created = TripBackupRepository.create(base.toString(), KEY, store, refresher(),
                events, () -> NOW_MS, () -> true);

        assertEquals(UploadOutcome.RETRYABLE, created.uploadNow(USER, snapshot()));
        assertEquals("cleartext URL must never receive a request", 0, server.getRequestCount());
    }

    @Test(timeout = 30_000)
    public void create_blankOrNullUrl_usesPlaceholderHost() {
        useSessionValidAgainstRealClock();
        for (String url : new String[]{"", "   ", null, "not a url"}) {
            TripBackupRepository created = TripBackupRepository.create(url, KEY, store, refresher(),
                    events, () -> NOW_MS, () -> true);
            assertEquals(String.valueOf(url), UploadOutcome.RETRYABLE, created.uploadNow(USER, snapshot()));
        }
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void create_defaultsToBackupDisabled() {
        TripBackupRepository created = TripBackupRepository.create(base.toString(), KEY, store, refresher(),
                events, () -> NOW_MS);

        assertEquals(UploadOutcome.DISABLED, created.uploadNow(USER, snapshot()));
    }

    // ---- soft delete ----

    @Test
    public void markDeleted_patchesDeletedAtFilteredByTripIdWithIsoUtc() throws Exception {
        respond(204);

        assertEquals(UploadOutcome.SUCCESS, repo.markDeletedNow(USER, TRIP_ID));

        RecordedRequest request = take();
        assertEquals("PATCH", request.getMethod());
        assertEquals("/rest/v1/trip_documents", request.getRequestUrl().encodedPath());
        assertEquals("eq." + TRIP_ID, request.getRequestUrl().queryParameter("trip_id"));
        assertEquals("return=minimal", request.getHeader("Prefer"));
        assertEquals("Bearer " + ACCESS, request.getHeader("Authorization"));
        JsonObject patch = body(request);
        assertEquals(1, patch.size());
        assertEquals("2001-09-09T01:46:40.000Z", patch.get("deleted_at").getAsString());
    }

    @Test
    public void markDeleted_noRowMatched_204_isSuccess() {
        // PostgREST answers 204 even when the PATCH matched zero rows: S8d must order delete
        // after any in-flight upload (per-trip unique work).
        respond(204);

        assertEquals(UploadOutcome.SUCCESS, repo.markDeletedNow(USER, TRIP_ID));
    }

    @Test
    public void isoUtc_formatsNonZeroMillis() {
        assertEquals("2001-09-09T01:46:40.004Z", TripBackupRepository.isoUtc(NOW_MS + 4));
        assertEquals("2001-09-09T01:46:40.999Z", TripBackupRepository.isoUtc(NOW_MS + 999));
    }

    @Test
    public void markDeleted_5xx429409_areRetryable() {
        for (int code : new int[]{500, 503, 429, 409, 404, 402}) {
            respond(code);
            assertEquals("HTTP " + code, UploadOutcome.RETRYABLE, repo.markDeletedNow(USER, TRIP_ID));
        }
    }

    @Test
    public void markDeleted_4xxClient_arePermanent() {
        for (int code : new int[]{400, 403, 422}) {
            respond(code);
            assertEquals("HTTP " + code, UploadOutcome.PERMANENT, repo.markDeletedNow(USER, TRIP_ID));
        }
    }

    @Test
    public void markDeleted_413_isTooLarge() {
        respond(413);

        assertEquals(UploadOutcome.TOO_LARGE, repo.markDeletedNow(USER, TRIP_ID));
    }

    @Test(timeout = 30_000)
    public void markDeleted_connectionRefused_isRetryable() throws Exception {
        server.shutdown();

        assertEquals(UploadOutcome.RETRYABLE, repo.markDeletedNow(USER, TRIP_ID));
    }

    @Test
    public void markDeleted_ineligibleTrip_isPermanent_withoutNetwork() {
        assertEquals(UploadOutcome.PERMANENT, repo.markDeletedNow(USER, SampleTripSeed.SEED_TRIP_ID));
        assertEquals(UploadOutcome.PERMANENT, repo.markDeletedNow(USER, null));
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void markDeleted_sessionOfOtherUser_isSignedOut_withoutNetwork() {
        store.save(session("user-2", "other-access"));

        assertEquals(UploadOutcome.SIGNED_OUT, repo.markDeletedNow(USER, TRIP_ID));
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void markDeleted_noSession_isSignedOut_withoutNetwork() {
        store.clear();

        assertEquals(UploadOutcome.SIGNED_OUT, repo.markDeletedNow(USER, TRIP_ID));
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void markDeleted_accountSwitchesAfterCheck_sessionChanged_mapsToSignedOut() {
        TripBackupRepository racing = repoOver(store, flippingStore(store));

        assertEquals(UploadOutcome.SIGNED_OUT, racing.markDeletedNow(USER, TRIP_ID));
        assertEquals(0, server.getRequestCount());
    }

    // ---- security ----

    @Test
    public void security_httpLogsHoldNoTokenOrTripContent_andErrorBodyIsNeverLogged() {
        respond(201);
        repo.uploadNow(USER, snapshot());
        respondBody(400, "{\"code\":\"23514\",\"details\":\"Failing row contains (" + TITLE_MARKER + ")\"}");
        repo.uploadNow(USER, snapshot());

        List<String> lines;
        synchronized (logLines) {
            lines = new ArrayList<>(logLines);
        }
        assertFalse("the logger must have seen the requests", lines.isEmpty());
        boolean sawRequestLine = false;
        for (String line : lines) {
            sawRequestLine |= line.contains("/rest/v1/trip_documents");
            assertFalse(line, line.contains(ACCESS));
            assertFalse(line, line.contains(TITLE_MARKER));
            assertFalse(line, line.contains("Bearer"));
        }
        assertTrue("expected the request line in the log", sawRequestLine);
        assertTrue(errorLogs.isEmpty());
    }

    @Test
    public void security_dtoToStringRedactsDocument() {
        TripDocumentRow row = TripDocumentRow.of(TRIP_ID, JsonParser.parseString(snapshot().getJson()), 1);

        assertFalse(row.toString().contains(TITLE_MARKER));
    }
}
