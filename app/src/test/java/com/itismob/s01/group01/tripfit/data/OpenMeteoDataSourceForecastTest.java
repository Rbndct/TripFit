package com.itismob.s01.group01.tripfit.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.itismob.s01.group01.tripfit.data.remote.dto.OpenMeteoResponse;

import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Request shape and response validation for {@link OpenMeteoDataSource}. */
public class OpenMeteoDataSourceForecastTest {

    private static final String SIXTEEN_DAYS_WITH_NULL_TAIL =
            "{\"daily\":{\"time\":[\"2026-12-01\",\"2026-12-02\"],\"weathercode\":[61,null]}}";

    private static OpenMeteoDataSource sourceReturning(String json, AtomicReference<HttpUrl> seen) {
        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    if (seen != null) {
                        seen.set(chain.request().url());
                    }
                    return new Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(ResponseBody.create(json, MediaType.parse("application/json")))
                            .build();
                })
                .build();
        return new OpenMeteoDataSource(client);
    }

    private static void assertFetchFails(String json) {
        try {
            sourceReturning(json, null).fetchForecastSync(14.6, 121.0);
            fail("expected IOException for " + json);
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("Open-Meteo"));
        }
    }

    @Test
    public void requestAsksForSixteenForecastDaysWithoutDateRange() throws Exception {
        AtomicReference<HttpUrl> seen = new AtomicReference<>();

        sourceReturning(SIXTEEN_DAYS_WITH_NULL_TAIL, seen).fetchForecastSync(14.6, 121.0);

        HttpUrl url = seen.get();
        assertEquals("16", url.queryParameter("forecast_days"));
        assertNull(url.queryParameter("start_date"));
        assertNull(url.queryParameter("end_date"));
        assertEquals("14.6", url.queryParameter("latitude"));
        assertTrue(url.queryParameter("daily").contains("weathercode"));
    }

    @Test
    public void nullWeatherCodeEntriesParseWithoutCrashing() throws Exception {
        OpenMeteoResponse response = sourceReturning(SIXTEEN_DAYS_WITH_NULL_TAIL, null)
                .fetchForecastSync(14.6, 121.0);

        assertEquals(2, response.getDaily().getWeatherCode().size());
        assertNull(response.getDaily().getWeatherCode().get(1));
    }

    @Test
    public void missingDailyBlockIsAnIoError() {
        assertFetchFails("{}");
    }

    @Test
    public void missingTimeOrWeatherCodeArrayIsAnIoError() {
        assertFetchFails("{\"daily\":{\"weathercode\":[1]}}");
        assertFetchFails("{\"daily\":{\"time\":[\"2026-12-01\"]}}");
    }

    @Test
    public void mismatchedTimeAndWeatherCodeLengthsAreAnIoError() {
        assertFetchFails("{\"daily\":{\"time\":[\"2026-12-01\",\"2026-12-02\"],\"weathercode\":[1]}}");
    }

    @Test
    public void tooManyDailyEntriesAreAnIoError() {
        StringBuilder times = new StringBuilder(), codes = new StringBuilder();
        for (int i = 0; i < 33; i++) {
            if (i > 0) { times.append(','); codes.append(','); }
            times.append("\"2026-12-01\""); codes.append(1);
        }
        assertFetchFails("{\"daily\":{\"time\":[" + times + "],\"weathercode\":[" + codes + "]}}");
    }
}
