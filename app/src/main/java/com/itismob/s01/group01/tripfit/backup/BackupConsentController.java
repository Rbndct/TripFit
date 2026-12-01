package com.itismob.s01.group01.tripfit.backup;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Turns "Back up my trips" on and off for the signed-in user. Blocking: call from a background
 * thread, never the main thread.
 *
 * <p><b>On</b>: stores the consent first (when that cannot be stored nothing else happens and the
 * setting stays off), then asks the reconciler to queue every owned trip.
 *
 * <p><b>Off</b>: stores the consent FIRST, so no change can queue anything from that moment, then
 * cancels the user's queued and running jobs, forgets the user's queue and their status records.
 * The queue and status steps run on the backup executor, the thread that makes every other queue
 * change, so they cannot interleave with an in-flight change. This does NOT delete what was already
 * uploaded: no server-side delete path exists. Safe to repeat.
 *
 * <p>Both refuse unless {@code userId} is the signed-in user.
 */
public final class BackupConsentController {

    /** What happened, for the UI. */
    public enum Result {
        /** Consent stored; every owned trip is being queued. */
        ENABLED,
        /** Consent withdrawn and the local queue cleared (the server copy is untouched). */
        DISABLED,
        /** Nobody is signed in. */
        SIGNED_OUT,
        /** The user is not the signed-in one. */
        WRONG_USER,
        /** The choice could not be stored, so nothing changed. */
        PERSIST_FAILED
    }

    /** {@code BackupReconciler::reconcile} in the app; {@code whenDone} may be null. */
    public interface Reconcile {
        void reconcile(String userId, boolean markAll, Runnable whenDone);
    }

    private static final String TAG = "BackupConsent";
    private static final long CLEANUP_TIMEOUT_SEC = 5;

    private final Supplier<String> signedInUser;
    private final MutableBackupSettings settings;
    private final Reconcile reconcile;
    private final BackupScheduler scheduler;
    private final BackupStateStore state;
    private final BackupStatusStore status;
    private final Executor queueExecutor;
    private final BackupLog log;

    /**
     * @param signedInUser  the signed-in user's id or null (blocking lookup)
     * @param queueExecutor the backup executor: where queue changes are serialised
     */
    public BackupConsentController(Supplier<String> signedInUser, MutableBackupSettings settings,
                                   Reconcile reconcile, BackupScheduler scheduler,
                                   BackupStateStore state, BackupStatusStore status,
                                   Executor queueExecutor, BackupLog log) {
        this.signedInUser = signedInUser;
        this.settings = settings;
        this.reconcile = reconcile;
        this.scheduler = scheduler;
        this.state = state;
        this.status = status;
        this.queueExecutor = queueExecutor;
        this.log = log == null ? BackupLog.NONE : log;
    }

    /** @param whenQueued runs on the backup executor once the trips are queued (may be null) */
    public synchronized Result enable(String userId, Runnable whenQueued) {
        Result refused = refusal(userId);
        if (refused != null) {
            return refused;
        }
        if (!settings.setBackupEnabled(userId, true)) {
            return Result.PERSIST_FAILED;
        }
        reconcile.reconcile(userId, true, whenQueued);
        return Result.ENABLED;
    }

    public synchronized Result disable(String userId) {
        Result refused = refusal(userId);
        if (refused != null) {
            return refused;
        }
        if (!settings.setBackupEnabled(userId, false)) {
            return Result.PERSIST_FAILED; // still on: leave the queue consistent with that
        }
        FutureTask<Void> cleanup = new FutureTask<>(() -> cleanUp(userId), null);
        try {
            queueExecutor.execute(cleanup);
            cleanup.get(CLEANUP_TIMEOUT_SEC, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            // Still queued and still runs, in order; consent is already off, so nothing uploads.
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | RuntimeException e) {
            report(e.getCause() == null ? e : e.getCause());
        }
        return Result.DISABLED;
    }

    private Result refusal(String userId) {
        String current = signedInUser.get();
        if (userId == null || current == null) {
            return Result.SIGNED_OUT;
        }
        return userId.equals(current) ? null : Result.WRONG_USER;
    }

    private void cleanUp(String userId) {
        scheduler.cancelAll(userId);
        scheduler.cancelEverything(); // by tag: also jobs the queue state no longer knows about
        state.clearUser(userId);
        status.clearUser(userId);
    }

    private void report(Throwable error) {
        try {
            log.warn(TAG, error);
        } catch (RuntimeException ignored) {
            // a broken log sink must not break the switch either
        }
    }
}
