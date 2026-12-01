package com.itismob.s01.group01.tripfit.data.remote.dto;

import com.google.gson.annotations.SerializedName;

/** Body for sign-up and the password grant. The password is a secret: {@link #toString()} hides it. */
public final class AuthCredentialsRequest {

    @SerializedName("email")
    private final String email;
    @SerializedName("password")
    private final String password;

    public AuthCredentialsRequest(String email, String password) {
        this.email = email;
        this.password = password;
    }

    @Override
    public String toString() {
        return "AuthCredentialsRequest{email=<redacted>, password=<redacted>}";
    }
}
