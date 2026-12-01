package com.itismob.s01.group01.tripfit.data.remote.dto;

import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.annotations.SerializedName;

/**
 * Error body from Supabase Auth, in either shape:
 * {@code {"code":400,"error_code":"...","msg":"..."}} or the legacy
 * {@code {"error":"...","error_description":"..."}}. {@link #parse} never throws and never returns
 * null: anything unreadable becomes an empty DTO. Server text may echo the user's email, so it is
 * kept for classification only and left out of {@link #toString()}.
 */
public final class AuthErrorDto {

    private static final Gson GSON = new Gson();

    @SerializedName("code")
    private JsonElement code;
    @SerializedName("error_code")
    private String errorCode;
    @SerializedName("msg")
    private String msg;
    @SerializedName("error")
    private String error;
    @SerializedName("error_description")
    private String errorDescription;

    public static AuthErrorDto parse(@Nullable String body) {
        if (body == null || body.trim().isEmpty()) {
            return new AuthErrorDto();
        }
        try {
            AuthErrorDto dto = GSON.fromJson(body, AuthErrorDto.class);
            return dto != null ? dto : new AuthErrorDto();
        } catch (RuntimeException e) {
            return new AuthErrorDto();
        }
    }

    /** The in-body numeric code; tolerates a number or a numeric string. */
    @Nullable
    public Integer getCode() {
        if (code == null || !code.isJsonPrimitive()) {
            return null;
        }
        try {
            return code.getAsInt();
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Nullable
    public String getErrorCode() {
        return errorCode;
    }

    @Nullable
    public String getMsg() {
        return msg;
    }

    @Nullable
    public String getError() {
        return error;
    }

    @Nullable
    public String getErrorDescription() {
        return errorDescription;
    }

    @Override
    public String toString() {
        return "AuthErrorDto{code=" + getCode() + ", errorCode=" + errorCode + ", error=" + error + "}";
    }
}
