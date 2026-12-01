package com.itismob.s01.group01.tripfit.auth;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Process-wide registry for two session events: "the refresh token is dead, the user must sign in
 * again" ({@link Listener}) and "a sign-in or sign-up just saved a session" ({@link EstablishedListener}).
 * Thread-safe. A throwing listener never stops the others.
 *
 * <p><b>Threading contract:</b> listeners run synchronously on the thread that notifies, which is
 * an OkHttp worker thread, never the main thread. A listener must therefore (1) hop to the main
 * thread before touching UI or navigation, and (2) be idempotent: several in-flight requests can
 * each notice the same dead session and notify, so the callback can fire more than once for one
 * sign-out. Keep it quick: it delays the failing request. The same contract holds for
 * {@link EstablishedListener}, which runs on the auth network thread right after the session was saved.
 */
public final class SessionEvents {

    public interface Listener {
        void onSessionInvalidated();
    }

    /** A session now exists because the user signed in or up (never for a token refresh). */
    public interface EstablishedListener {
        void onSessionEstablished();
    }

    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<EstablishedListener> establishedListeners = new CopyOnWriteArrayList<>();

    /** Registering the same listener twice has no effect. */
    public void register(Listener listener) {
        listeners.addIfAbsent(listener);
    }

    public void unregister(Listener listener) {
        listeners.remove(listener);
    }

    public void notifySessionInvalidated() {
        for (Listener listener : listeners) { // iterates a snapshot: safe against concurrent changes
            try {
                listener.onSessionInvalidated();
            } catch (RuntimeException ignored) {
                // one broken listener must not hide the event from the rest
            }
        }
    }

    /** Registering the same listener twice has no effect. */
    public void registerEstablished(EstablishedListener listener) {
        establishedListeners.addIfAbsent(listener);
    }

    public void unregisterEstablished(EstablishedListener listener) {
        establishedListeners.remove(listener);
    }

    /** Called by {@code AuthRepository} after a sign-in or sign-up with a session was saved. */
    public void notifySessionEstablished() {
        for (EstablishedListener listener : establishedListeners) {
            try {
                listener.onSessionEstablished();
            } catch (RuntimeException ignored) {
                // one broken listener must not hide the event from the rest
            }
        }
    }
}
