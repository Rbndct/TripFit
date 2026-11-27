package com.itismob.s01.group01.tripfit.data.remote.dto;

import com.google.gson.annotations.SerializedName;

import java.util.List;

/** Response payload from OpenRouteService Matrix API via `ors-proxy`. */
public class OrsMatrixResponse {

    @SerializedName("durations")
    private List<List<Double>> durations;

    @SerializedName("distances")
    private List<List<Double>> distances;

    public List<List<Double>> getDurations() {
        return durations;
    }

    public List<List<Double>> getDistances() {
        return distances;
    }
}
