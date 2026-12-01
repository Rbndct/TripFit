package com.itismob.s01.group01.tripfit.data.remote.dto;

import androidx.annotation.Nullable;

import com.google.gson.annotations.SerializedName;

/**
 * Success body of the sign-in, refresh and (when confirmation is off) sign-up calls. A sign-up that
 * needs email confirmation returns a bare user object instead, so {@code access_token} is absent.
 * {@code expires_at} is deliberately not modelled: the app derives expiry from {@code expires_in}
 * and its own clock, so device clock skew cannot break the refresh timing.
 */
public final class AuthSessionDto {

    @SerializedName("access_token")
    private String accessToken;
    @SerializedName("token_type")
    private String tokenType;
    @SerializedName("expires_in")
    private long expiresIn;
    @SerializedName("refresh_token")
    private String refreshToken;
    @SerializedName("user")
    private AuthUserDto user;

    @Nullable
    public String getAccessToken() {
        return accessToken;
    }

    @Nullable
    public String getTokenType() {
        return tokenType;
    }

    public long getExpiresIn() {
        return expiresIn;
    }

    @Nullable
    public String getRefreshToken() {
        return refreshToken;
    }

    @Nullable
    public AuthUserDto getUser() {
        return user;
    }

    @Override
    public String toString() {
        return "AuthSessionDto{tokens=<redacted>, expiresIn=" + expiresIn + "}";
    }
}
