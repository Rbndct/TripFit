package com.itismob.s01.group01.tripfit.backup;

/** What one backup run means for the WorkManager worker. */
public enum WorkOutcome {
    /** The change was uploaded (or nothing was owed any more). */
    SUCCESS,
    /** A transient fault: run again with backoff (only returned while within the attempt cap). */
    RETRY,
    /** Stop: retrying cannot help until the trip changes, or the attempt cap was reached. */
    FAILURE,
    /** Nothing was sent on purpose (signed out, wrong user, backup off, trip gone, nothing pending). */
    SKIP
}
