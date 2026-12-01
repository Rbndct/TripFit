package com.itismob.s01.group01.tripfit.data.remote;

import com.itismob.s01.group01.tripfit.auth.SessionEvents;
import com.itismob.s01.group01.tripfit.auth.TokenRefresher;

import java.util.function.LongSupplier;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.logging.HttpLoggingInterceptor;

/** Public door to the package-private production client chain, for tests in other packages. */
public final class SupabaseHttpTestSupport {

    private SupabaseHttpTestSupport() {
    }

    /** The real interceptor + authenticator chain, with debug logging going to {@code logger}. */
    public static OkHttpClient userOrAnonFor(HttpUrl base, String key, TokenRefresher refresher,
                                             SessionEvents events,
                                             HttpLoggingInterceptor.Logger logger,
                                             LongSupplier clockMs) {
        return SupabaseHttp.userOrAnonFor(base, key, refresher, events, true, logger, clockMs);
    }
}
