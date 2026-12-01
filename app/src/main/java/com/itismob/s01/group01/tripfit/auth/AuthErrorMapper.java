package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.data.remote.dto.AuthErrorDto;

import java.util.Locale;

/**
 * Turns an HTTP status plus a parsed Supabase error body into an {@link AuthError}. Pure, so it is
 * covered through {@code AuthRepositoryTest}. Server message text is never copied anywhere.
 */
final class AuthErrorMapper {

    private AuthErrorMapper() {
    }

    static AuthError map(int httpCode, AuthErrorDto body, boolean refreshGrant) {
        String code = lower(body.getErrorCode());
        String legacy = lower(body.getError());
        String description = lower(body.getErrorDescription());

        if (httpCode == 429 || "over_request_rate_limit".equals(code)
                || "over_email_send_rate_limit".equals(code)) {
            return AuthError.RATE_LIMITED;
        }
        if ("refresh_token_not_found".equals(code) || "refresh_token_already_used".equals(code)
                || "session_not_found".equals(code) || "session_expired".equals(code)) {
            return AuthError.SESSION_INVALID;
        }
        if (refreshGrant && ("user_banned".equals(code) || "user_not_found".equals(code))) {
            return AuthError.SESSION_INVALID; // the account can never refresh again
        }
        if ("conflict".equals(code) || httpCode == 409) {
            return AuthError.RETRYABLE;
        }
        if ("invalid_credentials".equals(code)) {
            return AuthError.BAD_CREDENTIALS;
        }
        if ("email_not_confirmed".equals(code) || description.contains("email not confirmed")) {
            return AuthError.EMAIL_NOT_CONFIRMED;
        }
        if ("weak_password".equals(code)) {
            return AuthError.WEAK_PASSWORD;
        }
        if ("invalid_grant".equals(legacy)) {
            boolean clientError = httpCode == 400 || httpCode == 401;
            if (refreshGrant) {
                return clientError ? AuthError.SESSION_INVALID : AuthError.UNKNOWN;
            }
            return AuthError.BAD_CREDENTIALS;
        }
        // validation_failed, email_address_invalid, signup_disabled (and user_banned/user_not_found
        // outside refresh) have no dedicated AuthError: the form validates input before calling, and
        // none of these may end a session, so they stay UNKNOWN.
        return AuthError.UNKNOWN;
    }

    /**
     * The ID-token grant answers a rejected token or nonce mismatch with a 400/401 whose code
     * ({@code validation_failed}, {@code bad_jwt}, ...) the password mapping leaves UNKNOWN. Here any
     * such client error that is not rate limiting means "this Google sign-in was refused", never
     * {@link AuthError#BAD_CREDENTIALS} (its text talks about an email and password).
     */
    static AuthError mapIdToken(int httpCode, AuthErrorDto body) {
        String code = lower(body.getErrorCode());
        if ("provider_disabled".equals(code) || "signup_disabled".equals(code)
                || "oauth_provider_not_supported".equals(code)) {
            return AuthError.GOOGLE_UNAVAILABLE; // permanent server configuration: "Try again" would mislead
        }
        AuthError mapped = map(httpCode, body, false);
        boolean clientError = httpCode == 400 || httpCode == 401 || httpCode == 422;
        if (mapped == AuthError.BAD_CREDENTIALS
                || (mapped == AuthError.UNKNOWN && clientError)) {
            return AuthError.GOOGLE_REJECTED;
        }
        return mapped;
    }

    /** Sign-up answers for an already-registered email must look like a fresh sign-up. */
    static boolean isAlreadyRegistered(AuthErrorDto body) {
        String code = lower(body.getErrorCode());
        return "user_already_exists".equals(code) || "email_exists".equals(code);
    }

    private static String lower(@Nullable String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }
}
