package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.data.remote.dto.AuthErrorDto;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameters;

import java.util.ArrayList;
import java.util.List;

/** error_code x HTTP status x endpoint kind, as one table. */
@RunWith(Parameterized.class)
public class AuthErrorMapperTest {

    private enum Kind {
        SIGN_IN(false), SIGN_UP(false), REFRESH(true);

        final boolean refreshGrant;

        Kind(boolean refreshGrant) {
            this.refreshGrant = refreshGrant;
        }
    }

    private static final Kind[] ALL = {Kind.SIGN_IN, Kind.SIGN_UP, Kind.REFRESH};
    private static final Kind[] GRANTS = {Kind.SIGN_IN, Kind.SIGN_UP};
    private static final Kind[] REFRESH_ONLY = {Kind.REFRESH};

    private final Kind kind;
    private final int status;
    private final String body;
    private final AuthError expected;

    public AuthErrorMapperTest(String label, Kind kind, int status, String body, AuthError expected) {
        this.kind = kind;
        this.status = status;
        this.body = body;
        this.expected = expected;
    }

    private static void rows(List<Object[]> out, Kind[] kinds, int[] statuses, String body, AuthError expected) {
        for (Kind kind : kinds) {
            for (int status : statuses) {
                out.add(new Object[]{kind + " " + status + " " + body, kind, status, body, expected});
            }
        }
    }

    private static String code(String errorCode) {
        return "{\"error_code\":\"" + errorCode + "\"}";
    }

    private static String legacy(String error) {
        return "{\"error\":\"" + error + "\",\"error_description\":\"whatever\"}";
    }

    @Parameters(name = "{0}")
    public static List<Object[]> table() {
        List<Object[]> t = new ArrayList<>();
        // rate limiting: by status alone, or by code at any status
        rows(t, ALL, new int[]{429}, "", AuthError.RATE_LIMITED);
        rows(t, ALL, new int[]{429, 400, 500}, code("over_request_rate_limit"), AuthError.RATE_LIMITED);
        rows(t, ALL, new int[]{429, 400}, code("over_email_send_rate_limit"), AuthError.RATE_LIMITED);
        // dead refresh tokens, whichever endpoint reports them
        for (String dead : new String[]{"refresh_token_not_found", "refresh_token_already_used",
                "session_not_found", "session_expired"}) {
            rows(t, ALL, new int[]{400, 401}, code(dead), AuthError.SESSION_INVALID);
        }
        // transient conflicts keep the session
        rows(t, ALL, new int[]{409}, "", AuthError.RETRYABLE);
        rows(t, ALL, new int[]{400, 409, 500}, code("conflict"), AuthError.RETRYABLE);
        // credential problems
        rows(t, ALL, new int[]{400, 401}, code("invalid_credentials"), AuthError.BAD_CREDENTIALS);
        rows(t, ALL, new int[]{400}, code("INVALID_CREDENTIALS"), AuthError.BAD_CREDENTIALS);
        rows(t, ALL, new int[]{400}, code("email_not_confirmed"), AuthError.EMAIL_NOT_CONFIRMED);
        rows(t, ALL, new int[]{400}, "{\"error_description\":\"Email not confirmed\"}", AuthError.EMAIL_NOT_CONFIRMED);
        rows(t, ALL, new int[]{422, 400}, code("weak_password"), AuthError.WEAK_PASSWORD);
        // legacy invalid_grant: bad password on sign-in/up, dead token on refresh (client errors only)
        rows(t, GRANTS, new int[]{400, 401}, legacy("invalid_grant"), AuthError.BAD_CREDENTIALS);
        rows(t, REFRESH_ONLY, new int[]{400, 401}, legacy("invalid_grant"), AuthError.SESSION_INVALID);
        rows(t, REFRESH_ONLY, new int[]{500, 503}, legacy("invalid_grant"), AuthError.UNKNOWN);
        // account state: a refresh for a banned/deleted user can never succeed; elsewhere it is not actionable
        rows(t, REFRESH_ONLY, new int[]{400, 401, 403, 404}, code("user_banned"), AuthError.SESSION_INVALID);
        rows(t, REFRESH_ONLY, new int[]{400, 401, 403, 404}, code("user_not_found"), AuthError.SESSION_INVALID);
        rows(t, GRANTS, new int[]{400, 403}, code("user_banned"), AuthError.UNKNOWN);
        rows(t, GRANTS, new int[]{400, 404}, code("user_not_found"), AuthError.UNKNOWN);
        // input / policy rejections have no dedicated AuthError; they must never end the session
        for (String other : new String[]{"validation_failed", "email_address_invalid", "signup_disabled"}) {
            rows(t, ALL, new int[]{400, 422}, code(other), AuthError.UNKNOWN);
        }
        // unrecognised
        rows(t, ALL, new int[]{400, 401, 403, 404, 500, 502, 503}, "", AuthError.UNKNOWN);
        rows(t, ALL, new int[]{400, 500}, code("something_new"), AuthError.UNKNOWN);
        rows(t, ALL, new int[]{400}, "{not json", AuthError.UNKNOWN);
        return t;
    }

    @Test
    public void map_followsTheTable() {
        assertEquals(expected, AuthErrorMapper.map(status, AuthErrorDto.parse(body), kind.refreshGrant));
    }

    @Test
    public void isAlreadyRegistered_onlyForTheTwoDocumentedCodes() {
        assertTrue(AuthErrorMapper.isAlreadyRegistered(AuthErrorDto.parse(code("user_already_exists"))));
        assertTrue(AuthErrorMapper.isAlreadyRegistered(AuthErrorDto.parse(code("EMAIL_EXISTS"))));
        assertFalse(AuthErrorMapper.isAlreadyRegistered(AuthErrorDto.parse(code("weak_password"))));
        assertFalse(AuthErrorMapper.isAlreadyRegistered(AuthErrorDto.parse("")));
    }
}
