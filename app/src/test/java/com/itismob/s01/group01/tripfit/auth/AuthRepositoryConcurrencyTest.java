package com.itismob.s01.group01.tripfit.auth;

import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.EMAIL;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.PUBLISHABLE_KEY;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.assertFailure;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.capture;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.fixture;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.repoFor;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.seededSession;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.signIn;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Deterministic interleavings of session mutations. A {@link GatedDispatcher} parks the refresh
 * request on the server until the test releases it, so "refresh is in flight" is a fact, not a race.
 */
public class AuthRepositoryConcurrencyTest {

    private static final long JOIN_MS = 10_000L;
    private static final String USER_B_SESSION = "{\"access_token\":\"b-access\",\"token_type\":\"bearer\","
            + "\"expires_in\":3600,\"refresh_token\":\"b-refresh\","
            + "\"user\":{\"id\":\"user-b\",\"email\":\"b@example.test\"}}";

    private MockWebServer server;
    private HookedSessionStore store;
    private GatedDispatcher dispatcher;

    /** Parks refresh requests until released; answers password grants with user B and logout with 204. */
    private static final class GatedDispatcher extends Dispatcher {
        final CountDownLatch refreshArrived = new CountDownLatch(1);
        final CountDownLatch releaseRefresh = new CountDownLatch(1);
        final AtomicInteger refreshRequests = new AtomicInteger();
        volatile MockResponse refreshResponse;

        @Override
        public MockResponse dispatch(RecordedRequest request) throws InterruptedException {
            String path = request.getPath();
            if (path.contains("grant_type=refresh_token")) {
                refreshRequests.incrementAndGet();
                refreshArrived.countDown();
                releaseRefresh.await(JOIN_MS, TimeUnit.MILLISECONDS);
                return refreshResponse;
            }
            if (path.contains("grant_type=password")) {
                return new MockResponse().setResponseCode(200).setBody(USER_B_SESSION);
            }
            if (path.startsWith("/auth/v1/logout")) {
                return new MockResponse().setResponseCode(204);
            }
            return new MockResponse().setResponseCode(404);
        }
    }

    private static final class Background {
        final AtomicReference<AuthResult<Session>> result = new AtomicReference<>();
        final AtomicReference<Throwable> error = new AtomicReference<>();
        final Thread thread;

        Background(Supplier<AuthResult<Session>> work) {
            thread = new Thread(() -> {
                try {
                    result.set(work.get());
                } catch (Throwable t) {
                    error.set(t);
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        AuthResult<Session> join() throws InterruptedException {
            thread.join(JOIN_MS);
            assertTrue("background call did not finish", !thread.isAlive());
            assertNull("background call threw", error.get());
            return result.get();
        }
    }

    @Before
    public void setUp() throws IOException {
        server = new MockWebServer();
        dispatcher = new GatedDispatcher();
        dispatcher.refreshResponse = new MockResponse().setResponseCode(200).setBody(fixture("token_success.json"));
        server.setDispatcher(dispatcher);
        server.start();
        store = HookedSessionStore.plain();
        store.seed(seededSession());
    }

    @After
    public void tearDown() throws IOException {
        dispatcher.releaseRefresh.countDown();
        server.shutdown();
    }

    private AuthRepository repo() {
        return repoFor(server.url("/").toString(), PUBLISHABLE_KEY, store);
    }

    private void awaitRefreshInFlight() throws InterruptedException {
        assertTrue("refresh request never reached the server", dispatcher.refreshArrived.await(5, TimeUnit.SECONDS));
    }

    private static void awaitParkedOnLock(Thread thread) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (thread.getState() != Thread.State.BLOCKED && thread.getState() != Thread.State.WAITING) {
            if (System.nanoTime() > deadline) {
                fail("second caller never queued behind the first refresh (state " + thread.getState() + ")");
            }
            Thread.sleep(5);
        }
    }

    @Test(timeout = 60_000)
    public void signOutDuringInFlightRefresh_isNotResurrectedByTheRefreshResult() throws Exception {
        AuthRepository repo = repo();
        Background refresh = new Background(repo::refreshBlocking);
        awaitRefreshInFlight();

        AuthResult<Void> signOut = capture(cb -> repo.signOut(cb));
        assertTrue(signOut.isSuccess());
        assertNull(store.get());

        dispatcher.releaseRefresh.countDown();
        AuthResult<Session> refreshed = refresh.join();

        assertNull("a late refresh result must not bring the session back", store.get());
        assertFailure(AuthError.SESSION_INVALID, refreshed);
    }

    @Test(timeout = 60_000)
    public void signInOfUserBDuringInFlightRefreshForA_isNotOverwrittenByTheRefreshResult() throws Exception {
        AuthRepository repo = repo();
        Background refresh = new Background(repo::refreshBlocking);
        awaitRefreshInFlight();

        AuthResult<Session> signedIn = signIn(repo);
        assertTrue(signedIn.isSuccess());
        assertEquals("user-b", store.get().userId);

        dispatcher.releaseRefresh.countDown();
        AuthResult<Session> refreshed = refresh.join();

        Session stored = store.get();
        assertNotNull(stored);
        assertEquals("user-b", stored.userId);
        assertEquals("b-refresh", stored.refreshToken);
        assertFailure(AuthError.SESSION_INVALID, refreshed);
    }

    @Test(timeout = 60_000)
    public void staleSessionInvalidForA_doesNotClearUserBsSession() throws Exception {
        dispatcher.refreshResponse = new MockResponse().setResponseCode(400)
                .setBody(fixture("err_refresh_token_not_found.json"));
        AuthRepository repo = repo();
        Background refresh = new Background(repo::refreshBlocking);
        awaitRefreshInFlight();

        signIn(repo);
        dispatcher.releaseRefresh.countDown();
        AuthResult<Session> refreshed = refresh.join();

        assertFailure(AuthError.SESSION_INVALID, refreshed);
        Session stored = store.get();
        assertNotNull("a stale SESSION_INVALID must not sign user B out", stored);
        assertEquals("b-refresh", stored.refreshToken);
    }

    @Test(timeout = 60_000)
    public void twoRepositoriesSharingOneStore_refreshConcurrently_makeASingleTokenRequest() throws Exception {
        AuthRepository first = repo();
        AuthRepository second = repo();
        Background one = new Background(first::refreshBlocking);
        awaitRefreshInFlight();
        Background two = new Background(second::refreshBlocking);
        awaitParkedOnLock(two.thread);

        dispatcher.releaseRefresh.countDown();
        AuthResult<Session> r1 = one.join();
        AuthResult<Session> r2 = two.join();

        assertEquals("the second instance must adopt, not spend the rotated token again",
                1, dispatcher.refreshRequests.get());
        assertTrue(r1.isSuccess());
        assertTrue(r2.isSuccess());
        assertEquals("fake-refresh-token", r2.getData().refreshToken);
        assertEquals("fake-refresh-token", store.get().refreshToken);
    }

    @Test(timeout = 60_000)
    public void concurrentRefreshesWithTheSameStaleAccessToken_areSingleFlight() throws Exception {
        AuthRepository first = repo();
        AuthRepository second = repo();
        Background one = new Background(() -> first.refreshBlocking("old-access"));
        awaitRefreshInFlight();
        Background two = new Background(() -> second.refreshBlocking("old-access"));
        awaitParkedOnLock(two.thread);

        dispatcher.releaseRefresh.countDown();
        one.join();
        AuthResult<Session> r2 = two.join();

        assertEquals(1, dispatcher.refreshRequests.get());
        assertTrue(r2.isSuccess());
        assertEquals("fake-access-token", r2.getData().accessToken);
    }

    @Test(timeout = 60_000)
    public void refreshBlockingWithAStaleToken_returnsTheStoredSessionWithoutANetworkCall() {
        Session stored = store.get();

        AuthResult<Session> result = repo().refreshBlocking("an-older-access-token");

        assertTrue(result.isSuccess());
        assertSame(stored, result.getData());
        assertEquals(0, server.getRequestCount());
    }

    @Test(timeout = 60_000)
    public void refreshBlockingWithTheCurrentToken_refreshesOverTheNetwork() throws Exception {
        dispatcher.releaseRefresh.countDown();

        AuthResult<Session> result = repo().refreshBlocking("old-access");

        assertTrue(result.isSuccess());
        assertEquals(1, dispatcher.refreshRequests.get());
        assertEquals("fake-access-token", store.get().accessToken);
        assertEquals(EMAIL, result.getData().email);
    }

    @Test(timeout = 60_000)
    public void refreshBlockingStaleOld_whenStoreHoldsNewerToken_makesNoNetworkCallAndKeepsRefreshToken() {
        Session newer = new Session("newer-access", "newer-refresh", AuthTestSupport.NOW_SEC + 3600,
                "user-1", EMAIL);
        store.save(newer);

        AuthResult<Session> result = repo().refreshBlocking("old-access");

        assertTrue(result.isSuccess());
        assertSame(newer, result.getData());
        assertEquals("the stored refresh token must not be spent", "newer-refresh", store.get().refreshToken);
        assertEquals(0, server.getRequestCount());
        assertEquals(0, dispatcher.refreshRequests.get());
    }
}
