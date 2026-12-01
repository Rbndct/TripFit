package com.itismob.s01.group01.tripfit.data.remote;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.BuildConfig;
import com.itismob.s01.group01.tripfit.auth.SessionEvents;
import com.itismob.s01.group01.tripfit.auth.TokenRefresher;

import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.logging.HttpLoggingInterceptor;

/**
 * Factory for the OkHttp clients that talk to Supabase.
 *
 * <ul>
 *   <li>{@link #userOrAnon}: signed-in users send their own token and get a refresh-and-retry on
 *       401; signed-out callers send the anon key. For PostgREST (catalog now, backup later).</li>
 *   <li>{@link #anonOnly}: always the anon key. For the ORS edge function.</li>
 * </ul>
 * Key rules live in {@link SupabaseKey}. {@code userOrAnon} attaches credentials only when the
 * configured project URL is https.
 * Logging is {@code BASIC} in debug and {@code NONE} in release, with {@code Authorization} and
 * {@code apikey} redacted. Never raise it to HEADERS or BODY: auth bodies hold passwords and tokens.
 */
public final class SupabaseHttp {

    private static final String AUTH_PATH = "/auth/v1";
    private static final int TIMEOUT_SEC = 15;
    private static final int CALL_TIMEOUT_SEC = 30;
    private static final int ORS_CALL_TIMEOUT_SEC = 20;

    private SupabaseHttp() {
    }

    /** User token when signed in, anon key otherwise; refreshes once on 401. */
    public static OkHttpClient userOrAnon(@Nullable String supabaseUrl, @Nullable String apiKey,
                                          TokenRefresher refresher, SessionEvents events) {
        return userOrAnon(supabaseUrl, apiKey, refresher, events, BuildConfig.DEBUG,
                HttpLoggingInterceptor.Logger.DEFAULT, System::currentTimeMillis);
    }

    /** Test seam: debug flag, log sink and clock (ms) injected. */
    static OkHttpClient userOrAnon(@Nullable String supabaseUrl, @Nullable String apiKey,
                                   TokenRefresher refresher, SessionEvents events, boolean debug,
                                   HttpLoggingInterceptor.Logger logger, LongSupplier clockMs) {
        return userOrAnonFor(resolveBase(supabaseUrl), apiKey, refresher, events, debug, logger, clockMs);
    }

    /**
     * The configured project URL if it is https, else a placeholder no real host matches, so a
     * missing, malformed or cleartext URL means credentials are never attached anywhere.
     */
    public static HttpUrl resolveBase(@Nullable String supabaseUrl) {
        HttpUrl base = supabaseUrl == null ? null : HttpUrl.parse(supabaseUrl.trim());
        return base != null && base.isHttps() ? base : HttpUrl.get("https://invalid.invalid/");
    }

    /**
     * Builds the client for an already vetted base URL. Production reaches it only through
     * {@link #resolveBase}; tests call it directly to talk to a plain-http MockWebServer.
     */
    static OkHttpClient userOrAnonFor(HttpUrl safeBase, @Nullable String apiKey,
                                      TokenRefresher refresher, SessionEvents events, boolean debug,
                                      HttpLoggingInterceptor.Logger logger, LongSupplier clockMs) {
        HttpLoggingInterceptor logging = new HttpLoggingInterceptor(logger);
        logging.redactHeader("Authorization");
        logging.redactHeader("apikey");
        logging.setLevel(debug ? HttpLoggingInterceptor.Level.BASIC : HttpLoggingInterceptor.Level.NONE);
        return new OkHttpClient.Builder()
                .connectTimeout(TIMEOUT_SEC, TimeUnit.SECONDS)
                .readTimeout(TIMEOUT_SEC, TimeUnit.SECONDS)
                .callTimeout(CALL_TIMEOUT_SEC, TimeUnit.SECONDS) // bounds proactive refresh + request + 401 refresh + retry
                .followRedirects(false)       // credentials must not be replayed to another target
                .followSslRedirects(false)
                .addInterceptor(new AuthHeaderInterceptor(safeBase, apiKey, refresher, events, clockMs))
                .authenticator(new TokenAuthenticator(safeBase, apiKey, refresher, events))
                .addInterceptor(logging)      // after the header interceptor, so it sees (redacted) final headers
                .build();
    }

    /**
     * The anon key as {@code apikey} on every request, plus the same key as bearer when it is a
     * legacy JWT; no session, no refresh, no logging. Follows {@link SupabaseKey}: a blank or
     * secret key sends nothing, and a publishable key is never a bearer.
     */
    public static OkHttpClient anonOnly(@Nullable String apiKey) {
        String key = SupabaseKey.usable(apiKey);
        String bearer = SupabaseKey.anonBearer(apiKey);
        return new OkHttpClient.Builder()
                .connectTimeout(TIMEOUT_SEC, TimeUnit.SECONDS)
                .readTimeout(TIMEOUT_SEC, TimeUnit.SECONDS)
                .callTimeout(ORS_CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
                .followRedirects(false)       // the key must not be replayed to another target
                .followSslRedirects(false)
                .addInterceptor(chain -> {
                    Request.Builder builder = chain.request().newBuilder()
                            .removeHeader("apikey").removeHeader("Authorization");
                    if (!key.isEmpty()) {
                        builder.header("apikey", key);
                    }
                    if (bearer != null) {
                        builder.header("Authorization", bearer);
                    }
                    return chain.proceed(builder.build());
                })
                .build();
    }

    // ---- shared rules for the interceptor and authenticator ----

    /** Same scheme, host and port as the configured project; the only place credentials may go. */
    static boolean isSupabaseHost(HttpUrl base, HttpUrl url) {
        return base.scheme().equals(url.scheme())
                && base.host().equalsIgnoreCase(url.host())
                && base.port() == url.port();
    }

    /** Auth endpoints never receive a user token. (HttpUrl has already resolved dot segments.) */
    static boolean isAuthEndpoint(HttpUrl url) {
        String path = url.encodedPath();
        return path.equals(AUTH_PATH) || path.startsWith(AUTH_PATH + "/");
    }
}
