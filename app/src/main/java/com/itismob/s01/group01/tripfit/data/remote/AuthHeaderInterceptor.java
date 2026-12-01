package com.itismob.s01.group01.tripfit.data.remote;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.auth.AuthError;
import com.itismob.s01.group01.tripfit.auth.AuthResult;
import com.itismob.s01.group01.tripfit.auth.Session;
import com.itismob.s01.group01.tripfit.auth.SessionEvents;
import com.itismob.s01.group01.tripfit.auth.TokenRefresher;

import java.io.IOException;
import java.util.function.LongSupplier;

import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Adds Supabase credentials to requests for the configured Supabase host, and only that host.
 *
 * <ul>
 *   <li>{@code apikey} is always sent.</li>
 *   <li>Signed in: {@code Authorization: Bearer <user access token>}, refreshed first when it is
 *       within 60 s of expiry. A failed refresh never throws: the request goes out with whatever
 *       session is current, and the Authenticator handles a 401. Only a dead refresh token
 *       ({@code SESSION_INVALID}) is reported, through {@link DeadSessionReporter}.</li>
 *   <li>After an offline, retryable or unknown proactive failure no further proactive refresh is
 *       tried for {@value #PROACTIVE_BACKOFF_MS} ms, so a flaky network does not add a refresh
 *       round trip to every call. The 401 path is unaffected.</li>
 *   <li>Signed out: a legacy (JWT) anon key is also the bearer; a publishable key is not a JWT,
 *       so no Authorization header at all.</li>
 *   <li>{@code /auth/v1/} always gets the anon behavior: a user token never goes to Auth endpoints.</li>
 *   <li>A request tagged with {@link UserScope} gets the user token only while that user is the
 *       signed-in one; otherwise it fails with {@link SessionChangedException} and no credential
 *       is attached.</li>
 * </ul>
 * Secret keys ({@code sb_secret_}) are never sent. Nothing here logs a header value.
 */
final class AuthHeaderInterceptor implements Interceptor {

    /** How long proactive refreshes are skipped after one failed without a verdict on the session. */
    static final long PROACTIVE_BACKOFF_MS = 20_000L;

    private final HttpUrl supabaseBase;
    private final String apiKey;
    private final String anonAuthorization;
    private final TokenRefresher refresher;
    private final SessionEvents events;
    private final LongSupplier clockMs;
    /** Clock time (ms) before which proactive refresh is skipped; 0 when not backing off. */
    private volatile long proactiveRetryAtMs;

    AuthHeaderInterceptor(HttpUrl supabaseBase, @Nullable String apiKey, TokenRefresher refresher,
                          SessionEvents events, LongSupplier clockMs) {
        this.supabaseBase = supabaseBase;
        this.apiKey = SupabaseKey.usable(apiKey);
        this.anonAuthorization = SupabaseKey.anonBearer(this.apiKey);
        this.refresher = refresher;
        this.events = events;
        this.clockMs = clockMs;
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
        Request request = chain.request();
        if (!SupabaseHttp.isSupabaseHost(supabaseBase, request.url())) {
            return chain.proceed(request);
        }
        Request.Builder builder = request.newBuilder().removeHeader("apikey").removeHeader("Authorization");
        if (!apiKey.isEmpty()) {
            builder.header("apikey", apiKey);
        }
        String authorization = SupabaseHttp.isAuthEndpoint(request.url())
                ? anonAuthorization
                : authorizationFor(request.tag(UserScope.class));
        if (authorization != null) {
            builder.header("Authorization", authorization);
        }
        return chain.proceed(builder.build());
    }

    /** The user's bearer when signed in, else the anon bearer (null for a publishable key). */
    @Nullable
    private String authorizationFor(@Nullable UserScope scope) throws SessionChangedException {
        Session session = readSession();
        requireScope(scope, session);
        long nowMs = clockMs.getAsLong();
        if (session != null && session.needsRefresh(nowMs / 1000L) && nowMs >= proactiveRetryAtMs) {
            session = refreshOrKeep(session, nowMs);
            requireScope(scope, session); // the account may have changed while the refresh ran
        }
        return session != null ? "Bearer " + session.accessToken : anonAuthorization;
    }

    private static void requireScope(@Nullable UserScope scope, @Nullable Session session)
            throws SessionChangedException {
        if (scope != null && (session == null || !scope.userId.equals(session.userId))) {
            throw new SessionChangedException("The signed-in user changed; request not sent");
        }
    }

    /** One proactive attempt. Any failure falls back to whatever session is stored now. */
    @Nullable
    private Session refreshOrKeep(Session stale, long nowMs) {
        try {
            AuthResult<Session> result = refresher.refreshBlocking(stale.accessToken);
            if (result.isSuccess() && result.getData() != null) {
                proactiveRetryAtMs = 0L;
                return result.getData();
            }
            if (isDeadSession(result)) {
                DeadSessionReporter.reportIfDead(result, stale.accessToken, stale.refreshToken, refresher, events);
            } else {
                proactiveRetryAtMs = nowMs + PROACTIVE_BACKOFF_MS;
            }
        } catch (RuntimeException e) {
            proactiveRetryAtMs = nowMs + PROACTIVE_BACKOFF_MS; // never fail a request because the refresh failed
        }
        return readSession();
    }

    private static boolean isDeadSession(AuthResult<Session> result) {
        return result.getFailure() != null && result.getFailure().getError() == AuthError.SESSION_INVALID;
    }

    @Nullable
    private Session readSession() {
        try {
            return refresher.currentSession();
        } catch (RuntimeException e) {
            return null; // an unreadable store behaves as signed out for this request
        }
    }
}
