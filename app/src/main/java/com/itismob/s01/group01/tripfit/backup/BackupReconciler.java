package com.itismob.s01.group01.tripfit.backup;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * Brings the upload queue in line with the device after a launch, a sign-in or when the user turns
 * backup on: drops every other account's queue and statuses (and cancels their work), queues the
 * trips that need it and schedules everything owed. Safe to call any number of times: marking is
 * gated like a single change ({@link BackupTrigger#markAllEligible}) and scheduling is unique work
 * per trip.
 *
 * <p>What gets marked depends on {@code markAll}:
 * <ul>
 *   <li>{@code false} (launch, sign-in, session established): only owned eligible trips with NO
 *       status record or a status of FAILED, FAILED_RETRY or PENDING. Trips already BACKED_UP keep
 *       their revision (a launch must not re-upload the whole library), and TOO_LARGE or INVALID
 *       trips wait for a change to the trip. Trips already pending are scheduled, except those two
 *       terminal ones.</li>
 *   <li>{@code true} (the user turned backup on): every owned eligible trip is marked.</li>
 * </ul>
 * A trip is scheduled once per call: trips the marking step scheduled are not scheduled again, and
 * only trips the user owns are ever scheduled.
 *
 * <p>Does nothing without a session for {@code userId} or without consent. {@link #reconcile}
 * returns immediately; the work runs on the injected single-thread executor (the backup executor in
 * the app), so it never touches the disk on the caller's thread.
 */
public final class BackupReconciler {

    private static final String TAG = "BackupReconciler";

    /** The ids of the trips whose local owner is the user; {@code TripDao::tripIdsOwnedBy} in the app. */
    public interface OwnedTripIds {
        List<String> tripIdsOwnedBy(String userId);
    }

    private final Supplier<String> sessionUser;
    private final BackupSettings settings;
    private final OwnedTripIds ownedTrips;
    private final BackupTrigger trigger;
    private final BackupStateStore state;
    private final BackupStatusStore status;
    private final BackupScheduler scheduler;
    private final Executor executor;
    private final BackupLog log;

    public BackupReconciler(Supplier<String> sessionUser, BackupSettings settings,
                            OwnedTripIds ownedTrips, BackupTrigger trigger, BackupStateStore state,
                            BackupStatusStore status, BackupScheduler scheduler, Executor executor,
                            BackupLog log) {
        this.sessionUser = sessionUser;
        this.settings = settings;
        this.ownedTrips = ownedTrips;
        this.trigger = trigger;
        this.state = state;
        this.status = status;
        this.scheduler = scheduler;
        this.executor = executor;
        this.log = log == null ? BackupLog.NONE : log;
    }

    /** Launch / sign-in repair: see the class comment ({@code markAll = false}). */
    public void reconcile(String userId) {
        reconcile(userId, false);
    }

    /**
     * @param markAll true when the user just turned backup on: every owned eligible trip is
     *                marked; false for launch and sign-in
     */
    public void reconcile(String userId, boolean markAll) {
        reconcile(userId, markAll, null);
    }

    /**
     * As {@link #reconcile(String, boolean)}; {@code whenDone} (may be null) runs on the executor
     * after everything this call queued (marking and scheduling) has run, or at once when there was
     * nothing to do. It lets the settings screen refresh its status line once the queue is settled.
     */
    public void reconcile(String userId, boolean markAll, Runnable whenDone) {
        Runnable once = once(whenDone);
        if (userId == null) {
            runCallback(once);
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    reconcileNow(userId, markAll, once);
                } catch (RuntimeException e) {
                    report(e);
                    finish(once);
                }
            });
        } catch (RuntimeException rejected) { // e.g. RejectedExecutionException: nothing will run
            report(rejected);
            runCallback(once);
        }
    }

    /** Wraps the callback so it runs at most once, whichever path reaches it first. */
    private static Runnable once(Runnable callback) {
        if (callback == null) {
            return null;
        }
        java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
        return () -> {
            if (done.compareAndSet(false, true)) {
                callback.run();
            }
        };
    }

    /** Runs the callback on the caller's thread; a faulting callback is reported, never thrown. */
    private void runCallback(Runnable once) {
        if (once == null) {
            return;
        }
        try {
            once.run();
        } catch (RuntimeException e) {
            report(e);
        }
    }

    /** Queues the callback after the work already queued; runs it inline when nothing can be queued. */
    private void finish(Runnable once) {
        if (once == null) {
            return;
        }
        try {
            executor.execute(() -> runCallback(once));
        } catch (RuntimeException rejected) {
            report(rejected);
            runCallback(once);
        }
    }

    private void reconcileNow(String userId, boolean markAll, Runnable whenDone) {
        if (!userId.equals(sessionUser.get()) || !settings.isBackupEnabled(userId)) {
            finish(whenDone);
            return;
        }
        for (String other : state.users()) {
            if (!other.equals(userId)) {
                scheduler.cancelAll(other);
            }
        }
        state.discardOtherUsers(userId);
        status.discardOtherUsers(userId);
        List<String> owned = ownedEligible(userId);
        Map<String, TripBackupStatus> statuses = status.forUser(userId);
        Map<String, Long> pending = state.pending(userId);
        List<String> toMark = new ArrayList<>();
        for (String tripId : owned) {
            if (markAll || (!pending.containsKey(tripId) && needsMarking(statuses.get(tripId)))) {
                toMark.add(tripId);
            }
        }
        // The trigger schedules what it marks.
        trigger.markAllEligible(userId, toMark);
        // Queued behind the marking above on the same single thread.
        guarded(() -> schedulePending(userId, new HashSet<>(owned), new HashSet<>(toMark)));
        finish(whenDone);
    }

    private List<String> ownedEligible(String userId) {
        List<String> owned = new ArrayList<>();
        for (String tripId : ownedTrips.tripIdsOwnedBy(userId)) {
            if (BackupEligibility.isEligible(tripId) && !owned.contains(tripId)) {
                owned.add(tripId);
            }
        }
        return owned;
    }

    /** No record yet, or a state that still owes an upload. */
    private static boolean needsMarking(TripBackupStatus recorded) {
        if (recorded == null) {
            return true;
        }
        switch (recorded.state) {
            case FAILED:
            case FAILED_RETRY:
            case PENDING:
                return true;
            default:
                return false; // BACKED_UP, TOO_LARGE, INVALID
        }
    }

    private void schedulePending(String userId, Set<String> owned, Set<String> justMarked) {
        if (!userId.equals(sessionUser.get())) {
            return;
        }
        Map<String, TripBackupStatus> statuses = status.forUser(userId);
        for (String tripId : state.pending(userId).keySet()) {
            if (!owned.contains(tripId) || justMarked.contains(tripId)) {
                continue; // not the user's, or already scheduled by the marking step
            }
            TripBackupStatus recorded = statuses.get(tripId);
            if (recorded != null && (recorded.state == TripBackupStatus.State.TOO_LARGE
                    || recorded.state == TripBackupStatus.State.INVALID)) {
                continue; // waits for a change to the trip
            }
            scheduler.schedule(userId, tripId);
        }
    }

    private void guarded(Runnable work) {
        executor.execute(() -> {
            try {
                work.run();
            } catch (RuntimeException e) {
                report(e);
            }
        });
    }

    private void report(Throwable error) {
        try {
            log.warn(TAG, error);
        } catch (RuntimeException ignored) {
            // a broken log sink must not break backup either
        }
    }
}
