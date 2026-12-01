package com.itismob.s01.group01.tripfit.data.remote.dto;

import com.google.gson.annotations.SerializedName;

/** Body for the refresh-token grant. The token is a secret: {@link #toString()} hides it. */
public final class RefreshRequest {

    @SerializedName("refresh_token")
    private final String refreshToken;

    public RefreshRequest(String refreshToken) {
        this.refreshToken = refreshToken;
    }

    @Override
    public String toString() {
        return "RefreshRequest{refreshToken=<redacted>}";
    }
}
