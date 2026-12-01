package com.itismob.s01.group01.tripfit.data.remote.dto;

import androidx.annotation.Nullable;

import com.google.gson.annotations.SerializedName;

/** The user object inside an auth session. Only the fields the app uses. */
public final class AuthUserDto {

    @SerializedName("id")
    private String id;
    @SerializedName("email")
    private String email;

    @Nullable
    public String getId() {
        return id;
    }

    @Nullable
    public String getEmail() {
        return email;
    }

    @Override
    public String toString() {
        return "AuthUserDto{id=" + id + ", email=<redacted>}";
    }
}
