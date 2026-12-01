package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;

import java.util.function.Consumer;

/**
 * A {@link SessionStore} over an {@link InMemorySessionStore} with test hooks: a callback before each
 * save, and switchable failures for get/clear. Safe to use from several threads.
 */
final class HookedSessionStore implements SessionStore {

    private final InMemorySessionStore inner = new InMemorySessionStore();
    private final Consumer<Session> onSave;
    private volatile int clearFailuresLeft;
    private volatile boolean getThrows;
    private volatile int clearCalls;

    HookedSessionStore(Consumer<Session> onSave) {
        this.onSave = onSave;
    }

    static HookedSessionStore plain() {
        return new HookedSessionStore(session -> { });
    }

    /** Seeds without firing the save hook. */
    void seed(Session session) {
        inner.save(session);
    }

    void failNextClears(int count) {
        clearFailuresLeft = count;
    }

    void failGet() {
        getThrows = true;
    }

    int clearCalls() {
        return clearCalls;
    }

    @Nullable
    @Override
    public Session get() {
        if (getThrows) {
            throw new IllegalStateException("get failed");
        }
        return inner.get();
    }

    @Override
    public void save(Session session) {
        onSave.accept(session);
        inner.save(session);
    }

    @Override
    public void clear() {
        clearCalls++;
        if (clearFailuresLeft > 0) {
            clearFailuresLeft--;
            throw new IllegalStateException("clear failed");
        }
        inner.clear();
    }
}
