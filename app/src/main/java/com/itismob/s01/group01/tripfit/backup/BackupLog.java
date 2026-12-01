package com.itismob.s01.group01.tripfit.backup;

/**
 * Where backup code reports a swallowed fault. Backup must never crash the app or fail a local
 * write, so faults are caught and passed here instead. The seam exists so no caller needs
 * {@code android.util.Log}, and so no one is tempted to log trip data: implementations must record
 * only {@link #describe(Throwable)}, never the message, a trip id or any user content.
 */
public interface BackupLog {

    /** Discards everything. */
    BackupLog NONE = (tag, error) -> { };

    /** Must not throw. {@code tag} names the reporting component, never data. */
    void warn(String tag, Throwable error);

    /** The only description that is safe to log: the exception's simple class name. */
    static String describe(Throwable error) {
        return error == null ? "null" : error.getClass().getSimpleName();
    }
}
