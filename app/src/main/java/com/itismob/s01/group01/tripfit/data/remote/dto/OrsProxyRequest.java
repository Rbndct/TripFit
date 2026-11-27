package com.itismob.s01.group01.tripfit.data.remote.dto;

import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Request payload for Supabase Edge Function `ors-proxy`. */
public class OrsProxyRequest {

    @SerializedName("endpoint")
    private final String endpoint;

    @SerializedName("profile")
    private final String profile;

    @SerializedName("body")
    private final Map<String, Object> body;

    public OrsProxyRequest(String endpoint, String profile, List<double[]> locations) {
        this.endpoint = endpoint;
        this.profile = profile;
        this.body = new HashMap<>();
        // ORS expects [longitude, latitude] coordinates per point.
        List<double[]> coords = new ArrayList<>();
        for (double[] point : locations) {
            coords.add(new double[]{point[1], point[0]});
        }
        this.body.put("locations", coords);
        List<String> metrics = new ArrayList<>();
        metrics.add("duration");
        metrics.add("distance");
        this.body.put("metrics", metrics);
    }

    public String getEndpoint() {
        return endpoint;
    }

    public String getProfile() {
        return profile;
    }

    public Map<String, Object> getBody() {
        return body;
    }
}
