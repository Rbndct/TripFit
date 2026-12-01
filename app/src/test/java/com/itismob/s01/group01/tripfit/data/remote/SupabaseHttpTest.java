package com.itismob.s01.group01.tripfit.data.remote;

import static com.itismob.s01.group01.tripfit.data.remote.FakeTokenRefresher.NOW_MS;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.auth.AuthError;
import com.itismob.s01.group01.tripfit.auth.SessionEvents;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.logging.HttpLoggingInterceptor;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

public class SupabaseHttpTest {

    private static final String KEY = "legacy.fake.anon-key";
    private static final String TOKEN = "user-access-token-SECRET";
    private static final String REDACTED = "██";

    private MockWebServer server;
    private final FakeTokenRefresher refresher = new FakeTokenRefresher();
    private final List<String> logs = Collections.synchronizedList(new ArrayList<>());

    @Before
    public void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        events.register(invalidated::incrementAndGet);
    }

    @After
    public void tearDown() throws IOException {
        server.shutdown();
    }

    private final SessionEvents events = new SessionEvents();
    private final AtomicInteger invalidated = new AtomicInteger();

    /**
     * The production client against the plain-http MockWebServer. The https-only rule lives in
     * {@code SupabaseHttp.resolveBase} and is tested separately through the String overload.
     */
    private OkHttpClient userOrAnon(boolean debug) {
        return SupabaseHttp.userOrAnonFor(server.url("/"), KEY, refresher, events, debug, logs::add, () -> NOW_MS);
    }

    private RecordedRequest call(OkHttpClient client, String path) throws Exception {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("[]"));
        client.newCall(new Request.Builder().url(server.url(path)).build()).execute().close();
        return server.takeRequest();
    }

    private static HttpLoggingInterceptor loggingOf(OkHttpClient client) {
        for (Interceptor i : client.interceptors()) {
            if (i instanceof HttpLoggingInterceptor) {
                return (HttpLoggingInterceptor) i;
            }
        }
        return null;
    }

    private static String allLogs(List<String> logs) {
        synchronized (logs) {
            return String.join("\n", logs);
        }
    }

    @Test
    public void releaseLoggingIsNone() throws Exception {
        refresher.signedInAs(TOKEN);
        OkHttpClient client = userOrAnon(false);

        call(client, "/rest/v1/cities");

        assertNotNull(loggingOf(client));
        assertEquals(HttpLoggingInterceptor.Level.NONE, loggingOf(client).getLevel());
        assertTrue("release logs nothing: " + logs, logs.isEmpty());
    }

    @Test
    public void debugLoggingRedactsAuthorizationAndApikey() throws Exception {
        refresher.signedInAs(TOKEN);
        OkHttpClient client = userOrAnon(true);

        call(client, "/rest/v1/cities");
        String basic = allLogs(logs);
        assertTrue("BASIC logs the request line", basic.contains("/rest/v1/cities"));
        assertFalse(basic.contains(TOKEN));
        assertFalse(basic.contains(KEY));

        // Prove the redaction is configured, not merely unneeded at BASIC: raise this instance to HEADERS.
        logs.clear();
        loggingOf(client).setLevel(HttpLoggingInterceptor.Level.HEADERS);
        call(client, "/rest/v1/cities");
        String headers = allLogs(logs);
        assertTrue(headers, headers.contains("Authorization: " + REDACTED));
        assertTrue(headers, headers.contains("apikey: " + REDACTED));
        assertFalse(headers.contains(TOKEN));
        assertFalse(headers.contains(KEY));
    }

    @Test
    public void orsClient_stillSendsAnonKey() throws Exception {
        refresher.signedInAs(TOKEN); // a signed-in user must not change ORS behavior

        RecordedRequest request = call(SupabaseHttp.anonOnly(KEY), "/functions/v1/ors-proxy");

        assertEquals(KEY, request.getHeader("apikey"));
        assertEquals("Bearer " + KEY, request.getHeader("Authorization"));
    }

    @Test
    public void catalogRequests_stillCarryApikey() throws Exception {
        RecordedRequest signedOut = call(userOrAnon(false), "/rest/v1/cities");
        assertEquals(KEY, signedOut.getHeader("apikey"));
        assertEquals("Bearer " + KEY, signedOut.getHeader("Authorization"));

        refresher.signedInAs(TOKEN);
        RecordedRequest signedIn = call(userOrAnon(false), "/rest/v1/places");
        assertEquals(KEY, signedIn.getHeader("apikey"));
        assertEquals("Bearer " + TOKEN, signedIn.getHeader("Authorization"));
    }

    @Test
    public void userOrAnon_doesNotFollowRedirects() throws Exception {
        assertFalse(userOrAnon(false).followRedirects());
        assertFalse(userOrAnon(false).followSslRedirects());
    }

    @Test
    public void noBodyOrHeadersLevelEver() {
        for (boolean debug : new boolean[]{true, false}) {
            HttpLoggingInterceptor logging = loggingOf(userOrAnon(debug));
            assertNotNull(logging);
            HttpLoggingInterceptor.Level level = logging.getLevel();
            assertTrue(level.name(), level == HttpLoggingInterceptor.Level.NONE
                    || level == HttpLoggingInterceptor.Level.BASIC);
        }
        assertNull("anon-only client has no logger", loggingOf(SupabaseHttp.anonOnly(KEY)));
    }

    // ---- userOrAnon: transport rules ----

    @Test
    public void userOrAnon_hasAWholeCallDeadlineOf30Seconds() {
        assertEquals(30_000, userOrAnon(false).callTimeoutMillis());
    }

    @Test
    public void userOrAnon_cleartextOrUnparseableBaseUrl_neverAttachesCredentials() throws Exception {
        refresher.signedInAs(TOKEN);
        String[] bad = {server.url("/").toString(), "not a url", "", null};
        for (String url : bad) {
            OkHttpClient client = SupabaseHttp.userOrAnon(url, KEY, refresher, events, false, logs::add, () -> NOW_MS);
            server.enqueue(new MockResponse().setResponseCode(200).setBody("[]"));

            client.newCall(new Request.Builder().url(server.url("/rest/v1/cities")).build()).execute().close();

            RecordedRequest request = server.takeRequest();
            assertNull(String.valueOf(url), request.getHeader("apikey"));
            assertNull(String.valueOf(url), request.getHeader("Authorization"));
        }
        assertEquals(0, refresher.refreshCalls.get());
    }

    @Test
    public void resolveBase_acceptsOnlyHttps() {
        assertEquals("proj.supabase.co", SupabaseHttp.resolveBase(" https://proj.supabase.co ").host());
        assertEquals("invalid.invalid", SupabaseHttp.resolveBase("http://proj.supabase.co").host());
        assertEquals("invalid.invalid", SupabaseHttp.resolveBase("ftp://proj.supabase.co").host());
        assertEquals("invalid.invalid", SupabaseHttp.resolveBase(null).host());
    }

    @Test
    public void userOrAnon_negativeCacheDoesNotBlockThe401Refresh() throws Exception {
        refresher.session = FakeTokenRefresher.session("old-access", FakeTokenRefresher.NOW_SEC + 30);
        refresher.refreshFailsWith(AuthError.OFFLINE);
        OkHttpClient client = userOrAnon(false);

        for (int i = 0; i < 2; i++) {
            server.enqueue(new MockResponse().setResponseCode(401));
            client.newCall(new Request.Builder().url(server.url("/rest/v1/cities")).build()).execute().close();
        }

        // request 1: proactive attempt + 401 refresh; request 2: proactive skipped (backoff) + 401 refresh
        assertEquals(3, refresher.refreshCalls.get());
        assertEquals(0, invalidated.get());
    }

    @Test
    public void userOrAnon_proactiveBackoffUsesTheInjectedClock() throws Exception {
        refresher.session = FakeTokenRefresher.session("old-access", FakeTokenRefresher.NOW_SEC + 30);
        refresher.refreshFailsWith(AuthError.OFFLINE);
        AtomicLong clock = new AtomicLong(NOW_MS);
        OkHttpClient client = SupabaseHttp.userOrAnonFor(server.url("/"), KEY, refresher,
                events, false, logs::add, clock::get);

        call(client, "/rest/v1/cities");
        call(client, "/rest/v1/cities");
        assertEquals("second call within 20 s skips the proactive refresh", 1, refresher.refreshCalls.get());

        clock.addAndGet(20_001L);
        call(client, "/rest/v1/cities");
        assertEquals(2, refresher.refreshCalls.get());
    }

    // ---- anonOnly (ORS) uses the same key rules ----

    private RecordedRequest plainCall(OkHttpClient client, Request.Builder request) throws Exception {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("[]"));
        client.newCall(request.url(server.url("/functions/v1/ors-proxy")).build()).execute().close();
        return server.takeRequest();
    }

    @Test
    public void anonOnly_publishableKey_sendsApikeyOnly() throws Exception {
        RecordedRequest request = plainCall(SupabaseHttp.anonOnly("sb_publishable_fake_key"), new Request.Builder());

        assertEquals("sb_publishable_fake_key", request.getHeader("apikey"));
        assertNull("a publishable key is not a JWT", request.getHeader("Authorization"));
    }

    @Test
    public void anonOnly_secretOrBlankKey_sendsNoCredentials() throws Exception {
        for (String key : new String[]{"sb_secret_do_not_ship", "  sb_secret_x ", "", "   ", null}) {
            RecordedRequest request = plainCall(SupabaseHttp.anonOnly(key), new Request.Builder());

            assertNull(String.valueOf(key), request.getHeader("apikey"));
            assertNull(String.valueOf(key), request.getHeader("Authorization"));
        }
    }

    @Test
    public void anonOnly_trimsTheKey() throws Exception {
        RecordedRequest request = plainCall(SupabaseHttp.anonOnly("  " + KEY + "\n"), new Request.Builder());

        assertEquals(KEY, request.getHeader("apikey"));
        assertEquals("Bearer " + KEY, request.getHeader("Authorization"));
    }

    @Test
    public void anonOnly_replacesCallerSuppliedCredentials() throws Exception {
        RecordedRequest request = plainCall(SupabaseHttp.anonOnly(KEY), new Request.Builder()
                .header("apikey", "caller-key").header("Authorization", "Bearer caller-token"));

        assertEquals(java.util.Collections.singletonList(KEY), request.getHeaders().values("apikey"));
        assertEquals(java.util.Collections.singletonList("Bearer " + KEY), request.getHeaders().values("Authorization"));
    }

    @Test
    public void anonOnly_doesNotFollowRedirects_andKeepsTheDeadline() throws Exception {
        OkHttpClient client = SupabaseHttp.anonOnly(KEY);
        assertFalse(client.followRedirects());
        assertFalse(client.followSslRedirects());
        assertEquals(20_000, client.callTimeoutMillis());

        server.enqueue(new MockResponse().setResponseCode(302).setHeader("Location", "http://127.0.0.1:1/steal"));
        try (okhttp3.Response response = client.newCall(new Request.Builder()
                .url(server.url("/functions/v1/ors-proxy")).build()).execute()) {
            assertEquals(302, response.code());
        }
        assertEquals(1, server.getRequestCount());
    }
}
