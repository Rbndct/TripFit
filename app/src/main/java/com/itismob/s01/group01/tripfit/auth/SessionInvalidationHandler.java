package com.itismob.s01.group01.tripfit.auth;

/**
 * Turns the (possibly repeated, possibly concurrent) "session is dead" events into a single
 * navigation to Login. Pure and thread-safe; the supplied action must hop to the main thread itself.
 *
 * <p><b>Armed state.</b> Further events are ignored while disarmed. {@link #disarm()} is called
 * when the user signs out deliberately (before the sign-out starts), so a refresh that dies later
 * never shows "session expired". {@link #onSessionEstablished()} re-arms; the app subscribes it to
 * {@link SessionEvents#registerEstablished}, so it happens where a session is really established
 * (sign-in or sign-up), not from the UI. A failed sign-out also re-arms: the session still exists.
 *
 * <p><b>Pending flag.</b> Starting an activity from the Application is blocked on API 29+ while no
 * activity is visible, so the navigation may silently not happen. Every accepted event therefore
 * also records "session expired" (before running the navigation). A screen consumes it once in
 * {@code onStart} and routes to Login itself; Login clears it when it shows up. In-memory only: a
 * process death loses it, and then launch routing sends the user to Login anyway because the
 * dead session was cleared from the store.
 */
public final class SessionInvalidationHandler
        implements SessionEvents.Listener, SessionEvents.EstablishedListener {

    private final Runnable navigateToLogin;
    private boolean armed = true;
    private boolean pendingSessionExpired;

    public SessionInvalidationHandler(Runnable navigateToLogin) {
        this.navigateToLogin = navigateToLogin;
    }

    @Override
    public void onSessionInvalidated() {
        synchronized (this) {
            if (!armed) {
                return;
            }
            armed = false;
            pendingSessionExpired = true;
        }
        try {
            navigateToLogin.run();
        } catch (RuntimeException ignored) {
            // SessionEvents must keep notifying other listeners; the pending flag keeps the event
        }
    }

    /** The user is signing out on purpose: ignore dead-session events until a session is established. */
    public synchronized void disarm() {
        armed = false;
        pendingSessionExpired = false;
    }

    /** A session was saved (sign-in/sign-up) or kept (failed sign-out): the next dead-session event counts. */
    @Override
    public synchronized void onSessionEstablished() {
        armed = true;
        pendingSessionExpired = false;
    }

    /** True once per recorded event; the caller must then route to Login with "session expired". */
    public synchronized boolean consumePendingSessionExpired() {
        boolean pending = pendingSessionExpired;
        pendingSessionExpired = false;
        return pending;
    }

    /** Non-consuming read, for tests. */
    synchronized boolean peekPendingSessionExpired() {
        return pendingSessionExpired;
    }

    /** Login is showing, so the navigation happened: drop the flag without re-arming. */
    public synchronized void clearPendingSessionExpired() {
        pendingSessionExpired = false;
    }
}
