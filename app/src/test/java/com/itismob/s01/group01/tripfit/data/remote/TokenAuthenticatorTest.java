package com.itismob.s01.group01.tripfit.data.remote;

import static com.itismob.s01.group01.tripfit.data.remote.FakeTokenRefresher.NOW_MS;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.auth.AuthError;
import com.itismob.s01.group01.tripfit.auth.AuthRepository;
import com.itismob.s01.group01.tripfit.auth.AuthRepositoryTestFactory;
import com.itismob.s01.group01.tripfit.auth.AuthResult;
import com.itismob.s01.group01.tripfit.auth.InMemorySessionStore;
import com.itismob.s01.group01.tripfit.auth.Session;
import com.itismob.s01.group01.tripfit.auth.SessionEvents;
import com.itismob.s01.group01.tripfit.auth.TokenRefresher;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;

public class TokenAuthenticatorTest {

    private static final String KEY = "legacy.fake.anon-key";
    private static final String REFRESHED_SESSION = "{\"access_token\":\"new-access\",\"token_type\":\"bearer\","
            + "\"expires_in\":3600,\"refresh_token\":\"new-refresh\","
            + "\"user\":{\"id\":\"user-1\",\"email\":\"traveler@example.test\"}}";

    private MockWebServer server;
    private HttpUrl base;
    private final SessionEvents events = new SessionEvents();
    private final AtomicInteger invalidated = new AtomicInteger();
    private final FakeTokenRefresher refresher = new FakeTokenRefresher();

    @Before
    public void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        base = server.url("/");
        events.register(invalidated::incrementAndGet);
    }

    @After
    public void tearDown() throws IOException {
        server.shutdown();
    }

    /** The production client (interceptor + authenticator) against the plain-http MockWebServer. */
    private OkHttpClient userOrAnonClient(TokenRefresher r) {
        return SupabaseHttp.userOrAnonFor(base, KEY, r, events, false, s -> { }, () -> NOW_MS);
    }

    /** Authenticator only: the request carries whatever Authorization the test sets. */
    private OkHttpClient authenticatorOnly(TokenRefresher r) {
        return new OkHttpClient.Builder()
                .authenticator(new TokenAuthenticator(base, KEY, r, events))
                .build();
    }

    private Response get(OkHttpClient client, String path, String bearer) throws IOException {
        Request.Builder b = new Request.Builder().url(base.resolve(path));
        if (bearer != null) {
            b.header("Authorization", "Bearer " + bearer);
        }
        return client.newCall(b.build()).execute();
    }

    private List<RecordedRequest> drain(int count) throws InterruptedException {
        List<RecordedRequest> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            out.add(server.takeRequest(5, TimeUnit.SECONDS));
        }
        return out;
    }

    @Test
    public void on401_refreshesOnceAndRetriesWithNewToken() throws Exception {
        refresher.signedInAs("old-access").refreshSucceedsWith("new-access");
        server.enqueue(new MockResponse().setResponseCode(401));
        server.enqueue(new MockResponse().setResponseCode(200).setBody("[]"));

        try (Response r = get(authenticatorOnly(refresher), "/rest/v1/cities", "old-access")) {
            assertEquals(200, r.code());
        }

        List<RecordedRequest> requests = drain(2);
        assertEquals("Bearer old-access", requests.get(0).getHeader("Authorization"));
        assertEquals("Bearer new-access", requests.get(1).getHeader("Authorization"));
        assertEquals(1, refresher.refreshCalls.get());
        assertEquals("old-access", refresher.staleTokens.get(0));
        assertEquals(0, invalidated.get());
    }

    @Test
    public void retry_keepsApikeyHeader() throws Exception {
        refresher.signedInAs("old-access").refreshSucceedsWith("new-access");
        server.enqueue(new MockResponse().setResponseCode(401));
        server.enqueue(new MockResponse().setResponseCode(200).setBody("[]"));
        OkHttpClient client = userOrAnonClient(refresher);

        try (Response r = client.newCall(new Request.Builder().url(base.resolve("/rest/v1/cities")).build()).execute()) {
            assertEquals(200, r.code());
        }

        for (RecordedRequest req : drain(2)) {
            assertEquals(KEY, req.getHeader("apikey"));
        }
    }

    @Test(timeout = 60_000)
    public void concurrent401s_repositoryLockSingleFlights_oneTokenRequest() throws Exception {
        InMemorySessionStore store = new InMemorySessionStore();
        store.save(new Session("old-access", "old-refresh", FakeTokenRefresher.NOW_SEC + 3600,
                "user-1", "traveler@example.test"));
        AtomicInteger tokenRequests = new AtomicInteger();
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) throws InterruptedException {
                String path = request.getPath();
                if (path.startsWith("/auth/v1/token")) {
                    tokenRequests.incrementAndGet();
                    Thread.sleep(300); // keep the refresh in flight so the other 401s pile up behind it
                    return new MockResponse().setResponseCode(200).setBody(REFRESHED_SESSION);
                }
                if (path.startsWith("/rest/v1/")) {
                    return "Bearer new-access".equals(request.getHeader("Authorization"))
                            ? new MockResponse().setResponseCode(200).setBody("[]")
                            : new MockResponse().setResponseCode(401);
                }
                return new MockResponse().setResponseCode(404);
            }
        });
        AuthRepository repo = AuthRepositoryTestFactory.forServer(base.toString(), KEY, store, () -> NOW_MS);
        OkHttpClient client = userOrAnonClient(repo);

        int threads = 8;
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        List<Integer> codes = Collections.synchronizedList(new ArrayList<>());
        List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());
        for (int i = 0; i < threads; i++) {
            new Thread(() -> {
                try {
                    start.await();
                    try (Response r = client.newCall(new Request.Builder()
                            .url(base.resolve("/rest/v1/cities")).build()).execute()) {
                        codes.add(r.code());
                    }
                } catch (Throwable t) {
                    errors.add(t);
                } finally {
                    done.countDown();
                }
            }).start();
        }
        start.countDown();
        assertTrue("threads finished", done.await(45, TimeUnit.SECONDS));

        assertEquals(errors.toString(), 0, errors.size());
        assertEquals(Collections.nCopies(threads, 200), codes);
        assertEquals("exactly one /token request", 1, tokenRequests.get());
        assertEquals("new-access", store.get().accessToken);
        assertEquals(0, invalidated.get());
    }

    @Test
    public void laterThreadReusesTokenAlreadyRefreshed() throws Exception {
        InMemorySessionStore store = new InMemorySessionStore();
        Session alreadyRefreshed = new Session("new-access", "new-refresh", FakeTokenRefresher.NOW_SEC + 3600,
                "user-1", "traveler@example.test");
        store.save(alreadyRefreshed);
        AtomicInteger tokenRequests = new AtomicInteger();
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                if (request.getPath().startsWith("/auth/v1/token")) {
                    tokenRequests.incrementAndGet();
                    return new MockResponse().setResponseCode(200).setBody(REFRESHED_SESSION);
                }
                return "Bearer new-access".equals(request.getHeader("Authorization"))
                        ? new MockResponse().setResponseCode(200).setBody("[]")
                        : new MockResponse().setResponseCode(401);
            }
        });
        AuthRepository repo = AuthRepositoryTestFactory.forServer(base.toString(), KEY, store, () -> NOW_MS);

        // This request left with the stale token before another thread rotated the session.
        try (Response r = get(authenticatorOnly(repo), "/rest/v1/cities", "old-access")) {
            assertEquals(200, r.code());
        }

        assertEquals(0, tokenRequests.get());
        assertSame(alreadyRefreshed, store.get());
    }

    @Test
    public void retryStill401_doesNotLoop() throws Exception {
        refresher.signedInAs("old-access").refreshSucceedsWith("new-access");
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                return new MockResponse().setResponseCode(401);
            }
        });

        try (Response r = get(authenticatorOnly(refresher), "/rest/v1/cities", "old-access")) {
            assertEquals(401, r.code());
        }

        assertEquals(2, server.getRequestCount());
        assertEquals(1, refresher.refreshCalls.get());
        assertEquals(0, invalidated.get());
    }

    @Test
    public void refreshReturnsSameToken_doesNotRetry() throws Exception {
        refresher.signedInAs("old-access");
        refresher.refreshResult = com.itismob.s01.group01.tripfit.auth.AuthResult.success(
                FakeTokenRefresher.validSession("old-access"));
        server.enqueue(new MockResponse().setResponseCode(401));

        try (Response r = get(authenticatorOnly(refresher), "/rest/v1/cities", "old-access")) {
            assertEquals(401, r.code());
        }

        assertEquals(1, server.getRequestCount());
    }

    @Test
    public void refreshInvalidGrant_firesSessionInvalidatedAndReturnsNull() throws Exception {
        refresher.signedInAs("old-access").refreshFailsWith(AuthError.SESSION_INVALID);
        server.enqueue(new MockResponse().setResponseCode(401));

        try (Response r = get(authenticatorOnly(refresher), "/rest/v1/cities", "old-access")) {
            assertEquals(401, r.code());
        }

        assertEquals(1, invalidated.get());
        assertEquals(1, server.getRequestCount());
    }

    @Test
    public void refreshInvalid_whenAnotherUserSignedInMeanwhile_doesNotNotify() throws Exception {
        FakeTokenRefresher switching = new FakeTokenRefresher() {
            @Override
            public AuthResult<Session> refreshBlocking(String stale) {
                super.refreshBlocking(stale);
                session = otherUser("b-access"); // A's refresh was in flight while B signed in
                return AuthResult.failure(AuthError.SESSION_INVALID);
            }
        };
        switching.signedInAs("old-access");
        server.enqueue(new MockResponse().setResponseCode(401));

        try (Response r = get(authenticatorOnly(switching), "/rest/v1/cities", "old-access")) {
            assertEquals(401, r.code());
        }

        assertEquals("B must not be told to sign in again", 0, invalidated.get());
    }

    @Test
    public void refreshInvalid_whenStoreWasClearedByTheRepository_stillNotifies() throws Exception {
        FakeTokenRefresher clearing = new FakeTokenRefresher() {
            @Override
            public AuthResult<Session> refreshBlocking(String stale) {
                super.refreshBlocking(stale);
                session = null;
                return AuthResult.failure(AuthError.SESSION_INVALID);
            }
        };
        clearing.signedInAs("old-access");
        server.enqueue(new MockResponse().setResponseCode(401));

        try (Response r = get(authenticatorOnly(clearing), "/rest/v1/cities", "old-access")) {
            assertEquals(401, r.code());
        }

        assertEquals(1, invalidated.get());
    }

    private static Session otherUser(String access) {
        return new Session(access, access + "-refresh", FakeTokenRefresher.NOW_SEC + 3600, "user-2",
                "other@example.test");
    }

    private Response getScoped(OkHttpClient client, String bearer, String scopedUserId) throws IOException {
        return client.newCall(new Request.Builder().url(base.resolve("/rest/v1/places"))
                .header("Authorization", "Bearer " + bearer)
                .tag(UserScope.class, new UserScope(scopedUserId)).build()).execute();
    }

    @Test
    public void scoped_refreshedSessionOfSameUser_retries() throws Exception {
        refresher.signedInAs("old-access").refreshSucceedsWith("new-access");
        server.enqueue(new MockResponse().setResponseCode(401));
        server.enqueue(new MockResponse().setResponseCode(200).setBody("[]"));

        try (Response r = getScoped(authenticatorOnly(refresher), "old-access", "user-1")) {
            assertEquals(200, r.code());
        }

        assertEquals("Bearer new-access", drain(2).get(1).getHeader("Authorization"));
    }

    @Test
    public void scoped_refreshedSessionBelongsToAnotherUser_doesNotRetry() throws Exception {
        FakeTokenRefresher switching = new FakeTokenRefresher() {
            @Override
            public AuthResult<Session> refreshBlocking(String stale) {
                super.refreshBlocking(stale);
                session = otherUser("b-access");
                return AuthResult.success(session);
            }
        };
        switching.signedInAs("old-access");
        server.enqueue(new MockResponse().setResponseCode(401));

        try (Response r = getScoped(authenticatorOnly(switching), "old-access", "user-1")) {
            assertEquals(401, r.code());
        }

        assertEquals("the request must not be replayed with B's token", 1, server.getRequestCount());
        assertEquals(0, invalidated.get());
    }

    @Test
    public void scoped_currentSessionIsAnotherUser_doesNotEvenRefresh() throws Exception {
        refresher.session = otherUser("b-access");
        refresher.refreshSucceedsWith("whatever");
        server.enqueue(new MockResponse().setResponseCode(401));

        try (Response r = getScoped(authenticatorOnly(refresher), "old-access", "user-1")) {
            assertEquals(401, r.code());
        }

        assertEquals("B's refresh token must not be spent for A's request", 0, refresher.refreshCalls.get());
    }

    @Test
    public void refreshNetworkError_keepsSession_andReturnsNull() throws Exception {
        InMemorySessionStore store = new InMemorySessionStore();
        Session original = new Session("old-access", "old-refresh", FakeTokenRefresher.NOW_SEC + 3600,
                "user-1", "traveler@example.test");
        store.save(original);
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                return request.getPath().startsWith("/auth/v1/token")
                        ? new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)
                        : new MockResponse().setResponseCode(401);
            }
        });
        AuthRepository repo = AuthRepositoryTestFactory.forServer(base.toString(), KEY, store, () -> NOW_MS);

        try (Response r = get(authenticatorOnly(repo), "/rest/v1/cities", "old-access")) {
            assertEquals(401, r.code());
        }

        assertSame(original, store.get());
        assertEquals(0, invalidated.get());
    }

    @Test
    public void refreshConflict409_keepsSession() throws Exception {
        InMemorySessionStore store = new InMemorySessionStore();
        Session original = new Session("old-access", "old-refresh", FakeTokenRefresher.NOW_SEC + 3600,
                "user-1", "traveler@example.test");
        store.save(original);
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                return request.getPath().startsWith("/auth/v1/token")
                        ? new MockResponse().setResponseCode(409).setBody(
                                "{\"code\":409,\"error_code\":\"conflict\",\"msg\":\"could not serialize access\"}")
                        : new MockResponse().setResponseCode(401);
            }
        });
        AuthRepository repo = AuthRepositoryTestFactory.forServer(base.toString(), KEY, store, () -> NOW_MS);

        try (Response r = get(authenticatorOnly(repo), "/rest/v1/cities", "old-access")) {
            assertEquals(401, r.code());
        }

        assertSame(original, store.get());
        assertEquals(0, invalidated.get());
    }

    @Test
    public void refreshRetryableAndUnknown_returnNullWithoutSignOut() throws Exception {
        for (AuthError error : new AuthError[]{AuthError.OFFLINE, AuthError.RETRYABLE, AuthError.UNKNOWN}) {
            refresher.signedInAs("old-access").refreshFailsWith(error);
            server.enqueue(new MockResponse().setResponseCode(401));

            try (Response r = get(authenticatorOnly(refresher), "/rest/v1/cities", "old-access")) {
                assertEquals(error.name(), 401, r.code());
            }
        }
        assertEquals(0, invalidated.get());
        assertEquals("old-access", refresher.session.accessToken);
    }

    @Test
    public void refresherThrows_returnsNull() throws Exception {
        refresher.signedInAs("old-access");
        refresher.throwOnRefresh = new IllegalStateException("boom");
        server.enqueue(new MockResponse().setResponseCode(401));

        try (Response r = get(authenticatorOnly(refresher), "/rest/v1/cities", "old-access")) {
            assertEquals(401, r.code());
        }
        assertEquals(0, invalidated.get());
    }

    @Test
    public void noSession_returnsNull() throws Exception {
        refresher.session = null;
        server.enqueue(new MockResponse().setResponseCode(401));

        try (Response r = get(authenticatorOnly(refresher), "/rest/v1/cities", "old-access")) {
            assertEquals(401, r.code());
        }

        assertEquals(0, refresher.refreshCalls.get());
        assertEquals(0, invalidated.get());
        assertEquals(1, server.getRequestCount());
    }

    @Test
    public void skipsAuthEndpoints() throws Exception {
        refresher.signedInAs("old-access").refreshSucceedsWith("new-access");
        server.enqueue(new MockResponse().setResponseCode(401));

        try (Response r = get(authenticatorOnly(refresher), "/auth/v1/user", "old-access")) {
            assertEquals(401, r.code());
        }

        assertEquals(0, refresher.refreshCalls.get());
        assertEquals(1, server.getRequestCount());
    }

    @Test
    public void anonRequest401_returnsNull() throws Exception {
        refresher.signedInAs("old-access").refreshSucceedsWith("new-access");
        server.enqueue(new MockResponse().setResponseCode(401));

        try (Response r = get(authenticatorOnly(refresher), "/rest/v1/cities", KEY)) {
            assertEquals(401, r.code());
        }
        server.enqueue(new MockResponse().setResponseCode(401));
        try (Response r = get(authenticatorOnly(refresher), "/rest/v1/cities", null)) {
            assertEquals(401, r.code());
        }

        assertEquals(0, refresher.refreshCalls.get());
        assertEquals(2, server.getRequestCount());
    }

    @Test
    public void nonAuthFailureCodes_areIgnored() throws Exception {
        refresher.signedInAs("old-access").refreshSucceedsWith("new-access");
        server.enqueue(new MockResponse().setResponseCode(403));

        try (Response r = get(authenticatorOnly(refresher), "/rest/v1/cities", "old-access")) {
            assertEquals(403, r.code());
        }
        assertEquals(0, refresher.refreshCalls.get());
    }

    @Test
    public void otherHost401_returnsNull() throws Exception {
        refresher.signedInAs("old-access").refreshSucceedsWith("new-access");
        try (MockWebServer other = new MockWebServer()) {
            other.start();
            other.enqueue(new MockResponse().setResponseCode(401));

            try (Response r = authenticatorOnly(refresher).newCall(new Request.Builder()
                    .url(other.url("/rest/v1/cities")).header("Authorization", "Bearer old-access")
                    .build()).execute()) {
                assertEquals(401, r.code());
            }
            assertEquals(1, other.getRequestCount());
        }
        assertEquals(0, refresher.refreshCalls.get());
    }
}
