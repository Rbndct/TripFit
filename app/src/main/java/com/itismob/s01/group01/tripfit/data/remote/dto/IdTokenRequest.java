package com.itismob.s01.group01.tripfit.data.remote.dto;

import com.google.gson.annotations.SerializedName;

/**
 * Body for the OpenID Connect ID-token grant. {@code nonce} is the RAW nonce (Google was given its
 * SHA-256). Both the token and the nonce are secrets: {@link #toString()} hides them.
 */
public final class IdTokenRequest {

    private static final String PROVIDER_GOOGLE = "google";

    @SerializedName("provider")
    private final String provider;
    @SerializedName("id_token")
    private final String idToken;
    @SerializedName("nonce")
    private final String nonce;

    public IdTokenRequest(String idToken, String nonce) {
        this.provider = PROVIDER_GOOGLE;
        this.idToken = idToken;
        this.nonce = nonce;
    }

    @Override
    public String toString() {
        return "IdTokenRequest{provider=" + provider + ", id_token=<redacted>, nonce=<redacted>}";
    }
}
