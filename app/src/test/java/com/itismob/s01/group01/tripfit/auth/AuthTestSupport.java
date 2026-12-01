package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import com.itismob.s01.group01.tripfit.data.remote.MockServerHttps;

import okhttp3.OkHttpClient;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** Shared constants and helpers for the auth unit tests. */
final class AuthTestSupport {

    static final String PUBLISHABLE_KEY = "sb_publishable_fake_key";
    static final String LEGACY_KEY = "legacy.fake.anon-key";
    static final long NOW_MS = 1_000_000_000_000L;
    static final long NOW_SEC = NOW_MS / 1000L;
    static final String EMAIL = "traveler@example.test";
    static final String PASSWORD = "S3cret-Pass-Phrase!";

    private AuthTestSupport() {
    }

    interface Invoker<T> {
        void run(AuthResult.Callback<T> cb);
    }

    /** The MockWebServer's http URL is presented to production code as https (see MockServerHttps). */
    static AuthRepository repoFor(String url, String key, SessionStore store) {
        return repoWith(url, key, store, () -> NOW_MS, Runnable::run, Runnable::run);
    }

    /** The URL exactly as given, with no https presentation: for testing the URL rules themselves. */
    static AuthRepository repoForRawUrl(String url, String key, SessionStore store) {
        return new AuthRepository(plainClient(), url, key, store, () -> NOW_MS, Runnable::run, Runnable::run);
    }

    static AuthRepository repoWith(String url, String key, SessionStore store, LongSupplier clock,
                                   Executor network, Executor main) {
        OkHttpClient client = MockServerHttps.wrap(plainClient());
        return new AuthRepository(client, MockServerHttps.https(url), key, store, clock, network, main);
    }

    /** Like {@link #repoFor} but reporting "session established" to {@code events}. */
    static AuthRepository repoWithEvents(String url, String key, SessionStore store, SessionEvents events) {
        OkHttpClient client = MockServerHttps.wrap(plainClient());
        return new AuthRepository(client, MockServerHttps.https(url), key, store, () -> NOW_MS,
                Runnable::run, Runnable::run, events);
    }

    private static OkHttpClient plainClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(2, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build();
    }

    static String fixture(String name) {
        try (InputStream in = AuthTestSupport.class.getResourceAsStream("/auth/" + name)) {
            assertNotNull("missing fixture " + name, in);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    static Session seededSession() {
        return new Session("old-access", "old-refresh", NOW_SEC + 10, "user-1", EMAIL);
    }

    /** Runs a call that must deliver exactly one result (synchronous executors). */
    static <T> AuthResult<T> capture(Invoker<T> call) {
        List<AuthResult<T>> out = new ArrayList<>();
        call.run(out::add);
        assertEquals("callback must be invoked exactly once", 1, out.size());
        return out.get(0);
    }

    static AuthResult<Session> signIn(AuthRepository r) {
        return capture(cb -> r.signIn(EMAIL, PASSWORD, cb));
    }

    static AuthResult<AuthRepository.SignUpOutcome> signUp(AuthRepository r) {
        return capture(cb -> r.signUp(EMAIL, PASSWORD, cb));
    }

    static void assertFailure(AuthError expected, AuthResult<?> result) {
        assertFalse("expected a failure but got " + result, result.isSuccess());
        assertEquals(expected, result.getFailure().getError());
        assertNotNull(result.getFailure().getMessage());
    }
}
