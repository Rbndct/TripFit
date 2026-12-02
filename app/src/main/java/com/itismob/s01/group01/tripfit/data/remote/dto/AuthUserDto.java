package com.itismob.s01.group01.tripfit.data.remote.dto;

import androidx.annotation.Nullable;

import com.google.gson.annotations.SerializedName;

/** The user object inside an auth session. Only the fields the app uses. */
public final class AuthUserDto {

    @SerializedName("id")
    private String id;
    @SerializedName("email")
    private String email;
    @SerializedName("user_metadata")
    private UserMetadata userMetadata;

    /** The profile names Google puts in the user's metadata. Personal data: never logged. */
    private static final class UserMetadata {
        @SerializedName("full_name")
        private String fullName;
        @SerializedName("name")
        private String name;
    }

    @Nullable
    public String getId() {
        return id;
    }

    @Nullable
    public String getEmail() {
        return email;
    }

    @Nullable
    public String getFullName() {
        return userMetadata == null ? null : userMetadata.fullName;
    }

    @Nullable
    public String getName() {
        return userMetadata == null ? null : userMetadata.name;
    }

    @Override
    public String toString() {
        return "AuthUserDto{id=" + id + ", email=<redacted>}";
    }
}
