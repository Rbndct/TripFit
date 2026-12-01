package com.itismob.s01.group01.tripfit.auth;

/** Why an auth call failed. Each carries a fixed, safe message that never echoes server text. */
public enum AuthError {
    BAD_CREDENTIALS("Incorrect email or password."),
    EMAIL_NOT_CONFIRMED("Confirm your email address, then sign in."),
    WEAK_PASSWORD("Choose a stronger password."),
    RATE_LIMITED("Too many attempts. Try again in a moment."),
    OFFLINE("No connection. Check your network and try again."),
    /** The refresh token is dead; the user must sign in again. */
    SESSION_INVALID("Your session has expired. Sign in again."),
    /** Transient server conflict; the session is intact, so retry. */
    RETRYABLE("Temporary problem. Try again."),
    UNKNOWN("Something went wrong. Try again.");

    private final String safeMessage;

    AuthError(String safeMessage) {
        this.safeMessage = safeMessage;
    }

    public String safeMessage() {
        return safeMessage;
    }
}
