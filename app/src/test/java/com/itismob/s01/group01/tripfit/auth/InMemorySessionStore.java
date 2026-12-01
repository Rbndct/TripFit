package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;

/** Non-persistent {@link SessionStore} for tests. */
public final class InMemorySessionStore implements SessionStore {

    private Session session;

    @Nullable
    @Override
    public synchronized Session get() {
        return session;
    }

    @Override
    public synchronized void save(Session session) {
        this.session = session;
    }

    @Override
    public synchronized void clear() {
        session = null;
    }
}
