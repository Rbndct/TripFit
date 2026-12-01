package com.itismob.s01.group01.tripfit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import com.itismob.s01.group01.tripfit.auth.AuthError;

import org.junit.Test;

import java.util.EnumMap;
import java.util.Map;

public class LoginActivityMessageTest {

    @Test
    public void messageFor_mapsEveryAuthErrorToItsStringResource() {
        Map<AuthError, Integer> expected = new EnumMap<>(AuthError.class);
        expected.put(AuthError.BAD_CREDENTIALS, R.string.auth_error_bad_credentials);
        expected.put(AuthError.EMAIL_NOT_CONFIRMED, R.string.auth_error_email_not_confirmed);
        expected.put(AuthError.WEAK_PASSWORD, R.string.auth_error_weak_password);
        expected.put(AuthError.RATE_LIMITED, R.string.auth_error_rate_limited);
        expected.put(AuthError.OFFLINE, R.string.auth_error_offline);
        expected.put(AuthError.SESSION_INVALID, R.string.auth_error_generic);
        expected.put(AuthError.RETRYABLE, R.string.auth_error_generic);
        expected.put(AuthError.UNKNOWN, R.string.auth_error_generic);
        expected.put(AuthError.GOOGLE_REJECTED, R.string.auth_error_google_rejected);
        expected.put(AuthError.NO_GOOGLE_ACCOUNT, R.string.auth_error_no_google_account);
        expected.put(AuthError.GOOGLE_UNAVAILABLE, R.string.auth_error_google_unavailable);

        assertEquals("a new AuthError needs an explicit message decision here",
                AuthError.values().length, expected.size());
        for (AuthError error : AuthError.values()) {
            int actual = LoginActivity.messageFor(error);
            assertNotEquals(error + " has no string", 0, actual);
            assertEquals(error.name(), (int) expected.get(error), actual);
        }
    }

    @Test
    public void messageFor_nullFallsBackToGeneric() {
        assertEquals(R.string.auth_error_generic, LoginActivity.messageFor(null));
    }
}
