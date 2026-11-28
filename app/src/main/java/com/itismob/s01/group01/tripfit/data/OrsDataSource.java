package com.itismob.s01.group01.tripfit.data;

import com.itismob.s01.group01.tripfit.BuildConfig;
import com.itismob.s01.group01.tripfit.data.remote.OrsApi;
import com.itismob.s01.group01.tripfit.data.remote.dto.OrsMatrixResponse;
import com.itismob.s01.group01.tripfit.data.remote.dto.OrsProxyRequest;
import com.itismob.s01.group01.tripfit.prototype.TravelMode;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/** Executes matrix requests through the server-side Supabase Edge Function `ors-proxy`. */
public class OrsDataSource {

    private final OrsApi api;

    public OrsDataSource() {
        this(defaultHttpClient());
    }

    OrsDataSource(OkHttpClient httpClient) {
        this(httpClient, BuildConfig.SUPABASE_URL);
    }

    OrsDataSource(OkHttpClient httpClient, String supabaseUrl) {
        if (supabaseUrl == null || supabaseUrl.trim().isEmpty() || HttpUrl.parse(supabaseUrl.trim()) == null) {
            this.api = null;
            return;
        }
        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(supabaseUrl.trim().replaceAll("/+$", "") + "/")
                .client(httpClient)
                .addConverterFactory(GsonConverterFactory.create())
                .build();
        this.api = retrofit.create(OrsApi.class);
    }

    public OrsMatrixResponse fetchMatrixSync(TravelMode mode, List<double[]> locations) throws IOException {
        if (api == null) {
            throw new IOException("Supabase Edge Functions unavailable: SUPABASE_URL not configured.");
        }
        String profile = toOrsProfile(mode);
        if (profile == null) {
            throw new IOException("No ORS profile for travel mode: " + mode);
        }
        OrsProxyRequest request = new OrsProxyRequest("matrix", profile, locations);
        Response<OrsMatrixResponse> response = api.fetchMatrix(request).execute();
        if (!response.isSuccessful() || response.body() == null) {
            throw new IOException("ORS matrix proxy failed: HTTP " + response.code());
        }
        return response.body();
    }

    /** ORS profile for a mode, or null when ORS cannot route it (transit, unknown). */
    static String toOrsProfile(TravelMode mode) {
        if (mode == null) {
            return null;
        }
        switch (mode) {
            case WALK: return "foot-walking";
            case CYCLE: return "cycling-regular";
            case DRIVE: return "driving-car";
            default: return null;
        }
    }

    private static OkHttpClient defaultHttpClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .callTimeout(20, TimeUnit.SECONDS)
                .addInterceptor(chain -> chain.proceed(chain.request().newBuilder()
                        .addHeader("apikey", BuildConfig.SUPABASE_ANON_KEY)
                        .addHeader("Authorization", "Bearer " + BuildConfig.SUPABASE_ANON_KEY)
                        .build()))
                .build();
    }
}
