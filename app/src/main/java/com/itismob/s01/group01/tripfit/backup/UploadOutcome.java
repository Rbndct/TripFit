package com.itismob.s01.group01.tripfit.backup;

/**
 * What one backup attempt means for the caller (the WorkManager worker maps it to a result).
 *
 * <p>Outcome to dirty-state policy:
 * <table>
 *   <caption>Outcome policy</caption>
 *   <tr><th>Outcome</th><th>Dirty flag / queue</th></tr>
 *   <tr><td>SUCCESS</td><td>Clear the dirty flag, compare-and-clear (only if the trip did not change meanwhile).</td></tr>
 *   <tr><td>RETRYABLE</td><td>Keep dirty and back off; the worker caps the number of attempts.</td></tr>
 *   <tr><td>SIGNED_OUT</td><td>Keep dirty and pause; never clear the queue.</td></tr>
 *   <tr><td>TOO_LARGE, INVALID</td><td>Keep dirty, no retry until the trip changes; surface to the UI.</td></tr>
 *   <tr><td>PERMANENT</td><td>Keep dirty, no retry until the next change or app launch; surface to the UI.</td></tr>
 *   <tr><td>DISABLED</td><td>Keep nothing queued: backup is off, so nothing is owed.</td></tr>
 * </table>
 */
public enum UploadOutcome {
    /** The server accepted the change. */
    SUCCESS,
    /** Network, throttling, server or deploy-window trouble: try again later with backoff. */
    RETRYABLE,
    /** Retrying the same request cannot succeed until something changes. */
    PERMANENT,
    /** No session, or the signed-in user is not the one the work was prepared for. */
    SIGNED_OUT,
    /** The document exceeds the size cap until the trip shrinks. */
    TOO_LARGE,
    /** The document cannot be stored as JSON until the trip changes. */
    INVALID,
    /** The user has not enabled backup: nothing was sent. */
    DISABLED
}
