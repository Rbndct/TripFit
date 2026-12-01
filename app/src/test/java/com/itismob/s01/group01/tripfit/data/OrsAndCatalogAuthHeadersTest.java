package com.itismob.s01.group01.tripfit.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import com.itismob.s01.group01.tripfit.auth.SessionEvents;
import com.itismob.s01.group01.tripfit.auth.TokenRefresher;
import com.itismob.s01.group01.tripfit.auth.AuthError;
import com.itismob.s01.group01.tripfit.auth.AuthResult;
import com.itismob.s01.group01.tripfit.auth.Session;
import com.itismob.s01.group01.tripfit.data.remote.MockServerHttps;
import com.itismob.s01.group01.tripfit.data.remote.SupabaseHttp;
import com.itismob.s01.group01.tripfit.prototype.TravelMode;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

/** Wiring tests: the data sources use the intended Supabase client and header behavior. */
public class OrsAndCatalogAuthHeadersTest {

    private static final String KEY = "legacy.fake.anon-key";

    private MockWebServer server;

    @Before
    public void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
    }

    @After
    public void tearDown() throws IOException {
        server.shutdown();
    }

    private static TokenRefresher signedInAs(String access) {
        Session s = new Session(access, "r", System.currentTimeMillis() / 1000 + 3600, "u", "e@example.test");
        return new TokenRefresher() {
            @Override
            public Session currentSession() {
                return s;
            }

            @Override
            public AuthResult<Session> refreshBlocking(String stale) {
                return AuthResult.failure(AuthError.UNKNOWN);
            }
        };
    }

    @Test
    public void orsRequests_stillCarryAnonApikeyAndBearer_evenWhenSignedIn() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(200)
                .setBody("{\"durations\":[[0.0,1.0],[1.0,0.0]],\"distances\":[[0.0,1.0],[1.0,0.0]]}"));
        List<double[]> pts = new ArrayList<>();
        pts.add(new double[]{35.6, 139.6});
        pts.add(new double[]{35.7, 139.7});

        new OrsDataSource(OrsDataSource.newClient(KEY), server.url("/").toString())
                .fetchMatrixSync(TravelMode.WALK, pts);

        RecordedRequest request = server.takeRequest();
        assertEquals("/functions/v1/ors-proxy", request.getPath());
        assertEquals(KEY, request.getHeader("apikey"));
        assertEquals("Bearer " + KEY, request.getHeader("Authorization"));
    }

    @Test
    public void catalogRequests_useSignedInUsersToken() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("[]"));
        String url = MockServerHttps.base(server).toString();
        RemoteDataSource data = new RemoteDataSource(MockServerHttps.wrap(
                SupabaseHttp.userOrAnon(url, KEY, signedInAs("user-token"), new SessionEvents())), url);

        assertNotNull(data.fetchCitiesSync());

        RecordedRequest request = server.takeRequest();
        assertEquals(KEY, request.getHeader("apikey"));
        assertEquals("Bearer user-token", request.getHeader("Authorization"));
    }
}
