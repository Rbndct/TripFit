package com.itismob.s01.group01.tripfit.data.remote;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.auth.AuthResult;
import com.itismob.s01.group01.tripfit.auth.Session;
import com.itismob.s01.group01.tripfit.auth.SessionEvents;
import com.itismob.s01.group01.tripfit.auth.TokenRefresher;

import java.io.IOException;

import okhttp3.Authenticator;
import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.Route;

/**
 * Refreshes the session on a 401 and retries the request once with the new access token.
 *
 * <p>Single-flight comes from {@link TokenRefresher#refreshBlocking(String)}: it is handed the
 * token this request used, so a caller that lost the race adopts the already-rotated session
 * without spending the refresh token again.
 *
 * <p>Only a dead refresh token ({@code SESSION_INVALID}) fires
 * {@link SessionEvents#notifySessionInvalidated()}, decided by {@link DeadSessionReporter} (which
 * ignores a death that belongs to a user who has since been replaced). Offline, retryable and
 * unknown failures leave the session alone and let the 401 through. A request tagged with
 * {@link UserScope} is retried only when the refreshed session belongs to that user. Never retries Auth endpoints, anon requests, other
 * hosts, or a request that was already retried.
 */
final class TokenAuthenticator implements Authenticator {

    private static final String BEARER = "Bearer ";

    private final HttpUrl supabaseBase;
    private final String apiKey;
    private final TokenRefresher refresher;
    private final SessionEvents events;

    TokenAuthenticator(HttpUrl supabaseBase, @Nullable String apiKey, TokenRefresher refresher,
                       SessionEvents events) {
        this.supabaseBase = supabaseBase;
        this.apiKey = SupabaseKey.usable(apiKey);
        this.refresher = refresher;
        this.events = events;
    }

    @Nullable
    @Override
    public Request authenticate(@Nullable Route route, Response response) throws IOException {
        Request failed = response.request();
        if (response.code() != 401
                || !SupabaseHttp.isSupabaseHost(supabaseBase, failed.url())
                || SupabaseHttp.isAuthEndpoint(failed.url())
                || alreadyRetried(response)) {
            return null;
        }
        String usedToken = userTokenOf(failed);
        if (usedToken == null) {
            return null; // anon call: there is no user session to refresh
        }
        try {
            return retryWithRefreshedToken(failed, usedToken);
        } catch (RuntimeException e) {
            return null; // never turn a 401 into a crash
        }
    }

    @Nullable
    private Request retryWithRefreshedToken(Request failed, String usedToken) {
        Session before = refresher.currentSession();
        if (before == null) {
            return null; // already signed out
        }
        UserScope scope = failed.tag(UserScope.class);
        if (scope != null && !scope.userId.equals(before.userId)) {
            return null; // another user is signed in now: do not spend their refresh token on this call
        }
        AuthResult<Session> result = refresher.refreshBlocking(usedToken);
        if (result.isSuccess() && result.getData() != null) {
            Session refreshed = result.getData();
            if (scope != null && !scope.userId.equals(refreshed.userId)) {
                return null; // never replay one user's request with another user's token
            }
            if (refreshed.accessToken.equals(usedToken)) {
                return null; // retrying with the rejected token cannot help
            }
            return failed.newBuilder().header("Authorization", BEARER + refreshed.accessToken).build();
        }
        DeadSessionReporter.reportIfDead(result, usedToken, before.refreshToken, refresher, events);
        return null; // offline, retryable, unknown: keep the session, surface the 401
    }

    /** The bearer token of a user request, or null for anon / missing / non-bearer Authorization. */
    @Nullable
    private String userTokenOf(Request request) {
        String header = request.header("Authorization");
        if (header == null || !header.startsWith(BEARER)) {
            return null;
        }
        String token = header.substring(BEARER.length()).trim();
        return token.isEmpty() || token.equals(apiKey) ? null : token;
    }

    private static boolean alreadyRetried(Response response) {
        for (Response prior = response.priorResponse(); prior != null; prior = prior.priorResponse()) {
            if (prior.code() == 401) {
                return true;
            }
        }
        return false;
    }
}
