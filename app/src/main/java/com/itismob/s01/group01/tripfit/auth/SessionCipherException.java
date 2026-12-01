package com.itismob.s01.group01.tripfit.auth;

/**
 * Unchecked failure from a {@link SessionCipher}. A <em>permanent</em> failure means the stored
 * data can never be decrypted (bad tag, key gone or invalidated, truncated data) and may be
 * discarded. Anything else may be transient (provider hiccup) and the data must be kept.
 */
public class SessionCipherException extends RuntimeException {

    private final boolean permanent;

    /** Non-permanent failure without a cause. */
    public SessionCipherException(String message) {
        this(message, null, false);
    }

    /** Non-permanent failure. */
    public SessionCipherException(String message, Throwable cause) {
        this(message, cause, false);
    }

    private SessionCipherException(String message, Throwable cause, boolean permanent) {
        super(message, cause);
        this.permanent = permanent;
    }

    /** A failure after which the stored data is known to be unrecoverable. */
    public static SessionCipherException permanent(String message, Throwable cause) {
        return new SessionCipherException(message, cause, true);
    }

    public boolean isPermanent() {
        return permanent;
    }
}
