package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;

import java.util.function.Supplier;

/**
 * Resolves the real refresher on first use, so building the HTTP client at launch touches no disk.
 * The result is cached in a volatile field, so later calls take no lock. The supplier must be
 * idempotent (it may run more than once if threads race on the very first use).
 */
public final class LazyTokenRefresher implements TokenRefresher {

    private final Supplier<? extends TokenRefresher> supplier;
    private volatile TokenRefresher delegate;

    public LazyTokenRefresher(Supplier<? extends TokenRefresher> supplier) {
        this.supplier = supplier;
    }

    private TokenRefresher delegate() {
        TokenRefresher resolved = delegate;
        if (resolved == null) {
            resolved = supplier.get();
            delegate = resolved;
        }
        return resolved;
    }

    @Nullable
    @Override
    public Session currentSession() {
        return delegate().currentSession();
    }

    @Override
    public AuthResult<Session> refreshBlocking(@Nullable String staleAccessToken) {
        return delegate().refreshBlocking(staleAccessToken);
    }
}
