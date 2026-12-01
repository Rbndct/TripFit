package com.itismob.s01.group01.tripfit.data.remote;

import androidx.annotation.Nullable;

/**
 * The one place that decides what a configured Supabase key may do, shared by every client that
 * sends it ({@link SupabaseHttp} and the auth repository) so the rules cannot drift apart.
 *
 * <ul>
 *   <li>A blank key or a secret key ({@code sb_secret_}) is unusable and is never sent.</li>
 *   <li>A publishable key ({@code sb_publishable_}) goes in {@code apikey} only: it is not a JWT.</li>
 *   <li>A legacy anon key is a JWT, so it is also the anon bearer.</li>
 * </ul>
 */
public final class SupabaseKey {

    private static final String PUBLISHABLE_PREFIX = "sb_publishable_";
    /** Service-role style keys bypass row security; they must never ship in an app. */
    private static final String SECRET_PREFIX = "sb_secret_";
    private static final String BEARER = "Bearer ";

    private SupabaseKey() {
    }

    /** Trimmed key, or "" when blank or a secret key. */
    public static String usable(@Nullable String apiKey) {
        String key = apiKey == null ? "" : apiKey.trim();
        return key.startsWith(SECRET_PREFIX) ? "" : key;
    }

    /** True for a usable key that is a legacy JWT (anything usable that is not a publishable key). */
    public static boolean isLegacy(@Nullable String apiKey) {
        String key = usable(apiKey);
        return !key.isEmpty() && !key.startsWith(PUBLISHABLE_PREFIX);
    }

    /** {@code "Bearer <key>"} for a legacy key, else null: a publishable key is never a bearer. */
    @Nullable
    public static String anonBearer(@Nullable String apiKey) {
        return isLegacy(apiKey) ? BEARER + usable(apiKey) : null;
    }
}
