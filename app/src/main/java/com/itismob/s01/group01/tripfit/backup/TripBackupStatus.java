package com.itismob.s01.group01.tripfit.backup;

import java.util.Objects;

/** Immutable per-trip backup status for the settings UI (S8e). Times are epoch milliseconds, 0 = never. */
public final class TripBackupStatus {

    /** Where a trip stands. Mirrors {@link UploadOutcome} plus the queued state. */
    public enum State {
        /** Changed locally, waiting for an upload. */
        PENDING,
        /** The server holds the latest uploaded version. */
        BACKED_UP,
        /** The last attempt failed for a reason that may pass (network...): it will retry automatically. */
        FAILED_RETRY,
        /** The document exceeds the size cap until the trip shrinks. */
        TOO_LARGE,
        /** The document cannot be stored until the trip changes. */
        INVALID,
        /**
         * Will NOT retry automatically: a failure retrying will not fix, or the retry cap was
         * reached. It is queued again by the next change, launch or sign-in.
         */
        FAILED
    }

    public final State state;
    public final long lastAttemptMillis;
    public final long lastSuccessMillis;

    public TripBackupStatus(State state, long lastAttemptMillis, long lastSuccessMillis) {
        this.state = Objects.requireNonNull(state);
        this.lastAttemptMillis = lastAttemptMillis;
        this.lastSuccessMillis = lastSuccessMillis;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof TripBackupStatus)) {
            return false;
        }
        TripBackupStatus that = (TripBackupStatus) other;
        return state == that.state && lastAttemptMillis == that.lastAttemptMillis
                && lastSuccessMillis == that.lastSuccessMillis;
    }

    @Override
    public int hashCode() {
        return Objects.hash(state, lastAttemptMillis, lastSuccessMillis);
    }

    @Override
    public String toString() {
        return "TripBackupStatus{" + state + ", attempt=" + lastAttemptMillis
                + ", success=" + lastSuccessMillis + "}";
    }
}
