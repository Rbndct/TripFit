package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertNull;

import org.junit.Test;

public class TokenRefresherTest {

    @Test
    public void signedOutRefresherHasNoSessionAndInvalidRefresh() {
        assertNull(TokenRefresher.SIGNED_OUT.currentSession());
        AuthTestSupport.assertFailure(AuthError.SESSION_INVALID, TokenRefresher.SIGNED_OUT.refreshBlocking("x"));
    }
}
