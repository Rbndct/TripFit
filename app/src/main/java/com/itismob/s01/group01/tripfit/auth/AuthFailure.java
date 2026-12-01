package com.itismob.s01.group01.tripfit.auth;

import java.util.Objects;

/** Immutable failure carrier: an {@link AuthError} plus a safe message (never server text). */
public final class AuthFailure {

    private final AuthError error;
    private final String message;

    public AuthFailure(AuthError error) {
        this.error = Objects.requireNonNull(error, "error");
        this.message = error.safeMessage();
    }

    public AuthError getError() {
        return error;
    }

    public String getMessage() {
        return message;
    }

    @Override
    public String toString() {
        return "AuthFailure{" + error + "}";
    }
}
