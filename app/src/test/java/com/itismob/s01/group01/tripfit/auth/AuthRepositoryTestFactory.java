package com.itismob.s01.group01.tripfit.auth;

import java.util.function.LongSupplier;

/** Public door to the package-private test constructor, for tests that live in other packages. */
public final class AuthRepositoryTestFactory {

    private AuthRepositoryTestFactory() {
    }

    /** Synchronous executors, a fixed clock, local cleartext allowed (MockWebServer). */
    public static AuthRepository forServer(String url, String key, SessionStore store, LongSupplier clockMs) {
        return AuthTestSupport.repoWith(url, key, store, clockMs, Runnable::run, Runnable::run);
    }
}
