package com.itismob.s01.group01.tripfit.auth;

import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.EMAIL;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.NOW_SEC;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.PUBLISHABLE_KEY;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.fixture;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.repoFor;
import static com.itismob.s01.group01.tripfit.auth.AuthTestSupport.seededSession;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import com.itismob.s01.group01.tripfit.data.remote.dto.AuthUserDto;

import java.io.IOException;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** {@link AuthRepository#fetchUserBlocking()}: the server profile used to name the calendar. */
public class AuthRepositoryUserTest {

    private static final String USER_JSON = "{\"id\":\"u-1\",\"email\":\"" + EMAIL + "\","
            + "\"user_metadata\":{\"full_name\":\"Ana Reyes\",\"name\":\"Ana\"}}";

    private MockWebServer server;
    private InMemorySessionStore store;

    @Before
    public void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        store = new InMemorySessionStore();
        store.save(new Session("acc-1", "ref-1", NOW_SEC + 3600, "u-1", EMAIL));
    }

    @After
    public void tearDown() throws IOException {
        server.shutdown();
    }

    private AuthRepository repo() {
        return repoFor(server.url("/").toString(), PUBLISHABLE_KEY, store);
    }

    private static MockResponse json(int code, String body) {
        return new MockResponse().setResponseCode(code)
                .setHeader("Content-Type", "application/json").setBody(body);
    }

    @Test
    public void returnsTheNamesFromUserMetadata() throws Exception {
        server.enqueue(json(200, USER_JSON));
        AuthUserDto user = repo().fetchUserBlocking();
        assertNotNull(user);
        assertEquals("Ana Reyes", user.getFullName());
        assertEquals("Ana", user.getName());
        RecordedRequest request = server.takeRequest();
        assertEquals("GET", request.getMethod());
        assertEquals("/auth/v1/user", request.getPath());
        assertEquals(PUBLISHABLE_KEY, request.getHeader("apikey"));
        assertEquals("Bearer acc-1", request.getHeader("Authorization"));
    }

    @Test
    public void missingMetadataGivesNullNames() {
        server.enqueue(json(200, "{\"id\":\"u-1\",\"email\":\"" + EMAIL + "\"}"));
        AuthUserDto user = repo().fetchUserBlocking();
        assertNotNull(user);
        assertNull(user.getFullName());
        assertNull(user.getName());
    }

    @Test
    public void noSessionMeansNoRequest() {
        store.clear();
        assertNull(repo().fetchUserBlocking());
        assertEquals(0, server.getRequestCount());
    }

    @Test
    public void failuresGiveNull() {
        server.enqueue(json(401, "{\"msg\":\"bad jwt\"}"));
        assertNull(repo().fetchUserBlocking());
        server.enqueue(json(500, "{}"));
        assertNull(repo().fetchUserBlocking());
        server.enqueue(json(200, "not json"));
        assertNull(repo().fetchUserBlocking());
    }

    @Test
    public void anAboutToExpireTokenIsRefreshedFirst() throws Exception {
        store.save(seededSession());
        server.enqueue(json(200, fixture("token_success.json")));
        server.enqueue(json(200, USER_JSON));
        AuthUserDto user = repo().fetchUserBlocking();
        assertNotNull(user);
        assertEquals("/auth/v1/token?grant_type=refresh_token", server.takeRequest().getPath());
        assertEquals("Bearer fake-access-token", server.takeRequest().getHeader("Authorization"));
    }

    @Test
    public void userToStringStillHidesPersonalData() {
        server.enqueue(json(200, USER_JSON));
        String text = repo().fetchUserBlocking().toString();
        assertFalse(text, text.contains("Ana"));
        assertFalse(text, text.contains(EMAIL));
    }
}
