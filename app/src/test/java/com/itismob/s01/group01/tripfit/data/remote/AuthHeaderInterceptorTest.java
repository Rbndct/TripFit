package com.itismob.s01.group01.tripfit.data.remote;

import static com.itismob.s01.group01.tripfit.data.remote.FakeTokenRefresher.NOW_MS;
import static com.itismob.s01.group01.tripfit.data.remote.FakeTokenRefresher.NOW_SEC;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.itismob.s01.group01.tripfit.auth.AuthError;
import com.itismob.s01.group01.tripfit.auth.AuthResult;
import com.itismob.s01.group01.tripfit.auth.Session;
import com.itismob.s01.group01.tripfit.auth.SessionEvents;

import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public class AuthHeaderInterceptorTest {

    private static final HttpUrl BASE = HttpUrl.get("https://proj.supabase.co/");
    private static final String CATALOG = "https://proj.supabase.co/rest/v1/cities";
    private static final String LEGACY_KEY = "legacy.fake.anon-key";
    private static final String PUBLISHABLE_KEY = "sb_publishable_fake_key";

    private final FakeTokenRefresher refresher = new FakeTokenRefresher();
    private final SessionEvents events = new SessionEvents();
    private final AtomicInteger invalidated = new AtomicInteger();
    private final AtomicLong clockMs = new AtomicLong(NOW_MS);

    @Before
    public void listen() {
        events.register(invalidated::incrementAndGet);
    }

    private Request send(String key, String url) throws IOException {
        return sendWith(new AuthHeaderInterceptor(BASE, key, refresher, events, clockMs::get),
                new Request.Builder().url(url).build());
    }

    /** Runs one request through the given interceptor; returns what reached the wire, or null if it never did. */
    private static Request sendWith(AuthHeaderInterceptor interceptor, Request request) throws IOException {
        AtomicReference<Request> sent = new AtomicReference<>();
        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(interceptor)
                .addInterceptor(chain -> {
                    sent.set(chain.request());
                    return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body(ResponseBody.create("[]", MediaType.parse("application/json"))).build();
                })
                .build();
        client.newCall(request).execute().close();
        return sent.get();
    }

    private AuthHeaderInterceptor interceptor() {
        return new AuthHeaderInterceptor(BASE, LEGACY_KEY, refresher, events, clockMs::get);
    }

    private static Request scoped(String userId) {
        return new Request.Builder().url(CATALOG).tag(UserScope.class, new UserScope(userId)).build();
    }

    private static Session otherUser(String access) {
        return new Session(access, access + "-refresh", NOW_SEC + 3600, "user-2", "other@example.test");
    }

    @Test
    public void signedIn_sendsApikeyAndUserBearer() throws IOException {
        refresher.signedInAs("user-access");

        Request sent = send(LEGACY_KEY, CATALOG);

        assertEquals(LEGACY_KEY, sent.header("apikey"));
        assertEquals("Bearer user-access", sent.header("Authorization"));
        assertEquals(0, refresher.refreshCalls.get());
    }

    @Test
    public void signedOut_legacyAnon_sendsAnonBearer() throws IOException {
        Request sent = send(LEGACY_KEY, CATALOG);

        assertEquals(LEGACY_KEY, sent.header("apikey"));
        assertEquals("Bearer " + LEGACY_KEY, sent.header("Authorization"));
    }

    @Test
    public void signedOut_publishableKey_omitsBearer() throws IOException {
        Request sent = send(PUBLISHABLE_KEY, CATALOG);

        assertEquals(PUBLISHABLE_KEY, sent.header("apikey"));
        assertNull(sent.header("Authorization"));
    }

    @Test
    public void signedIn_publishableKey_sendsUserBearer() throws IOException {
        refresher.signedInAs("user-access");

        Request sent = send(PUBLISHABLE_KEY, CATALOG);

        assertEquals(PUBLISHABLE_KEY, sent.header("apikey"));
        assertEquals("Bearer user-access", sent.header("Authorization"));
    }

    @Test
    public void authEndpoints_neverSendUserBearer() throws IOException {
        refresher.signedInAs("user-access");

        Request legacy = send(LEGACY_KEY, "https://proj.supabase.co/auth/v1/token?grant_type=refresh_token");
        Request publishable = send(PUBLISHABLE_KEY, "https://proj.supabase.co/auth/v1/user");

        assertEquals("Bearer " + LEGACY_KEY, legacy.header("Authorization"));
        assertNull(publishable.header("Authorization"));
        assertEquals(0, refresher.refreshCalls.get());
    }

    @Test
    public void authEndpoints_dotSegmentsCannotSmuggleAUserToken() throws IOException {
        refresher.signedInAs("user-access");

        Request sent = send(LEGACY_KEY, "https://proj.supabase.co/rest/v1/../../auth/v1/user");

        assertEquals("Bearer " + LEGACY_KEY, sent.header("Authorization"));
    }

    @Test
    public void otherHost_neverGetsToken() throws IOException {
        refresher.signedInAs("user-access");

        Request other = send(LEGACY_KEY, "https://evil.example.test/rest/v1/cities");
        Request sameHostWrongScheme = send(LEGACY_KEY, "http://proj.supabase.co/rest/v1/cities");
        Request lookalike = send(LEGACY_KEY, "https://proj.supabase.co.evil.test/rest/v1/cities");

        for (Request r : new Request[]{other, sameHostWrongScheme, lookalike}) {
            assertNull(r.header("Authorization"));
            assertNull(r.header("apikey"));
        }
        assertEquals(0, refresher.refreshCalls.get());
    }

    @Test
    public void tokenWithin60s_refreshesBeforeSending() throws IOException {
        refresher.session = FakeTokenRefresher.session("old-access", NOW_SEC + 30);
        refresher.refreshSucceedsWith("fresh-access");

        Request sent = send(LEGACY_KEY, CATALOG);

        assertEquals("Bearer fresh-access", sent.header("Authorization"));
        assertEquals(1, refresher.refreshCalls.get());
        assertEquals("old-access", refresher.staleTokens.get(0));
    }

    @Test
    public void tokenOutsideWindow_doesNotRefresh() throws IOException {
        refresher.session = FakeTokenRefresher.session("old-access", NOW_SEC + 61);

        Request sent = send(LEGACY_KEY, CATALOG);

        assertEquals("Bearer old-access", sent.header("Authorization"));
        assertEquals(0, refresher.refreshCalls.get());
    }

    @Test
    public void proactiveRefreshFailure_stillSendsExistingToken_andDoesNotThrow() throws IOException {
        AuthError[] failures = {AuthError.OFFLINE, AuthError.RETRYABLE, AuthError.UNKNOWN};
        for (AuthError failure : failures) {
            refresher.session = FakeTokenRefresher.session("old-access", NOW_SEC + 30);
            refresher.refreshFailsWith(failure);

            Request sent = send(LEGACY_KEY, CATALOG);

            assertEquals(failure.name(), "Bearer old-access", sent.header("Authorization"));
        }
        refresher.throwOnRefresh = new IllegalStateException("boom");
        Request thrown = send(LEGACY_KEY, CATALOG);
        assertEquals("Bearer old-access", thrown.header("Authorization"));
    }

    @Test
    public void proactiveRefreshSessionInvalid_notifiesListener_andFallsBackToAnon() throws IOException {
        // The real repository clears the store itself on a dead refresh token; emulate that.
        FakeTokenRefresher clearing = new FakeTokenRefresher() {
            @Override
            public AuthResult<Session> refreshBlocking(String stale) {
                session = null;
                return super.refreshBlocking(stale);
            }
        };
        clearing.session = FakeTokenRefresher.session("old-access", NOW_SEC + 30);
        clearing.refreshFailsWith(AuthError.SESSION_INVALID);
        AtomicReference<Request> sent = new AtomicReference<>();
        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(new AuthHeaderInterceptor(BASE, LEGACY_KEY, clearing, events, () -> NOW_MS))
                .addInterceptor(chain -> {
                    sent.set(chain.request());
                    return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK").body(ResponseBody.create("", null)).build();
                })
                .build();

        client.newCall(new Request.Builder().url(CATALOG).build()).execute().close();

        assertEquals("Bearer " + LEGACY_KEY, sent.get().header("Authorization"));
        assertEquals("a dead session found by the proactive refresh must be reported", 1, invalidated.get());
    }

    @Test
    public void unreadableSession_neverThrows_sendsAnon() throws IOException {
        FakeTokenRefresher broken = new FakeTokenRefresher() {
            @Override
            public Session currentSession() {
                throw new IllegalStateException("store exploded");
            }
        };
        AtomicReference<Request> sent = new AtomicReference<>();
        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(new AuthHeaderInterceptor(BASE, LEGACY_KEY, broken, events, () -> NOW_MS))
                .addInterceptor(chain -> {
                    sent.set(chain.request());
                    return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK").body(ResponseBody.create("", null)).build();
                })
                .build();

        client.newCall(new Request.Builder().url(CATALOG).build()).execute().close();

        assertEquals("Bearer " + LEGACY_KEY, sent.get().header("Authorization"));
    }

    @Test
    public void secretKey_isNeverSent() throws IOException {
        Request sent = send("sb_secret_do_not_ship", CATALOG);

        assertNull(sent.header("apikey"));
        assertNull(sent.header("Authorization"));
    }

    @Test
    public void callerSuppliedAuthorization_isReplacedNotAppended() throws IOException {
        refresher.signedInAs("user-access");
        AtomicReference<Request> sent = new AtomicReference<>();
        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(new AuthHeaderInterceptor(BASE, LEGACY_KEY, refresher, events, () -> NOW_MS))
                .addInterceptor(chain -> {
                    sent.set(chain.request());
                    return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK").body(ResponseBody.create("", null)).build();
                })
                .build();

        client.newCall(new Request.Builder().url(CATALOG).header("Authorization", "Bearer caller").build())
                .execute().close();

        assertEquals(1, sent.get().headers("Authorization").size());
        assertEquals("Bearer user-access", sent.get().header("Authorization"));
    }

    // ---- dead-session reporting (decision shared with the authenticator) ----

    @Test
    public void proactiveRefreshDead_whenAnotherUserSignedInMeanwhile_doesNotNotify() throws IOException {
        FakeTokenRefresher switching = new FakeTokenRefresher() {
            @Override
            public AuthResult<Session> refreshBlocking(String stale) {
                super.refreshBlocking(stale);
                session = otherUser("b-access"); // A signed out and B signed in during A's refresh
                return AuthResult.failure(AuthError.SESSION_INVALID);
            }
        };
        switching.session = FakeTokenRefresher.session("old-access", NOW_SEC + 30);
        switching.refreshFailsWith(AuthError.SESSION_INVALID);

        sendWith(new AuthHeaderInterceptor(BASE, LEGACY_KEY, switching, events, clockMs::get),
                new Request.Builder().url(CATALOG).build());

        assertEquals("B must not be told to sign in again", 0, invalidated.get());
    }

    @Test
    public void proactiveRefreshDead_whenSessionStillTheSameOne_notifies() throws IOException {
        refresher.session = FakeTokenRefresher.session("old-access", NOW_SEC + 30);
        refresher.refreshFailsWith(AuthError.SESSION_INVALID); // store not cleared: same tokens remain

        send(LEGACY_KEY, CATALOG);

        assertEquals(1, invalidated.get());
    }

    // ---- per-request user scope ----

    @Test
    public void scoped_matchingUser_getsThatUsersToken() throws IOException {
        refresher.signedInAs("user-access");

        Request sent = sendWith(interceptor(), scoped("user-1"));

        assertEquals("Bearer user-access", sent.header("Authorization"));
        assertEquals(LEGACY_KEY, sent.header("apikey"));
    }

    @Test
    public void scoped_differentUser_failsTheCallAndSendsNothing() throws IOException {
        refresher.session = otherUser("b-access");

        try {
            sendWith(interceptor(), scoped("user-1"));
            fail("expected SessionChangedException");
        } catch (SessionChangedException expected) {
            assertTrue(expected instanceof IOException);
        }
        assertEquals(0, refresher.refreshCalls.get());
    }

    @Test
    public void scoped_signedOut_failsInsteadOfFallingBackToAnon() throws IOException {
        refresher.session = null;

        try {
            sendWith(interceptor(), scoped("user-1"));
            fail("expected SessionChangedException");
        } catch (SessionChangedException expected) {
            // an upload for user-1 must not go out as an anonymous call
        }
    }

    @Test
    public void scoped_userSwitchesDuringProactiveRefresh_failsTheCall() throws IOException {
        FakeTokenRefresher switching = new FakeTokenRefresher() {
            @Override
            public AuthResult<Session> refreshBlocking(String stale) {
                super.refreshBlocking(stale);
                session = otherUser("b-access");
                return AuthResult.success(session);
            }
        };
        switching.session = FakeTokenRefresher.session("old-access", NOW_SEC + 30);

        try {
            sendWith(new AuthHeaderInterceptor(BASE, LEGACY_KEY, switching, events, clockMs::get), scoped("user-1"));
            fail("expected SessionChangedException");
        } catch (SessionChangedException expected) {
            // B's freshly refreshed token must never carry A's request
        }
    }

    @Test
    public void scoped_matchingUser_refreshesProactivelyAndUsesFreshToken() throws IOException {
        refresher.session = FakeTokenRefresher.session("old-access", NOW_SEC + 30);
        refresher.refreshSucceedsWith("fresh-access");

        Request sent = sendWith(interceptor(), scoped("user-1"));

        assertEquals("Bearer fresh-access", sent.header("Authorization"));
    }

    @Test
    public void unscoped_requestsKeepTodaysBehavior_evenAfterAUserSwitch() throws IOException {
        refresher.session = otherUser("b-access");

        Request sent = send(LEGACY_KEY, CATALOG);

        assertEquals("Bearer b-access", sent.header("Authorization"));
    }

    // ---- negative cache for proactive refresh ----

    @Test
    public void proactiveRefreshFailure_isNotRetriedFor20Seconds() throws IOException {
        for (AuthError failure : new AuthError[]{AuthError.OFFLINE, AuthError.UNKNOWN, AuthError.RETRYABLE}) {
            FakeTokenRefresher flaky = new FakeTokenRefresher();
            flaky.session = FakeTokenRefresher.session("old-access", NOW_SEC + 30);
            flaky.refreshFailsWith(failure);
            AtomicLong clock = new AtomicLong(NOW_MS);
            AuthHeaderInterceptor interceptor = new AuthHeaderInterceptor(BASE, LEGACY_KEY, flaky, events, clock::get);
            Request request = new Request.Builder().url(CATALOG).build();

            sendWith(interceptor, request);
            clock.addAndGet(19_999L);
            Request second = sendWith(interceptor, request);

            assertEquals(failure.name(), 1, flaky.refreshCalls.get());
            assertEquals(failure.name(), "Bearer old-access", second.header("Authorization"));

            clock.addAndGet(2L); // 20 001 ms after the failure
            sendWith(interceptor, request);
            assertEquals(failure.name(), 2, flaky.refreshCalls.get());
        }
    }

    @Test
    public void proactiveRefreshThrowing_isAlsoBackedOff() throws IOException {
        refresher.session = FakeTokenRefresher.session("old-access", NOW_SEC + 30);
        refresher.throwOnRefresh = new IllegalStateException("boom");
        AuthHeaderInterceptor interceptor = interceptor();
        Request request = new Request.Builder().url(CATALOG).build();

        sendWith(interceptor, request);
        sendWith(interceptor, request);

        assertEquals(1, refresher.refreshCalls.get());
    }

    @Test
    public void proactiveRefreshSuccess_doesNotStartABackoff() throws IOException {
        refresher.session = FakeTokenRefresher.session("old-access", NOW_SEC + 30);
        refresher.refreshSucceedsWith("fresh-access");
        AuthHeaderInterceptor interceptor = interceptor();
        Request request = new Request.Builder().url(CATALOG).build();

        sendWith(interceptor, request);
        refresher.session = FakeTokenRefresher.session("old-access-2", NOW_SEC + 30); // near expiry again
        sendWith(interceptor, request);

        assertEquals(2, refresher.refreshCalls.get());
    }
}
