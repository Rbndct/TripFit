package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;

/**
 * Success/failure envelope for auth calls. Mirrors {@link com.itismob.s01.group01.tripfit.data.Result}
 * but keeps a typed {@link AuthFailure}, which {@code Result}'s string-only error cannot carry.
 * {@link #toString()} never prints the payload (it may hold a session).
 */
public final class AuthResult<T> {

    private final T data;
    private final AuthFailure failure;

    private AuthResult(@Nullable T data, @Nullable AuthFailure failure) {
        this.data = data;
        this.failure = failure;
    }

    public static <T> AuthResult<T> success(@Nullable T data) {
        return new AuthResult<>(data, null);
    }

    public static <T> AuthResult<T> failure(AuthError error) {
        return new AuthResult<>(null, new AuthFailure(error));
    }

    public boolean isSuccess() {
        return failure == null;
    }

    @Nullable
    public T getData() {
        return data;
    }

    /** Null on success. */
    @Nullable
    public AuthFailure getFailure() {
        return failure;
    }

    @Override
    public String toString() {
        return failure == null ? "AuthResult{success}" : "AuthResult{" + failure + "}";
    }

    /** Delivered on the main thread by {@link AuthRepository}. */
    public interface Callback<T> {
        void onResult(AuthResult<T> result);
    }
}
