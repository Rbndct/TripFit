package com.itismob.s01.group01.tripfit.data.remote;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.auth.AuthError;
import com.itismob.s01.group01.tripfit.auth.AuthResult;
import com.itismob.s01.group01.tripfit.auth.Session;
import com.itismob.s01.group01.tripfit.auth.TokenRefresher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Scriptable {@link TokenRefresher}: counts refreshes and, like the real store, adopts a refreshed session. */
class FakeTokenRefresher implements TokenRefresher {

    static final long NOW_MS = 1_000_000_000_000L;
    static final long NOW_SEC = NOW_MS / 1000L;

    volatile Session session;
    volatile AuthResult<Session> refreshResult = AuthResult.failure(AuthError.UNKNOWN);
    volatile RuntimeException throwOnRefresh;
    final AtomicInteger refreshCalls = new AtomicInteger();
    final List<String> staleTokens = Collections.synchronizedList(new ArrayList<>());

    static Session session(String access, long expiresAtSec) {
        return new Session(access, access + "-refresh", expiresAtSec, "user-1", "traveler@example.test");
    }

    static Session validSession(String access) {
        return session(access, NOW_SEC + 3600);
    }

    FakeTokenRefresher signedInAs(String access) {
        this.session = validSession(access);
        return this;
    }

    FakeTokenRefresher refreshSucceedsWith(String access) {
        this.refreshResult = AuthResult.success(validSession(access));
        return this;
    }

    FakeTokenRefresher refreshFailsWith(AuthError error) {
        this.refreshResult = AuthResult.failure(error);
        return this;
    }

    @Nullable
    @Override
    public Session currentSession() {
        return session;
    }

    @Override
    public AuthResult<Session> refreshBlocking(@Nullable String staleAccessToken) {
        refreshCalls.incrementAndGet();
        staleTokens.add(staleAccessToken);
        if (throwOnRefresh != null) {
            throw throwOnRefresh;
        }
        AuthResult<Session> result = refreshResult;
        if (result.isSuccess()) {
            session = result.getData();
        }
        return result;
    }
}
