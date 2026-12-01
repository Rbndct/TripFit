package com.itismob.s01.group01.tripfit.backup;

import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * One backup run for one (user, trip), as plain synchronous logic. The WorkManager worker only
 * maps the {@link Result} to a work result.
 *
 * <p>Order of a run, and why:
 * <ol>
 *   <li>consent, session user and trip owner must all equal the job's user (the user captured when
 *       the work was queued, never "whoever is signed in now");</li>
 *   <li>read the pending revision BEFORE building the snapshot, so an edit made meanwhile keeps a
 *       higher revision than the uploaded content and survives the clear;</li>
 *   <li>build the snapshot from current local state;</li>
 *   <li>repeat the consent, session and owner checks right before the upload call;</li>
 *   <li>upload, then apply the {@link UploadOutcome} policy (see its Javadoc).</li>
 * </ol>
 * A run whose worker was stopped (cancelled, replaced by a newer edit, or cancelled by sign-out)
 * sends nothing if it is stopped before the upload, and after the upload writes no status, clears
 * nothing and never asks for a follow-up: whatever stopped it owns the next step. The attempt cap
 * lives here and nowhere else: the worker only maps {@link WorkOutcome#RETRY} to a retry.
 * A fault in any collaborator is reported to the {@link BackupLog} as a fixed, content-free
 * exception and treated as retryable within the attempt cap.
 */
public final class BackupUploader {

    /** Attempts (runs) allowed before a retryable failure stops being retried. */
    public static final int DEFAULT_MAX_ATTEMPTS = 6;

    private static final String TAG = "BackupUploader";

    /** The network call; {@code TripBackupRepository::uploadNow} in the app. */
    public interface Upload {
        UploadOutcome upload(String userId, TripSnapshot snapshot);
    }

    /** Reported to the log instead of the real fault: the original message can echo trip content. */
    static final class RunFaultException extends RuntimeException {
        RunFaultException() {
            super("backup run failed");
        }
    }

    /** The result of the guard checks shared by the start of a run and the moment before upload. */
    enum Gate {
        OK,
        /** The user has not enabled backup. */
        DISABLED,
        /** No session, or the session belongs to someone else than the job's user. */
        SIGNED_OUT,
        /** The trip's local owner is not the job's user (or is unknown). */
        NOT_OWNER
    }

    /** Outcome of a run and whether the caller should queue another one. */
    public static final class Result {
        private final WorkOutcome outcome;
        private final boolean reschedule;

        Result(WorkOutcome outcome, boolean reschedule) {
            this.outcome = outcome;
            this.reschedule = reschedule;
        }

        public WorkOutcome outcome() {
            return outcome;
        }

        /** True when a newer edit landed during the upload and still needs its own upload. */
        public boolean reschedule() {
            return reschedule;
        }

        @Override
        public String toString() {
            return "Result{" + outcome + ", reschedule=" + reschedule + "}";
        }
    }

    private final Supplier<String> sessionUser;
    private final TripOwnershipCheck.OwnerLookup owners;
    private final BackupSettings settings;
    private final BackupStateStore state;
    private final BackupStatusStore status;
    private final BackupSnapshotSource source;
    private final Upload upload;
    private final LongSupplier clock;
    private final BackupLog log;
    private final int maxAttempts;

    public BackupUploader(Supplier<String> sessionUser, TripOwnershipCheck.OwnerLookup owners,
                          BackupSettings settings, BackupStateStore state, BackupStatusStore status,
                          BackupSnapshotSource source, Upload upload, LongSupplier clock,
                          BackupLog log, int maxAttempts) {
        this.sessionUser = sessionUser;
        this.owners = owners;
        this.settings = settings;
        this.state = state;
        this.status = status;
        this.source = source;
        this.upload = upload;
        this.clock = clock;
        this.log = log == null ? BackupLog.NONE : log;
        this.maxAttempts = maxAttempts;
    }

    /**
     * @param userId          the user captured when the work was queued
     * @param runAttemptCount 0 for the first run, as WorkManager counts it
     */
    public Result run(String userId, String tripId, int runAttemptCount) {
        return run(userId, tripId, runAttemptCount, () -> false);
    }

    /**
     * @param stopped true once the worker was stopped (WorkManager's {@code isStopped()}); checked
     *                right before the upload and again before anything is written afterwards
     */
    public Result run(String userId, String tripId, int runAttemptCount, BooleanSupplier stopped) {
        if (userId == null || tripId == null) {
            return skip();
        }
        try {
            return runChecked(userId, tripId, runAttemptCount, stopped);
        } catch (RuntimeException e) {
            report();
            if (stopped.getAsBoolean()) {
                return skip();
            }
            return failedRun(userId, tripId, runAttemptCount);
        }
    }

    private Result runChecked(String userId, String tripId, int attempt, BooleanSupplier stopped) {
        Gate gate = check(userId, tripId);
        if (gate != Gate.OK) {
            return blocked(gate, userId, tripId);
        }
        Long revision = state.pending(userId).get(tripId); // BEFORE the snapshot
        if (revision == null) {
            return skip(); // nothing is owed
        }
        TripSnapshot snapshot = source.build(tripId);
        if (snapshot == null) {
            forget(userId, tripId);
            return skip();
        }
        // Nothing may have changed during the build, and a stopped worker must not start an upload.
        if (stopped.getAsBoolean() || check(userId, tripId) != Gate.OK) {
            return skip();
        }
        UploadOutcome outcome = upload.upload(userId, snapshot);
        if (stopped.getAsBoolean()) {
            return skip(); // no status, no clear, no follow-up: the job that stopped this one decides
        }
        return apply(outcome, userId, tripId, revision, attempt);
    }

    /** The one guard: consent, session user and trip owner must all equal the job's user. */
    private Gate check(String userId, String tripId) {
        if (!settings.isBackupEnabled(userId)) {
            return Gate.DISABLED;
        }
        if (!userId.equals(sessionUser.get())) {
            return Gate.SIGNED_OUT;
        }
        return userId.equals(owners.ownerOf(tripId)) ? Gate.OK : Gate.NOT_OWNER;
    }

    private Result blocked(Gate gate, String userId, String tripId) {
        switch (gate) {
            case DISABLED:
                dropQueued(userId, tripId);
                break;
            case NOT_OWNER:
                if (owners.ownerOf(tripId) == null && !source.tripExists(tripId)) {
                    forget(userId, tripId);
                }
                break;
            case SIGNED_OUT: // signed out or another account: keep the queue, send nothing
            default:
                break;
        }
        return skip();
    }

    private Result apply(UploadOutcome outcome, String userId, String tripId, long revision,
                         int attempt) {
        if (!settings.isBackupEnabled(userId)) {
            // Switched off while the upload was in flight: it may have landed, but nothing is
            // recorded, queued or followed up for a user who withdrew consent.
            dropQueued(userId, tripId);
            return skip();
        }
        long now = clock.getAsLong();
        switch (outcome) {
            case SUCCESS:
                return succeeded(userId, tripId, revision, now);
            case RETRYABLE:
                return retryOrGiveUp(userId, tripId, attempt, now);
            case TOO_LARGE:
                return terminal(userId, tripId, TripBackupStatus.State.TOO_LARGE, now);
            case INVALID:
                return terminal(userId, tripId, TripBackupStatus.State.INVALID, now);
            case PERMANENT:
                return terminal(userId, tripId, TripBackupStatus.State.FAILED, now);
            case DISABLED:
                dropQueued(userId, tripId);
                return skip();
            case SIGNED_OUT:
            default:
                return skip(); // keep dirty and pause; never touch the queue
        }
    }

    private Result succeeded(String userId, String tripId, long revision, long now) {
        if (state.compareAndClear(userId, tripId, revision)) {
            status.record(userId, tripId, TripBackupStatus.State.BACKED_UP, now);
            return new Result(WorkOutcome.SUCCESS, false);
        }
        // The upload landed, but the queue entry was not ours to clear. Only a newer edit that is
        // still owed to a still-signed-in user needs its own upload: after a sign-out (queue
        // emptied, session gone or changed) nothing may be queued or recorded for that user.
        if (!state.pending(userId).containsKey(tripId) || !userId.equals(sessionUser.get())) {
            return skip();
        }
        status.record(userId, tripId, TripBackupStatus.State.BACKED_UP, now);
        status.record(userId, tripId, TripBackupStatus.State.PENDING, now);
        return new Result(WorkOutcome.SUCCESS, true);
    }

    /** Within the cap: FAILED_RETRY (WorkManager retries). At the cap: FAILED (nothing retries). */
    private Result retryOrGiveUp(String userId, String tripId, int attempt, long now) {
        if (attempt + 1 < maxAttempts) {
            status.record(userId, tripId, TripBackupStatus.State.FAILED_RETRY, now);
            return new Result(WorkOutcome.RETRY, false);
        }
        status.record(userId, tripId, TripBackupStatus.State.FAILED, now);
        return new Result(WorkOutcome.FAILURE, false);
    }

    private Result terminal(String userId, String tripId, TripBackupStatus.State state, long now) {
        status.record(userId, tripId, state, now); // dirty stays: retried only after a change
        return new Result(WorkOutcome.FAILURE, false);
    }

    /** Backup is off: nothing is owed, so clear what was queued (the revision is kept). */
    private void dropQueued(String userId, String tripId) {
        Map<String, Long> pending = state.pending(userId);
        Long revision = pending.get(tripId);
        if (revision != null) {
            state.compareAndClear(userId, tripId, revision);
        }
    }

    private void forget(String userId, String tripId) {
        state.forgetTrip(userId, tripId);
        status.forget(userId, tripId);
    }

    private Result failedRun(String userId, String tripId, int attempt) {
        boolean retry = attempt + 1 < maxAttempts;
        try {
            status.record(userId, tripId,
                    retry ? TripBackupStatus.State.FAILED_RETRY : TripBackupStatus.State.FAILED,
                    clock.getAsLong());
        } catch (RuntimeException ignored) {
            // the status is informational; the fault was already reported
        }
        return new Result(retry ? WorkOutcome.RETRY : WorkOutcome.FAILURE, false);
    }

    private static Result skip() {
        return new Result(WorkOutcome.SKIP, false);
    }

    private void report() {
        try {
            log.warn(TAG, new RunFaultException());
        } catch (RuntimeException ignored) {
            // a broken log sink must not break backup either
        }
    }

    /** For diagnostics only: no state, so nothing to leak. */
    @Override
    public String toString() {
        return "BackupUploader";
    }
}
