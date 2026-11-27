package com.itismob.s01.group01.tripfit.data;

import com.itismob.s01.group01.tripfit.data.remote.OpenMeteoApi;
import com.itismob.s01.group01.tripfit.data.remote.dto.OpenMeteoResponse;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/** Keyless daily forecast fetcher from Open-Meteo. */
public class OpenMeteoDataSource {

    private static final String BASE_URL = "https://api.open-meteo.com/";
    private final OpenMeteoApi api;

    public OpenMeteoDataSource() {
        this(defaultHttpClient());
    }

    OpenMeteoDataSource(OkHttpClient httpClient) {
        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(BASE_URL)
                .client(httpClient)
                .addConverterFactory(GsonConverterFactory.create())
                .build();
        this.api = retrofit.create(OpenMeteoApi.class);
    }

    public OpenMeteoResponse fetchForecastSync(double lat, double lng) throws IOException {
        Response<OpenMeteoResponse> response = api.getForecast(lat, lng).execute();
        if (!response.isSuccessful() || response.body() == null) {
            throw new IOException("Open-Meteo request failed: HTTP " + response.code());
        }
        return response.body();
    }

    private static OkHttpClient defaultHttpClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .build();
    }
}
