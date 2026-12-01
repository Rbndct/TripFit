package com.itismob.s01.group01.tripfit.auth;

import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.EMAIL;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.NOW_MS;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.NOW_SEC;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.PASSWORD;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.PUBLISHABLE_KEY;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.assertFailure;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.capture;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.fixture;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.repoFor;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.repoForRawUrl;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.repoWith;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.seededSession;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.signIn;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.signUp;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.itismob.s01.group01.tripfit.data.remote.dto.AuthCredentialsRequest;
import com.itismob.s01.group01.tripfit.data.remote.dto.AuthErrorDto;
import com.itismob.s01.group01.tripfit.data.remote.dto.AuthSessionDto;
import com.itismob.s01.group01.tripfit.data.remote.dto.AuthUserDto;
import com.itismob.s01.group01.tripfit.data.remote.dto.RefreshRequest;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/** Config validation, client hardening, delivery guarantees and secret hygiene of {@link AuthRepository}. */
public class AuthRepositoryHardeningTest {

    private MockWebServer server;
    private InMemorySessionStore store;

    @Before
    public void startServer() throws IOException {
        server = new MockWebServer();
        server.start();
        store = new InMemorySessionStore();
    }

    @After
    public void stopServer() throws IOException {
        server.shutdown();
    }

    private AuthRepository repo() {
        return repoFor(server.url("/").toString(), PUBLISHABLE_KEY, store);
    }

    private void enqueueJson(int code, String body) {
        server.enqueue(new MockResponse().setResponseCode(code)
                .setHeader("Content-Type", "application/json").setBody(body));
    }

    private static String sessionJson(int expiresIn) {
        return "{\"access_token\":\"a\",\"refresh_token\":\"r\",\"expires_in\":" + expiresIn
                + ",\"user\":{\"id\":\"u\",\"email\":\"" + EMAIL + "\"}}";
    }

    // ---- base URL validation ----

    @Test
    public void parseBaseUrl_acceptsHttpsWithOrWithoutTrailingSlashesAndPath() {
        for (String url : new String[]{"https://abc.supabase.co", "  https://abc.supabase.co//  ",
                "https://abc.supabase.co/proj"}) {
            HttpUrl parsed = AuthRepository.parseBaseUrl(url);
            assertNotNull(url, parsed);
            assertEquals(url, "https", parsed.scheme());
        }
    }

    @Test
    public void parseBaseUrl_neverAcceptsCleartext_evenForLocalHosts() {
        for (String url : new String[]{"http://localhost:54321", "http://10.0.2.2:54321", "http://127.0.0.1:8080"}) {
            assertNull(url, AuthRepository.parseBaseUrl(url));
        }
    }

    @Test
    public void parseBaseUrl_rejectsUnsafeOrMalformedUrls() {
        String[] bad = {null, "", "   ", "not a url", "ftp://abc.supabase.co", "file:///etc/passwd",
                "http://abc.supabase.co", "http://localhost.evil.test", "http://10.0.2.2.evil.test",
                "https://abc.supabase.co/?apikey=x", "https://abc.supabase.co?x", "https://abc.supabase.co/#frag",
                "https://abc.supabase.co/?", "https://user:pw@abc.supabase.co"};
        for (String url : bad) {
            assertNull(url, AuthRepository.parseBaseUrl(url));
        }
    }

    @Test
    public void unsafeBaseUrl_failsFastWithUnknownAndMakesNoRequest() {
        store.save(seededSession());
        // the raw MockWebServer URL is http://: refused in every build type
        AuthRepository release = repoForRawUrl(server.url("/").toString(), PUBLISHABLE_KEY, store);

        assertFailure(AuthError.UNKNOWN, signIn(release));
        assertFailure(AuthError.UNKNOWN, signUp(release));
        assertFailure(AuthError.UNKNOWN, release.refreshBlocking());
        assertNotNull(store.get());
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void validHttpsBaseUrl_isAcceptedAndReachesTheNetworkLayer() {
        AuthRepository r = repoFor("https://localhost:1", PUBLISHABLE_KEY, store);

        assertFailure(AuthError.OFFLINE, signIn(r));
    }

    // ---- API key ----

    @Test
    public void secretApiKey_isRefusedFailFast() {
        for (String key : new String[]{"sb_secret_abc123", "  sb_secret_abc123  "}) {
            store.save(seededSession());
            AuthRepository r = repoFor(server.url("/").toString(), key, store);

            assertFailure(AuthError.UNKNOWN, signIn(r));
            assertFailure(AuthError.UNKNOWN, signUp(r));
            assertFailure(AuthError.UNKNOWN, r.refreshBlocking());
            assertTrue(AuthTestSupport.<Void>capture(cb -> r.signOut(cb)).isSuccess());
        }
        assertEquals("a secret key must never be put on the wire", 0, server.getRequestCount());
    }

    // ---- client hardening ----

    @Test
    public void hardenClient_disablesRedirectsAndBoundsTheWholeCall() {
        OkHttpClient hardened = AuthRepository.hardenClient(new OkHttpClient());

        assertFalse(hardened.followRedirects());
        assertFalse(hardened.followSslRedirects());
        assertEquals(30_000, hardened.callTimeoutMillis());
    }

    @Test
    public void redirectResponse_isNotFollowedAndMapsToUnknown() {
        server.enqueue(new MockResponse().setResponseCode(302).setHeader("Location", "/elsewhere"));
        enqueueJson(200, fixture("token_success.json"));

        AuthResult<Session> result = signIn(repo());

        assertFailure(AuthError.UNKNOWN, result);
        assertEquals("credentials must not be replayed to a redirect target", 1, server.getRequestCount());
        assertNull(store.get());
    }

    @Test
    public void oversizedErrorBody_isTruncatedNotReadInFull() {
        String padding = new String(new char[200_000]).replace('\0', 'a');
        // The error code sits after 200 KB of padding: only a capped read cuts it off.
        enqueueJson(400, "{\"msg\":\"" + padding + "\",\"error_code\":\"invalid_credentials\"}");

        assertFailure(AuthError.UNKNOWN, signIn(repo()));
    }

    // ---- expires_in ----

    @Test
    public void expiresIn_isClampedToOneDayAndAtLeastOneSecond() {
        int[] given = {10_000_000, 0, -5};
        long[] expected = {86_400L, 1L, 1L};
        for (int i = 0; i < given.length; i++) {
            enqueueJson(200, sessionJson(given[i]));

            Session s = signIn(repo()).getData();

            assertNotNull("expires_in=" + given[i], s);
            assertEquals("expires_in=" + given[i], NOW_SEC + expected[i], s.expiresAtEpochSec);
        }
    }

    @Test
    public void expiresIn_longOverflowIsClampedNotWrapped() {
        enqueueJson(200, "{\"access_token\":\"a\",\"refresh_token\":\"r\",\"expires_in\":9223372036854775807,"
                + "\"user\":{\"id\":\"u\",\"email\":\"" + EMAIL + "\"}}");

        assertEquals(NOW_SEC + 86_400L, signIn(repo()).getData().expiresAtEpochSec);
    }

    // ---- refresh fallbacks ----

    @Test
    public void refresh_responseWithoutUser_fallsBackToCurrentUserIdAndEmail() {
        store.save(seededSession());
        enqueueJson(200, "{\"access_token\":\"a2\",\"refresh_token\":\"r2\",\"expires_in\":60}");

        AuthResult<Session> result = repo().refreshBlocking();

        assertTrue(result.isSuccess());
        assertEquals("user-1", result.getData().userId);
        assertEquals(EMAIL, result.getData().email);
        assertEquals("r2", store.get().refreshToken);
    }

    // ---- input normalisation ----

    @Test
    public void signIn_trimsEmailAndNullPasswordBecomesEmpty() throws Exception {
        enqueueJson(200, fixture("token_success.json"));
        enqueueJson(200, fixture("token_success.json"));
        AuthRepository r = repo();

        AuthTestSupport.<Session>capture(cb -> r.signIn("  " + EMAIL + "\t", null, cb));
        AuthTestSupport.<Session>capture(cb -> r.signIn(null, "pw", cb));

        JsonObject first = new Gson().fromJson(server.takeRequest(1, TimeUnit.SECONDS).getBody().readUtf8(), JsonObject.class);
        assertEquals(EMAIL, first.get("email").getAsString());
        assertEquals("", first.get("password").getAsString());
        JsonObject second = new Gson().fromJson(server.takeRequest(1, TimeUnit.SECONDS).getBody().readUtf8(), JsonObject.class);
        assertEquals("", second.get("email").getAsString());
    }

    @Test
    public void signUp_trimsEmailAndNullPasswordBecomesEmpty() throws Exception {
        enqueueJson(200, fixture("signup_confirm_required.json"));

        AuthTestSupport.<AuthRepository.SignUpOutcome>capture(cb -> repo().signUp(" " + EMAIL + " ", null, cb));

        RecordedRequest req = server.takeRequest(1, TimeUnit.SECONDS);
        JsonObject body = new Gson().fromJson(req.getBody().readUtf8(), JsonObject.class);
        assertEquals(EMAIL, body.get("email").getAsString());
        assertEquals("", body.get("password").getAsString());
    }

    @Test
    public void nullCallbacks_areToleratedAndTheWorkStillHappens() {
        enqueueJson(200, fixture("token_success.json"));
        enqueueJson(200, fixture("signup_confirm_required.json"));
        enqueueJson(200, fixture("token_success.json"));
        server.enqueue(new MockResponse().setResponseCode(204));
        AuthRepository r = repo();

        r.signIn(EMAIL, PASSWORD, null);
        assertNotNull(store.get());
        r.signUp(EMAIL, PASSWORD, null);
        r.refresh(null);
        r.signOut(null);

        assertNull(store.get());
    }

    // ---- executors ----

    private static final class QueueExecutor implements Executor {
        final Queue<Runnable> tasks = new ArrayDeque<>();

        @Override
        public void execute(Runnable command) {
            tasks.add(command);
        }

        void drain() {
            while (!tasks.isEmpty()) {
                tasks.poll().run();
            }
        }
    }

    @Test
    public void workRunsOnTheNetworkExecutorAndCallbacksGoThroughTheMainThreadExecutor() {
        QueueExecutor network = new QueueExecutor();
        QueueExecutor main = new QueueExecutor();
        AuthRepository r = repoWith(server.url("/").toString(), PUBLISHABLE_KEY, store, () -> NOW_MS, network, main);
        enqueueJson(200, fixture("token_success.json"));
        List<AuthResult<Session>> delivered = new ArrayList<>();

        r.signIn(EMAIL, PASSWORD, delivered::add);

        assertEquals("nothing may run on the caller's thread", 0, server.getRequestCount());
        assertEquals(1, network.tasks.size());
        assertEquals(0, main.tasks.size());

        network.drain();

        assertEquals(1, server.getRequestCount());
        assertTrue("callback must wait for the main executor", delivered.isEmpty());
        assertEquals(1, main.tasks.size());

        main.drain();

        assertEquals(1, delivered.size());
        assertTrue(delivered.get(0).isSuccess());
    }

    // ---- store failures: the callback is always delivered ----

    @Test
    public void signOut_clearFailingOnce_isRetriedAndSucceeds() {
        HookedSessionStore flaky = HookedSessionStore.plain();
        flaky.seed(seededSession());
        flaky.failNextClears(1);
        server.enqueue(new MockResponse().setResponseCode(204));

        AuthResult<Void> result = capture(cb -> repoFor(server.url("/").toString(), PUBLISHABLE_KEY, flaky).signOut(cb));

        assertTrue(result.isSuccess());
        assertNull(flaky.get());
        assertEquals(2, flaky.clearCalls());
    }

    @Test
    public void signOut_clearFailingTwice_deliversFailureButStillRevokesOnTheServer() throws Exception {
        HookedSessionStore broken = HookedSessionStore.plain();
        broken.seed(seededSession());
        broken.failNextClears(5);
        server.enqueue(new MockResponse().setResponseCode(204));

        AuthResult<Void> result = capture(cb -> repoFor(server.url("/").toString(), PUBLISHABLE_KEY, broken).signOut(cb));

        assertFailure(AuthError.UNKNOWN, result);
        assertEquals("one retry, no more", 2, broken.clearCalls());
        assertNotNull(server.takeRequest(1, TimeUnit.SECONDS));
    }

    @Test
    public void storeGetThrowing_stillDeliversEveryCallbackExactlyOnce() {
        HookedSessionStore broken = HookedSessionStore.plain();
        broken.failGet();
        AuthRepository r = repoFor(server.url("/").toString(), PUBLISHABLE_KEY, broken);

        assertFailure(AuthError.UNKNOWN, AuthTestSupport.<Session>capture(cb -> r.refresh(cb)));
        assertTrue(AuthTestSupport.<Void>capture(cb -> r.signOut(cb)).isSuccess());
        assertFailure(AuthError.UNKNOWN, r.refreshBlocking());
    }

    @Test
    public void refresh_sessionInvalidWithClearFailingOnce_isRetriedSoTheDeadSessionIsGone() {
        HookedSessionStore flaky = HookedSessionStore.plain();
        flaky.seed(seededSession());
        flaky.failNextClears(1);
        enqueueJson(400, fixture("err_refresh_token_not_found.json"));

        AuthResult<Session> result = repoFor(server.url("/").toString(), PUBLISHABLE_KEY, flaky).refreshBlocking();

        assertFailure(AuthError.SESSION_INVALID, result);
        assertNull(flaky.get());
    }

    // ---- secrets ----

    @Test
    public void secrets_neverAppearInToStringsOrStandardStreamsOrLogs() {
        List<String> logged = new ArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                logged.add(record.getLoggerName() + " " + record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        Logger root = Logger.getLogger("");
        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        PrintStream sink = new PrintStream(captured, true);
        root.addHandler(handler);
        System.setOut(sink);
        System.setErr(sink);
        try {
            exerciseEveryFlow();
        } finally {
            System.setOut(originalOut);
            System.setErr(originalErr);
            root.removeHandler(handler);
        }

        String output = new String(captured.toByteArray(), StandardCharsets.UTF_8) + logged;
        for (String secret : new String[]{PASSWORD, "fake-access-token", "fake-refresh-token", "old-access", "old-refresh"}) {
            assertFalse("leaked into output/logs: " + secret, output.contains(secret));
        }
    }

    private void exerciseEveryFlow() {
        AuthRepository r = repo();
        enqueueJson(200, fixture("token_success.json"));
        signIn(r);
        for (String fixture : new String[]{"err_invalid_credentials.json", "err_legacy_invalid_grant.json"}) {
            enqueueJson(400, fixture(fixture));
            signIn(r);
        }
        enqueueJson(422, fixture("err_weak_password.json"));
        signUp(r);
        enqueueJson(200, fixture("token_success.json"));
        r.refreshBlocking();
        enqueueJson(400, fixture("err_refresh_token_not_found.json"));
        store.save(seededSession());
        r.refreshBlocking();
        server.enqueue(new MockResponse().setResponseCode(500).setBody("PASSWORD=" + PASSWORD));
        signIn(r);
        AuthTestSupport.<Void>capture(cb -> r.signOut(cb));
    }

    @Test
    public void toStrings_ofEverySecretCarryingTypeNeverPrintSecrets() {
        Gson gson = new Gson();
        AuthSessionDto sessionDto = gson.fromJson(fixture("token_success.json"), AuthSessionDto.class);
        AuthUserDto userDto = sessionDto.getUser();
        AuthErrorDto errorDto = AuthErrorDto.parse("{\"error_code\":\"x\",\"msg\":\"" + EMAIL + " " + PASSWORD
                + "\",\"error\":\"e\",\"error_description\":\"" + EMAIL + "\"}");
        Session session = new Session("secret-access", "secret-refresh", 1L, "uid", EMAIL);
        enqueueJson(200, fixture("token_success.json"));
        AuthRepository.SignUpOutcome outcome = signUp(repo()).getData();
        String[] rendered = {
                new AuthCredentialsRequest(EMAIL, PASSWORD).toString(),
                new RefreshRequest("secret-refresh").toString(),
                sessionDto.toString(), userDto.toString(), errorDto.toString(),
                session.toString(), AuthResult.success(session).toString(),
                AuthResult.success(outcome).toString(), outcome.toString(),
                AuthResult.<Session>failure(AuthError.BAD_CREDENTIALS).toString(),
                new AuthFailure(AuthError.BAD_CREDENTIALS).toString(),
        };
        List<String> secrets = Arrays.asList(PASSWORD, "fake-access-token", "fake-refresh-token",
                "secret-access", "secret-refresh");
        for (String text : rendered) {
            for (String secret : secrets) {
                assertFalse(text + " leaks " + secret, text.contains(secret));
            }
        }
        for (String text : Arrays.asList(rendered[0], rendered[2], rendered[3], rendered[4])) {
            assertFalse(text + " leaks the email", text.contains(EMAIL));
        }
    }

    @Test
    public void exceptionMessages_neverContainSecretValues() {
        try {
            new Session("secret-access", "secret-refresh", 1L, null, EMAIL);
            throw new AssertionError("expected NullPointerException");
        } catch (NullPointerException e) {
            assertFalse(String.valueOf(e.getMessage()).contains("secret-"));
        }
    }
}
