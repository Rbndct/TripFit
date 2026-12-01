package com.itismob.s01.group01.tripfit.auth;

import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.PUBLISHABLE_KEY;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.fixture;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.repoWithEvents;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.seededSession;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.signIn;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.signUp;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** {@link AuthRepository} tells {@link SessionEvents} when a sign-in or sign-up saved a session. */
public class AuthRepositorySessionEstablishedTest {

    private MockWebServer server;
    private InMemorySessionStore store;
    private SessionEvents events;
    private int established;
    /** What the store held at the moment each notification fired. */
    private final List<Session> heldAtNotification = new ArrayList<>();

    @Before
    public void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        store = new InMemorySessionStore();
        events = new SessionEvents();
        events.registerEstablished(() -> {
            established++;
            heldAtNotification.add(store.get());
        });
    }

    @After
    public void tearDown() throws IOException {
        server.shutdown();
    }

    private AuthRepository repo(SessionStore sessionStore) {
        return repoWithEvents(server.url("/").toString(), PUBLISHABLE_KEY, sessionStore, events);
    }

    private void enqueue(int code, String fixtureName) {
        server.enqueue(new MockResponse().setResponseCode(code)
                .setHeader("Content-Type", "application/json").setBody(fixture(fixtureName)));
    }

    @Test
    public void signInSuccess_notifiesOnceAfterTheSessionIsSaved() {
        enqueue(200, "token_success.json");

        assertTrue(signIn(repo(store)).isSuccess());

        assertEquals(1, established);
        assertNotNull("the session must already be saved when listeners hear about it", heldAtNotification.get(0));
    }

    @Test
    public void signUpWithSession_notifiesOnce() {
        enqueue(200, "token_success.json");

        assertTrue(signUp(repo(store)).isSuccess());

        assertEquals(1, established);
    }

    @Test
    public void signUpCheckEmail_doesNotNotify() {
        enqueue(200, "signup_confirm_required.json");

        assertTrue(signUp(repo(store)).isSuccess());

        assertEquals(0, established);
    }

    @Test
    public void signInFailure_doesNotNotify() {
        enqueue(400, "err_invalid_credentials.json");

        signIn(repo(store));

        assertEquals(0, established);
    }

    @Test
    public void signInWhoseSaveFails_doesNotNotify() {
        enqueue(200, "token_success.json");
        HookedSessionStore failing = new HookedSessionStore(s -> {
            throw new IllegalStateException("disk full");
        });

        signIn(repo(failing));

        assertEquals(0, established);
    }

    @Test
    public void refresh_doesNotNotify() {
        store.save(seededSession());
        enqueue(200, "token_success.json");

        assertTrue(repo(store).refreshBlocking().isSuccess());

        assertEquals("a refresh keeps the same session; it is not a new one", 0, established);
    }

    @Test
    public void throwingListener_doesNotBreakSignIn() {
        events.registerEstablished(() -> {
            throw new IllegalStateException("listener boom");
        });
        enqueue(200, "token_success.json");

        assertTrue(signIn(repo(store)).isSuccess());
    }

    @Test
    public void repositoryWithoutEvents_stillSignsIn() {
        enqueue(200, "token_success.json");

        assertTrue(signIn(AuthTestSupport.repoFor(server.url("/").toString(), PUBLISHABLE_KEY, store)).isSuccess());
    }
}
