package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;

/**
 * Decides where a cold start goes. Offline-first (ADR-001): a stored session means Home, even when
 * its access token has expired, because the refresh token can renew it later and an expired access
 * token must never block the app. Anything unreadable means Login. Never throws.
 *
 * <p><b>Threading:</b> {@link SessionStore#get()} does blocking Keystore and disk work, so
 * {@link #route(SessionStore)} must run off the main thread.
 */
public final class LaunchRouter {

    public enum Destination { HOME, LOGIN }

    private LaunchRouter() {
    }

    /** Call off the main thread. A null store, a missing session or a failing read all mean LOGIN. */
    public static Destination route(@Nullable SessionStore store) {
        if (store == null) {
            return Destination.LOGIN;
        }
        try {
            return store.get() != null ? Destination.HOME : Destination.LOGIN;
        } catch (RuntimeException e) {
            return Destination.LOGIN; // unreadable store: ask the user to sign in again
        }
    }
}
