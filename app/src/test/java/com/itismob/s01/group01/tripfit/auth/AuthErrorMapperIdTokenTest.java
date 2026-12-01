package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;

import com.itismob.s01.group01.tripfit.data.remote.dto.AuthErrorDto;

import org.junit.Test;

/** Pins how the ID-token grant maps error codes: refused token vs permanent config problem. */
public class AuthErrorMapperIdTokenTest {

    private static AuthError map(int status, String errorCode) {
        String body = errorCode == null ? "" : "{\"error_code\":\"" + errorCode + "\"}";
        return AuthErrorMapper.mapIdToken(status, AuthErrorDto.parse(body));
    }

    @Test
    public void providerDisabled_isUnavailableNotRetryable() {
        assertEquals(AuthError.GOOGLE_UNAVAILABLE, map(400, "provider_disabled"));
        assertEquals(AuthError.GOOGLE_UNAVAILABLE, map(422, "provider_disabled"));
        assertEquals(AuthError.GOOGLE_UNAVAILABLE, map(403, "provider_disabled"));
    }

    @Test
    public void signupDisabled_isUnavailable() {
        assertEquals(AuthError.GOOGLE_UNAVAILABLE, map(422, "signup_disabled"));
        assertEquals(AuthError.GOOGLE_UNAVAILABLE, map(400, "signup_disabled"));
        assertEquals(AuthError.GOOGLE_UNAVAILABLE, map(403, "signup_disabled"));
    }

    @Test
    public void otherPermanentConfigCodes_areUnavailable() {
        assertEquals(AuthError.GOOGLE_UNAVAILABLE, map(400, "oauth_provider_not_supported"));
        assertEquals(AuthError.GOOGLE_UNAVAILABLE, map(400, "PROVIDER_DISABLED"));
    }

    @Test
    public void rejectedTokenOrNonce_isRejected() {
        assertEquals(AuthError.GOOGLE_REJECTED, map(400, "validation_failed"));
        assertEquals(AuthError.GOOGLE_REJECTED, map(401, "bad_jwt"));
        assertEquals(AuthError.GOOGLE_REJECTED, map(422, "validation_failed"));
        assertEquals(AuthError.GOOGLE_REJECTED, map(400, null));
        assertEquals(AuthError.GOOGLE_REJECTED, map(401, null));
        assertEquals(AuthError.GOOGLE_REJECTED, map(422, null));
        assertEquals(AuthError.GOOGLE_REJECTED, map(400, "invalid_credentials"));
    }

    @Test
    public void forbiddenWithoutConfigCode_staysUnknown() {
        assertEquals(AuthError.UNKNOWN, map(403, "something_new"));
        assertEquals(AuthError.UNKNOWN, map(403, null));
    }

    @Test
    public void rateLimitAndServerErrors_keepTheirOwnMapping() {
        assertEquals(AuthError.RATE_LIMITED, map(429, null));
        assertEquals(AuthError.RATE_LIMITED, map(400, "over_request_rate_limit"));
        assertEquals(AuthError.UNKNOWN, map(500, null));
        assertEquals(AuthError.UNKNOWN, map(503, "something_new"));
    }
}
