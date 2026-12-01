package com.itismob.s01.group01.tripfit.auth;

import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.PUBLISHABLE_KEY;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.assertFailure;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.capture;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.fixture;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.repoWithEvents;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.seededSession;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.itismob.s01.group01.tripfit.data.remote.dto.IdTokenRequest;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

/** Google ID-token exchange in {@link AuthRepository} against MockWebServer. */
public class AuthRepositoryIdTokenTest {

    private static final String ID_TOKEN = "fake.google.id-token";
    private static final String NONCE = "raw-nonce-0123456789";

    private MockWebServer server;
    private InMemorySessionStore store;
    private SessionEvents events;
    private int established;

    @Before
    public void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        store = new InMemorySessionStore();
        events = new SessionEvents();
        events.registerEstablished(() -> established++);
    }

    @After
    public void tearDown() throws IOException {
        server.shutdown();
    }

    private AuthRepository repo() {
        return repoWithEvents(server.url("/").toString(), PUBLISHABLE_KEY, store, events);
    }

    private void enqueue(int code, String fixtureName) {
        server.enqueue(new MockResponse().setResponseCode(code)
                .setHeader("Content-Type", "application/json").setBody(fixture(fixtureName)));
    }

    private AuthResult<Session> exchange(String idToken, String nonce) {
        AuthRepository r = repo();
        return capture(cb -> r.signInWithIdToken(idToken, nonce, cb));
    }

    @Test
    public void success_savesSessionTakesEmailFromResponseAndAnnounces() {
        enqueue(200, "token_success_google.json");

        AuthResult<Session> result = exchange(ID_TOKEN, NONCE);

        assertTrue(result.isSuccess());
        Session s = result.getData();
        assertEquals("fake-google-access-token", s.accessToken);
        assertEquals("fake-google-refresh-token", s.refreshToken);
        assertEquals("22222222-2222-4222-8222-222222222222", s.userId);
        assertEquals("google.traveler@example.test", s.email);
        assertNotNull(store.get());
        assertEquals("fake-google-refresh-token", store.get().refreshToken);
        assertEquals(1, established);
    }

    @Test
    public void request_hitsIdTokenGrantWithProviderTokenAndRawNonce() throws Exception {
        enqueue(200, "token_success_google.json");

        exchange(ID_TOKEN, NONCE);

        RecordedRequest req = server.takeRequest(1, TimeUnit.SECONDS);
        assertNotNull(req);
        assertEquals("POST", req.getMethod());
        assertEquals("/auth/v1/token?grant_type=id_token", req.getPath());
        assertEquals(PUBLISHABLE_KEY, req.getHeader("apikey"));
        JsonObject body = new Gson().fromJson(req.getBody().readUtf8(), JsonObject.class);
        assertEquals("google", body.get("provider").getAsString());
        assertEquals(ID_TOKEN, body.get("id_token").getAsString());
        assertEquals(NONCE, body.get("nonce").getAsString());
    }

    @Test
    public void rejectedToken_mapsToGoogleRejectedAndSavesNothing() {
        enqueue(400, "err_id_token_rejected.json");

        AuthResult<Session> result = exchange(ID_TOKEN, NONCE);

        assertFailure(AuthError.GOOGLE_REJECTED, result);
        assertNull(store.get());
        assertEquals(0, established);
        assertFalse(result.getFailure().getMessage().contains("Bad ID token"));
    }

    @Test
    public void unauthorizedToken_mapsToGoogleRejected() {
        enqueue(401, "err_id_token_rejected.json");

        assertFailure(AuthError.GOOGLE_REJECTED, exchange(ID_TOKEN, NONCE));
    }

    @Test
    public void nonceMismatch_mapsToGoogleRejectedWithoutServerText() {
        enqueue(400, "err_nonce_mismatch.json");

        AuthResult<Session> result = exchange(ID_TOKEN, NONCE);

        assertFailure(AuthError.GOOGLE_REJECTED, result);
        assertFalse(result.getFailure().getMessage().contains("Nonces"));
        assertNull(store.get());
    }

    @Test
    public void rateLimited_mapsToRateLimited() {
        enqueue(429, "err_rate_limit.json");

        assertFailure(AuthError.RATE_LIMITED, exchange(ID_TOKEN, NONCE));
    }

    @Test
    public void serverError_mapsToUnknown() {
        server.enqueue(new MockResponse().setResponseCode(500).setBody("{}"));

        assertFailure(AuthError.UNKNOWN, exchange(ID_TOKEN, NONCE));
    }

    @Test
    public void offline_mapsToOffline() {
        server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START));

        assertFailure(AuthError.OFFLINE, exchange(ID_TOKEN, NONCE));
        assertNull(store.get());
    }

    @Test
    public void responseWithoutEmail_failsClosedAndSavesNothing() {
        enqueue(200, "token_success_google_no_email.json");

        AuthResult<Session> result = exchange(ID_TOKEN, NONCE);

        assertFailure(AuthError.UNKNOWN, result);
        assertNull(store.get());
        assertEquals(0, established);
    }

    @Test
    public void responseWithoutEmail_revokesTheOrphanedServerSessionWithItsOwnToken() throws Exception {
        enqueue(200, "token_success_google_no_email.json");
        server.enqueue(new MockResponse().setResponseCode(204));

        AuthResult<Session> result = exchange(ID_TOKEN, NONCE);

        assertFailure(AuthError.UNKNOWN, result);
        assertEquals(2, server.getRequestCount());
        server.takeRequest(1, TimeUnit.SECONDS); // the token grant
        RecordedRequest logout = server.takeRequest(1, TimeUnit.SECONDS);
        assertNotNull(logout);
        assertEquals("POST", logout.getMethod());
        assertEquals("/auth/v1/logout?scope=local", logout.getPath());
        assertEquals("Bearer fake-google-access-token", logout.getHeader("Authorization"));
        assertEquals(PUBLISHABLE_KEY, logout.getHeader("apikey"));
        assertNull(store.get());
    }

    @Test
    public void responseWithoutEmail_failedRevokeIsIgnoredAndFailureStillReturned() {
        enqueue(200, "token_success_google_no_email.json");
        server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START));

        AuthResult<Session> result = exchange(ID_TOKEN, NONCE);

        assertFailure(AuthError.UNKNOWN, result);
        assertEquals(2, server.getRequestCount());
        assertEquals(0, established);
    }

    @Test
    public void successfulExchange_makesNoLogoutCall() {
        enqueue(200, "token_success_google.json");

        exchange(ID_TOKEN, NONCE);

        assertEquals(1, server.getRequestCount());
    }

    @Test
    public void rejectedExchange_makesNoLogoutCall() {
        enqueue(400, "err_id_token_rejected.json");

        exchange(ID_TOKEN, NONCE);

        assertEquals(1, server.getRequestCount());
    }

    @Test
    public void blankOrNullInputs_failWithoutAnyHttpCall() {
        AuthError expected = AuthError.GOOGLE_REJECTED;
        assertFailure(expected, exchange("", NONCE));
        assertFailure(expected, exchange("   ", NONCE));
        assertFailure(expected, exchange(null, NONCE));
        assertFailure(expected, exchange(ID_TOKEN, ""));
        assertFailure(expected, exchange(ID_TOKEN, " "));
        assertFailure(expected, exchange(ID_TOKEN, null));

        assertEquals(0, server.getRequestCount());
        assertEquals(0, established);
    }

    @Test
    public void failedExchange_keepsExistingSessionUntouched() {
        store.save(seededSession());
        enqueue(400, "err_id_token_rejected.json");

        exchange(ID_TOKEN, NONCE);

        assertEquals("old-refresh", store.get().refreshToken);
    }

    @Test
    public void requestToString_neverContainsTokenOrNonce() {
        String text = new IdTokenRequest(ID_TOKEN, NONCE).toString();

        assertFalse(text.contains(ID_TOKEN));
        assertFalse(text.contains(NONCE));
    }
}
