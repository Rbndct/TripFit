package com.itismob.s01.group01.tripfit.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import com.itismob.s01.group01.tripfit.data.remote.dto.OpenMeteoResponse;

import org.junit.Test;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Unit tests for {@link OpenMeteoDataSource}. */
public class OpenMeteoDataSourceTest {

    private static final String FORECAST_JSON =
            "{\"daily\":{\"time\":[\"2026-12-01\"],\"weathercode\":[61],\"temperature_2m_max\":[14.5],\"precipitation_probability_max\":[80]}}";

    @Test
    public void fetchForecastSync_parsesResponse() throws Exception {
        OkHttpClient fakeClient = new OkHttpClient.Builder()
                .addInterceptor(chain -> new Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(ResponseBody.create(FORECAST_JSON, MediaType.parse("application/json")))
                        .build())
                .build();

        OpenMeteoDataSource dataSource = new OpenMeteoDataSource(fakeClient);

        OpenMeteoResponse result = dataSource.fetchForecastSync(35.6762, 139.6503);

        assertNotNull(result);
        assertNotNull(result.getDaily());
        assertEquals(1, result.getDaily().getTime().size());
        assertEquals(Integer.valueOf(61), result.getDaily().getWeatherCode().get(0));
        assertEquals(Double.valueOf(14.5), result.getDaily().getTemperatureMax().get(0));
        assertEquals(Integer.valueOf(80), result.getDaily().getPrecipitationProbabilityMax().get(0));
    }
}
