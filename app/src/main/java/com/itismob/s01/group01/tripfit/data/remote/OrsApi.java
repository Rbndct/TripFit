package com.itismob.s01.group01.tripfit.data.remote;

import com.itismob.s01.group01.tripfit.data.remote.dto.OrsMatrixResponse;
import com.itismob.s01.group01.tripfit.data.remote.dto.OrsProxyRequest;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.POST;

/** Retrofit endpoint for Supabase Edge Function `ors-proxy`. */
public interface OrsApi {

    @POST("functions/v1/ors-proxy")
    Call<OrsMatrixResponse> fetchMatrix(@Body OrsProxyRequest request);
}
