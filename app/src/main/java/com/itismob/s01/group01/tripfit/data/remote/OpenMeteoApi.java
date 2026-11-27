package com.itismob.s01.group01.tripfit.data.remote;

import com.itismob.s01.group01.tripfit.data.remote.dto.OpenMeteoResponse;

import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Query;

/** Keyless daily weather forecast API from Open-Meteo. */
public interface OpenMeteoApi {

    @GET("v1/forecast?daily=weathercode,temperature_2m_max,precipitation_probability_max&timezone=auto")
    Call<OpenMeteoResponse> getForecast(
            @Query("latitude") double latitude,
            @Query("longitude") double longitude
    );
}
