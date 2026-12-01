package com.itismob.s01.group01.tripfit.auth;

import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.EMAIL;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.LEGACY_KEY;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.NOW_SEC;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.PASSWORD;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.PUBLISHABLE_KEY;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.assertFailure;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.capture;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.fixture;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.repoFor;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.seededSession;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.signIn;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.signUp;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * {@link AuthRepository} against MockWebServer with synchronous executors. The fixtures under
 * src/test/resources/auth are PROVISIONAL (see the README there).
 */
public class AuthRepositoryTest {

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

    // ---- helpers ----

    private AuthRepository repo() {
        return repo(PUBLISHABLE_KEY, store);
    }

    private AuthRepository repo(String key, SessionStore sessionStore) {
        return repoFor(server.url("/").toString(), key, sessionStore);
    }

    private void enqueue(int code, String fixtureName) {
        server.enqueue(new MockResponse().setResponseCode(code)
                .setHeader("Content-Type", "application/json").setBody(fixture(fixtureName)));
    }

    // ---- sign in ----

    @Test
    public void signIn_success_savesSessionAndReturnsUser() throws Exception {
        enqueue(200, "token_success.json");

        AuthResult<Session> result = signIn(repo());

        assertTrue(result.isSuccess());
        Session s = result.getData();
        assertEquals("fake-access-token", s.accessToken);
        assertEquals("fake-refresh-token", s.refreshToken);
        assertEquals("11111111-1111-4111-8111-111111111111", s.userId);
        assertEquals(EMAIL, s.email);
        Session saved = store.get();
        assertNotNull(saved);
        assertEquals("fake-refresh-token", saved.refreshToken);
    }

    @Test
    public void signIn_invalidCredentials_mapsToBadCredentials() {
        enqueue(400, "err_invalid_credentials.json");

        AuthResult<Session> result = signIn(repo());

        assertFailure(AuthError.BAD_CREDENTIALS, result);
        assertNull(store.get());
    }

    @Test
    public void signIn_legacyInvalidGrantBody_mapsToBadCredentialsWithoutLeakingServerText() {
        enqueue(400, "err_legacy_invalid_grant.json");

        AuthResult<Session> result = signIn(repo());

        assertFailure(AuthError.BAD_CREDENTIALS, result);
        assertFalse(result.getFailure().getMessage().contains(EMAIL));
    }

    @Test
    public void signIn_emailNotConfirmed_mapsToEmailNotConfirmed() {
        enqueue(400, "err_email_not_confirmed.json");

        assertFailure(AuthError.EMAIL_NOT_CONFIRMED, signIn(repo()));
        assertNull(store.get());
    }

    @Test
    public void signIn_successWithoutAccessToken_mapsToUnknownAndSavesNothing() {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"user\":{\"id\":\"x\"}}"));

        assertFailure(AuthError.UNKNOWN, signIn(repo()));
        assertNull(store.get());
    }

    @Test
    public void signIn_sessionCannotBeSaved_mapsToUnknown() {
        enqueue(200, "token_success.json");
        SessionStore failing = new HookedSessionStore(session -> {
            throw new SessionCipherException("boom", null);
        });

        assertFailure(AuthError.UNKNOWN, signIn(repo(PUBLISHABLE_KEY, failing)));
    }

    // ---- sign up ----

    @Test
    public void signUp_confirmationRequired_returnsCheckEmailAndSavesNoSession() {
        enqueue(200, "signup_confirm_required.json");

        AuthResult<AuthRepository.SignUpOutcome> result = signUp(repo());

        assertTrue(result.isSuccess());
        assertTrue(result.getData().isCheckEmail());
        assertNull(result.getData().getSession());
        assertNull(store.get());
    }

    @Test
    public void signUp_confirmationDisabled_returnsSessionAndSaves() {
        enqueue(200, "token_success.json");

        AuthResult<AuthRepository.SignUpOutcome> result = signUp(repo());

        assertTrue(result.isSuccess());
        assertFalse(result.getData().isCheckEmail());
        assertEquals("fake-access-token", result.getData().getSession().accessToken);
        assertEquals("fake-access-token", store.get().accessToken);
    }

    @Test
    public void signUp_weakPassword_mapsToWeakPassword() {
        enqueue(422, "err_weak_password.json");

        assertFailure(AuthError.WEAK_PASSWORD, signUp(repo()));
    }

    @Test
    public void signUp_existingEmail_returnsSameCheckEmailResult() {
        enqueue(200, "signup_confirm_required.json");
        enqueue(200, "signup_existing_email_obfuscated.json");
        AuthRepository r = repo();

        AuthResult<AuthRepository.SignUpOutcome> fresh = signUp(r);
        AuthResult<AuthRepository.SignUpOutcome> existing = signUp(r);

        assertTrue(existing.isSuccess());
        assertTrue(existing.getData().isCheckEmail());
        assertEquals(fresh.isSuccess(), existing.isSuccess());
        assertEquals(fresh.getData().isCheckEmail(), existing.getData().isCheckEmail());
        assertNull(store.get());
    }

    @Test
    public void signUp_userAlreadyExistsError_defensiveBranchMapsToCheckEmailBecauseConfirmationIsOnByPolicy() {
        server.enqueue(new MockResponse().setResponseCode(422)
                .setBody("{\"code\":422,\"error_code\":\"user_already_exists\",\"msg\":\"User already registered\"}"));

        AuthResult<AuthRepository.SignUpOutcome> result = signUp(repo());

        assertTrue(result.isSuccess());
        assertTrue(result.getData().isCheckEmail());
        assertNull(store.get());
    }

    @Test
    public void signUp_checkEmailOutcome_carriesNoSession() {
        enqueue(200, "signup_confirm_required.json");

        AuthRepository.SignUpOutcome outcome = signUp(repo()).getData();

        assertTrue(outcome.isCheckEmail());
        assertNull(outcome.getSession());
    }

    // ---- shared error mapping ----

    @Test
    public void anyCall_429OverRequestRateLimit_mapsToRateLimited() {
        store.save(seededSession());
        AuthRepository r = repo();

        enqueue(429, "err_rate_limit.json");
        assertFailure(AuthError.RATE_LIMITED, signIn(r));
        enqueue(429, "err_rate_limit.json");
        assertFailure(AuthError.RATE_LIMITED, signUp(r));
        enqueue(429, "err_rate_limit.json");
        AuthResult<Session> refreshed = r.refreshBlocking();
        assertFailure(AuthError.RATE_LIMITED, refreshed);
        assertNotNull("rate limit must not sign the user out", store.get());
    }

    @Test
    public void anyCall_429WithEmptyBody_mapsToRateLimited() {
        server.enqueue(new MockResponse().setResponseCode(429));

        assertFailure(AuthError.RATE_LIMITED, signIn(repo()));
    }

    @Test
    public void anyCall_ioException_mapsToOffline() throws Exception {
        store.save(seededSession());
        AuthRepository r = repo();
        server.shutdown();

        assertFailure(AuthError.OFFLINE, signIn(r));
        assertFailure(AuthError.OFFLINE, signUp(r));
        assertFailure(AuthError.OFFLINE, r.refreshBlocking());
    }

    @Test
    public void anyCall_malformed500_mapsToUnknown() {
        store.save(seededSession());
        AuthRepository r = repo();

        server.enqueue(new MockResponse().setResponseCode(500).setBody("<html>oops"));
        assertFailure(AuthError.UNKNOWN, signIn(r));
        server.enqueue(new MockResponse().setResponseCode(500).setBody("<html>oops"));
        assertFailure(AuthError.UNKNOWN, signUp(r));
        server.enqueue(new MockResponse().setResponseCode(502).setBody("{not json"));
        assertFailure(AuthError.UNKNOWN, r.refreshBlocking());
    }

    @Test
    public void anyCall_malformed200_mapsToUnknown() {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{not json"));

        assertFailure(AuthError.UNKNOWN, signIn(repo()));
        assertNull(store.get());
    }

    // ---- refresh ----

    @Test
    public void refresh_success_persistsRotatedRefreshTokenBeforeCallback() {
        List<String> events = new ArrayList<>();
        HookedSessionStore recording = new HookedSessionStore(session -> events.add("save:" + session.refreshToken));
        recording.seed(seededSession());
        enqueue(200, "token_success.json");

        AuthResult<Session> result = repo(PUBLISHABLE_KEY, recording).refreshBlocking();
        events.add("returned");

        assertTrue(result.isSuccess());
        assertEquals("fake-refresh-token", result.getData().refreshToken);
        assertEquals(Arrays.asList("save:fake-refresh-token", "returned"), events);
        assertEquals("fake-refresh-token", recording.get().refreshToken);
    }

    @Test
    public void refresh_asyncVariant_hasPersistedBeforeTheCallbackRuns() {
        store.save(seededSession());
        enqueue(200, "token_success.json");
        AuthRepository r = repo();
        String[] seenInCallback = new String[1];

        r.refresh(result -> seenInCallback[0] = store.get().refreshToken);

        assertEquals("fake-refresh-token", seenInCallback[0]);
    }

    @Test
    public void refresh_refreshTokenNotFound_mapsToSessionInvalidAndClearsSession() {
        store.save(seededSession());
        enqueue(400, "err_refresh_token_not_found.json");

        assertFailure(AuthError.SESSION_INVALID, repo().refreshBlocking());
        assertNull(store.get());
    }

    @Test
    public void refresh_refreshTokenAlreadyUsed_mapsToSessionInvalidAndClearsSession() {
        store.save(seededSession());
        enqueue(400, "err_refresh_token_already_used.json");

        assertFailure(AuthError.SESSION_INVALID, repo().refreshBlocking());
        assertNull(store.get());
    }

    @Test
    public void refresh_legacyInvalidGrantBody_mapsToSessionInvalidAndClearsSession() {
        store.save(seededSession());
        enqueue(400, "err_legacy_invalid_grant.json");

        assertFailure(AuthError.SESSION_INVALID, repo().refreshBlocking());
        assertNull(store.get());
    }

    @Test
    public void refresh_unrecognised401_keepsSession() {
        Session before = seededSession();
        store.save(before);
        server.enqueue(new MockResponse().setResponseCode(401).setBody("nope"));

        assertFailure(AuthError.UNKNOWN, repo().refreshBlocking());
        assertSame(before, store.get());
    }

    @Test
    public void refresh_conflict409_mapsToRetryableAndKeepsSession() {
        Session before = seededSession();
        store.save(before);
        enqueue(409, "err_conflict.json");

        assertFailure(AuthError.RETRYABLE, repo().refreshBlocking());
        assertSame(before, store.get());
    }

    @Test
    public void refresh_ioException_keepsSession() throws Exception {
        Session before = seededSession();
        store.save(before);
        AuthRepository r = repo();
        server.shutdown();

        assertFailure(AuthError.OFFLINE, r.refreshBlocking());
        assertSame(before, store.get());
    }

    @Test
    public void refresh_5xx_keepsSession() {
        Session before = seededSession();
        store.save(before);
        server.enqueue(new MockResponse().setResponseCode(503));

        assertFailure(AuthError.UNKNOWN, repo().refreshBlocking());
        assertSame(before, store.get());
    }

    @Test
    public void refresh_withoutSession_isSessionInvalidAndMakesNoRequest() {
        assertFailure(AuthError.SESSION_INVALID, repo().refreshBlocking());
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void refresh_responseMissingEmail_keepsTheStoredEmail() {
        store.save(seededSession());
        server.enqueue(new MockResponse().setResponseCode(200).setBody(
                "{\"access_token\":\"a2\",\"refresh_token\":\"r2\",\"expires_in\":60,\"user\":{\"id\":\"user-1\"}}"));

        AuthResult<Session> result = repo().refreshBlocking();

        assertTrue(result.isSuccess());
        assertEquals(EMAIL, result.getData().email);
    }

    // ---- sign out ----

    @Test
    public void signOut_callsLogoutAndClearsSession() throws Exception {
        store.save(seededSession());
        server.enqueue(new MockResponse().setResponseCode(204));

        AuthResult<Void> result = capture(cb -> repo().signOut(cb));

        assertTrue(result.isSuccess());
        assertNull(store.get());
        RecordedRequest req = server.takeRequest(1, TimeUnit.SECONDS);
        assertNotNull(req);
        assertEquals("POST", req.getMethod());
        assertEquals("/auth/v1/logout?scope=local", req.getPath());
        assertEquals("Bearer old-access", req.getHeader("Authorization"));
        assertEquals(PUBLISHABLE_KEY, req.getHeader("apikey"));
    }

    @Test
    public void signOut_serverFailureOrOffline_stillClearsSession() throws Exception {
        store.save(seededSession());
        server.enqueue(new MockResponse().setResponseCode(500).setBody("boom"));
        AuthRepository r = repo();

        AuthResult<Void> serverFailure = capture(cb -> r.signOut(cb));
        assertTrue(serverFailure.isSuccess());
        assertNull(store.get());

        store.save(seededSession());
        server.shutdown();
        AuthResult<Void> offline = capture(cb -> r.signOut(cb));
        assertTrue(offline.isSuccess());
        assertNull(store.get());
    }

    @Test
    public void signOut_withoutSession_succeedsAndMakesNoRequest() {
        AuthResult<Void> result = capture(cb -> repo().signOut(cb));

        assertTrue(result.isSuccess());
        assertEquals(0, server.getRequestCount());
    }

    // ---- wire format ----

    @Test
    public void requests_haveExpectedPathsQueryHeadersAndJsonBody() throws Exception {
        store.save(seededSession());
        AuthRepository r = repo();
        enqueue(200, "token_success.json");
        enqueue(200, "signup_confirm_required.json");
        enqueue(200, "token_success.json");

        signIn(r);
        signUp(r);
        store.save(seededSession()); // sign-in above replaced the stored session
        r.refreshBlocking();

        RecordedRequest signIn = server.takeRequest(1, TimeUnit.SECONDS);
        assertEquals("POST", signIn.getMethod());
        assertEquals("/auth/v1/token", signIn.getRequestUrl().encodedPath());
        assertEquals("password", signIn.getRequestUrl().queryParameter("grant_type"));
        assertEquals(PUBLISHABLE_KEY, signIn.getHeader("apikey"));
        assertTrue(signIn.getHeader("Content-Type").startsWith("application/json"));
        JsonObject signInBody = new Gson().fromJson(signIn.getBody().readUtf8(), JsonObject.class);
        assertEquals(EMAIL, signInBody.get("email").getAsString());
        assertEquals(PASSWORD, signInBody.get("password").getAsString());

        RecordedRequest signUp = server.takeRequest(1, TimeUnit.SECONDS);
        assertEquals("POST", signUp.getMethod());
        assertEquals("/auth/v1/signup", signUp.getRequestUrl().encodedPath());
        assertEquals(PUBLISHABLE_KEY, signUp.getHeader("apikey"));
        assertTrue(signUp.getHeader("Content-Type").startsWith("application/json"));
        JsonObject signUpBody = new Gson().fromJson(signUp.getBody().readUtf8(), JsonObject.class);
        assertEquals(EMAIL, signUpBody.get("email").getAsString());
        assertEquals(PASSWORD, signUpBody.get("password").getAsString());

        RecordedRequest refresh = server.takeRequest(1, TimeUnit.SECONDS);
        assertEquals("POST", refresh.getMethod());
        assertEquals("/auth/v1/token", refresh.getRequestUrl().encodedPath());
        assertEquals("refresh_token", refresh.getRequestUrl().queryParameter("grant_type"));
        assertEquals(PUBLISHABLE_KEY, refresh.getHeader("apikey"));
        assertTrue(refresh.getHeader("Content-Type").startsWith("application/json"));
        JsonObject refreshBody = new Gson().fromJson(refresh.getBody().readUtf8(), JsonObject.class);
        assertEquals("old-refresh", refreshBody.get("refresh_token").getAsString());
        assertEquals(1, refreshBody.size());
    }

    @Test
    public void baseUrl_withTrailingSlashesAndPadding_stillTargetsAuthV1() throws Exception {
        enqueue(200, "token_success.json");
        String url = "  " + server.url("/").toString() + "//  ";

        signIn(repoFor(url, PUBLISHABLE_KEY, store));

        assertEquals("/auth/v1/token?grant_type=password", server.takeRequest(1, TimeUnit.SECONDS).getPath());
    }

    @Test
    public void authEndpoints_neverSendUserBearer() throws Exception {
        for (String key : new String[]{PUBLISHABLE_KEY, LEGACY_KEY}) {
            store.save(seededSession());
            AuthRepository r = repo(key, store);
            enqueue(200, "token_success.json");
            enqueue(200, "signup_confirm_required.json");
            enqueue(200, "token_success.json");

            signIn(r);
            store.save(seededSession());
            signUp(r);
            r.refreshBlocking();

            for (int i = 0; i < 3; i++) {
                RecordedRequest req = server.takeRequest(1, TimeUnit.SECONDS);
                String auth = req.getHeader("Authorization");
                assertEquals(key, req.getHeader("apikey"));
                if (key.startsWith("sb_publishable_")) {
                    assertNull("publishable keys are not JWTs and must not be sent as Bearer", auth);
                } else {
                    assertEquals("Bearer " + key, auth);
                }
                assertFalse(String.valueOf(auth).contains("old-access"));
                assertFalse(String.valueOf(auth).contains("fake-access-token"));
            }
        }
    }

    // ---- config and clock ----

    @Test
    public void blankConfig_failsFastWithoutNetwork() {
        store.save(seededSession());
        AuthRepository[] repos = {
                repoFor("", PUBLISHABLE_KEY, store),
                repoFor("   ", PUBLISHABLE_KEY, store),
                repoFor(null, PUBLISHABLE_KEY, store),
                repoFor("not a url", PUBLISHABLE_KEY, store),
                repoFor(server.url("/").toString(), "", store),
                repoFor(server.url("/").toString(), null, store),
        };
        for (AuthRepository r : repos) {
            assertFailure(AuthError.UNKNOWN, signIn(r));
            assertFailure(AuthError.UNKNOWN, signUp(r));
            assertFailure(AuthError.UNKNOWN, r.refreshBlocking());
            assertNotNull("a config problem must not sign the user out", store.get());
        }
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void blankConfig_signOutStillClearsTheSession() {
        store.save(seededSession());

        AuthResult<Void> result = capture(cb -> repoFor("", "", store).signOut(cb));

        assertTrue(result.isSuccess());
        assertNull(store.get());
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void expiresAt_computedFromExpiresInUsingInjectedClock() {
        enqueue(200, "token_success.json"); // expires_in 3600; its expires_at (1999999999) must be ignored

        Session s = signIn(repo()).getData();

        assertEquals(NOW_SEC + 3600L, s.expiresAtEpochSec);
        assertEquals(NOW_SEC + 3600L, store.get().expiresAtEpochSec);
    }

    @Test
    public void currentSession_returnsTheStoredSession() {
        assertNull(repo().currentSession());
        Session s = seededSession();
        store.save(s);

        assertSame(s, repo().currentSession());
    }
}
