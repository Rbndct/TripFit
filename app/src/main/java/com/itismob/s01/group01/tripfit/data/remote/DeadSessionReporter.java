package com.itismob.s01.group01.tripfit.data.remote;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.auth.AuthError;
import com.itismob.s01.group01.tripfit.auth.AuthResult;
import com.itismob.s01.group01.tripfit.auth.Session;
import com.itismob.s01.group01.tripfit.auth.SessionEvents;
import com.itismob.s01.group01.tripfit.auth.TokenRefresher;

/**
 * The single rule for "is this really a dead session, so the user must sign in again", shared by
 * {@link AuthHeaderInterceptor} (proactive refresh) and {@link TokenAuthenticator} (401 refresh).
 *
 * <p>A {@link AuthError#SESSION_INVALID} only counts for the session the refresh was made for.
 * The refresh runs unlocked on a worker thread, so by the time it fails the user may have signed
 * out and another account may have signed in; telling that account to log in again would be wrong.
 * Notify only when the store is now empty, or still holds the very tokens this call used.
 */
final class DeadSessionReporter {

    private DeadSessionReporter() {
    }

    /**
     * Fires {@link SessionEvents#notifySessionInvalidated()} when {@code result} is a dead
     * session for the session identified by the tokens this call used.
     *
     * @param usedAccessToken  the access token the refresh was asked to replace
     * @param usedRefreshToken the refresh token of the session read just before, or null if unknown
     */
    static void reportIfDead(@Nullable AuthResult<Session> result, String usedAccessToken,
                             @Nullable String usedRefreshToken, TokenRefresher refresher,
                             SessionEvents events) {
        if (result == null || result.isSuccess() || result.getFailure() == null
                || result.getFailure().getError() != AuthError.SESSION_INVALID) {
            return;
        }
        if (stillTheSameSessionOrNone(usedAccessToken, usedRefreshToken, refresher)) {
            events.notifySessionInvalidated();
        }
    }

    private static boolean stillTheSameSessionOrNone(String usedAccessToken, @Nullable String usedRefreshToken,
                                                     TokenRefresher refresher) {
        Session now;
        try {
            now = refresher.currentSession();
        } catch (RuntimeException e) {
            return false; // cannot tell whose session this is: do not sign anyone out
        }
        return now == null
                || now.accessToken.equals(usedAccessToken)
                || (usedRefreshToken != null && now.refreshToken.equals(usedRefreshToken));
    }
}
