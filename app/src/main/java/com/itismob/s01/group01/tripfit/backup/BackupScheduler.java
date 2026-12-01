package com.itismob.s01.group01.tripfit.backup;

/**
 * Queues the debounced upload as unique work per (user, trip); every call must be idempotent.
 *
 * <p>The worker must read {@link BackupStateStore#pending(String)} BEFORE it builds the snapshot
 * it uploads, and clear with that earlier revision (see {@link BackupStateStore}). The scheduler
 * itself carries no revision: the dirty record is the source of truth, not the job.
 */
public interface BackupScheduler {

    /**
     * Edit-time scheduling: replaces any queued or running job of the trip, which restarts the
     * debounce delay.
     */
    void schedule(String userId, String tripId);

    /**
     * Scheduling from INSIDE the running job of the same trip (a newer edit landed during the
     * upload): the new job must wait for the running one instead of cancelling it.
     */
    void scheduleFollowUp(String userId, String tripId);

    /** Cancels every queued or running job of the user. */
    void cancelAll(String userId);

    /**
     * Cancels every backup job of every user (the app has no other background jobs). A safety net
     * on sign-out and sign-in, so a corrupted queue state can never leave a job behind.
     */
    void cancelEverything();
}
