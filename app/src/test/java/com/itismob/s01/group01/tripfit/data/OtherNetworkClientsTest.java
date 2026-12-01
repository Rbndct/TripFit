package com.itismob.s01.group01.tripfit.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

/**
 * The third-party clients (Frankfurter, Open-Meteo, Nominatim) must never carry Supabase
 * credentials. Their real default clients are pointed at a MockWebServer and the wire is inspected.
 */
public class OtherNetworkClientsTest {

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

    /** Same client the app uses, plus a downgrade to the plain-http MockWebServer as the last step. */
    private RecordedRequest wireRequestOf(OkHttpClient appClient, String url) throws Exception {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        OkHttpClient client = appClient.newBuilder().addInterceptor(chain -> chain.proceed(
                chain.request().newBuilder().url(server.url(chain.request().url().encodedPath()
                        + (chain.request().url().query() == null ? "" : "?" + chain.request().url().query())))
                        .build())).build();
        client.newCall(new Request.Builder().url(url).build()).execute().close();
        return server.takeRequest();
    }

    private static void assertNoSupabaseCredentials(RecordedRequest request) {
        assertNull(request.getHeader("apikey"));
        assertNull(request.getHeader("Authorization"));
    }

    @Test
    public void frankfurterClient_sendsNoSupabaseCredentials() throws Exception {
        RecordedRequest request = wireRequestOf(FrankfurterDataSource.defaultHttpClient(),
                "https://api.frankfurter.dev/v1/latest");

        assertEquals("/v1/latest", request.getPath());
        assertNoSupabaseCredentials(request);
    }

    @Test
    public void openMeteoClient_sendsNoSupabaseCredentials() throws Exception {
        RecordedRequest request = wireRequestOf(OpenMeteoDataSource.defaultHttpClient(),
                "https://api.open-meteo.com/v1/forecast?latitude=1&longitude=2");

        assertNoSupabaseCredentials(request);
    }

    @Test
    public void nominatimClient_sendsNoSupabaseCredentials() throws Exception {
        RecordedRequest request = wireRequestOf(NominatimReverseGeocoder.defaultHttpClient(),
                "https://nominatim.openstreetmap.org/reverse?lat=1&lon=2");

        assertNoSupabaseCredentials(request);
    }

    @Test
    public void nominatimGeocoder_withItsDefaultClient_sendsNoSupabaseCredentials() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(500)); // no JSON parsing needed on the JVM
        OkHttpClient toServer = NominatimReverseGeocoder.defaultHttpClient().newBuilder()
                .addInterceptor(chain -> chain.proceed(chain.request().newBuilder()
                        .url(server.url("/reverse")).build()))
                .build();

        assertNull(new NominatimReverseGeocoder(toServer).reverseGeocode(1.0, 2.0));

        assertNoSupabaseCredentials(server.takeRequest());
    }
}
