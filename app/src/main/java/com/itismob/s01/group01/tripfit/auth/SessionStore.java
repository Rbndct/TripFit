package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;

/**
 * Where the signed-in {@link Session} lives between launches. Implementations do blocking
 * Keystore and disk work: call {@link #get()} off the main thread at launch.
 */
public interface SessionStore {

    /** The saved session, or null when signed out or the stored value was unusable. Never throws. */
    @Nullable
    Session get();

    /**
     * Persists synchronously (a rotated refresh token must survive process death), so do not
     * call from the main thread.
     *
     * @throws SessionCipherException if the session cannot be encrypted; the previously stored
     *                                session is left untouched
     */
    void save(Session session);

    /** Removes the stored session synchronously; do not call from the main thread. */
    void clear();
}
