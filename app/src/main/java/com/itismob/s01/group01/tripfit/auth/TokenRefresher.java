package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;

/**
 * What the HTTP layer needs from {@link AuthRepository}: the current session and a single-flight
 * refresh. A seam so the OkHttp interceptor and authenticator are tested without a real repository.
 * Both methods block on disk and network: never call them from the main thread.
 */
public interface TokenRefresher {

    /** A refresher for a signed-out app: no session, and any refresh is a dead session. */
    TokenRefresher SIGNED_OUT = new TokenRefresher() {
        @Nullable
        @Override
        public Session currentSession() {
            return null;
        }

        @Override
        public AuthResult<Session> refreshBlocking(@Nullable String staleAccessToken) {
            return AuthResult.failure(AuthError.SESSION_INVALID);
        }
    };

    /** The stored session, or null when signed out. */
    @Nullable
    Session currentSession();

    /**
     * Refreshes the session, or adopts one another caller already refreshed.
     *
     * @param staleAccessToken the access token that was rejected or is about to expire, or null
     */
    AuthResult<Session> refreshBlocking(@Nullable String staleAccessToken);
}
