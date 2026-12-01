package com.itismob.s01.group01.tripfit.backup;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Turns local trip changes into "dirty" records plus a scheduler call. Callers may be on the main
 * thread or hold the store lock, so only the cheap id checks run inline; everything touching disk
 * or the session runs on the injected executor. Debouncing is the scheduler's job: here every
 * change bumps the trip's revision and calls {@code schedule} again (idempotent).
 *
 * <p><b>Isolation.</b> The executor must be a single thread. Every operation that changes the queue
 * or schedules (a change, {@link #markAllEligible}, {@link #onSessionEstablished},
 * {@link #clearAllUsers}) runs there, so they never interleave: after sign-out has cleared the
 * queue no earlier-queued change can re-add to it. A change also re-reads the session after
 * writing; if the user changed meanwhile it removes what it wrote and does not schedule.
 *
 * <p><b>Persistence faults.</b> If the dirty record could not be written nothing is scheduled.
 * Every fault is reported to the {@link BackupLog} (class name only) and never propagates.
 */
public final class BackupTrigger implements TripChangeListener {

    private static final String TAG = "BackupTrigger";

    /**
     * Whether a trip belongs to a user on this device. Production uses {@link TripOwnershipCheck}.
     * It gates queueing only: the upload worker must re-check at upload time.
     */
    public interface OwnershipCheck {
        /** Owns nothing, so nothing is ever queued. For tests and a safe fallback. */
        OwnershipCheck DENY_ALL = (tripId, userId) -> false;

        boolean isOwnedBy(String tripId, String userId);
    }

    private final Supplier<String> currentUserId;
    private final BackupSettings settings;
    private final OwnershipCheck ownership;
    private final ItemTripResolver itemResolver;
    private final BackupStateStore state;
    private final BackupScheduler scheduler;
    private final Executor executor;
    private final BackupLog log;

    /**
     * @param currentUserId signed-in user id or null; may read the Keystore, so it only runs on
     *                      {@code executor}
     * @param executor      single background thread in the app
     * @param log           receives swallowed faults; never trip data
     */
    public BackupTrigger(Supplier<String> currentUserId, BackupSettings settings,
                         OwnershipCheck ownership, ItemTripResolver itemResolver,
                         BackupStateStore state, BackupScheduler scheduler, Executor executor,
                         BackupLog log) {
        this.currentUserId = currentUserId;
        this.settings = settings;
        this.ownership = ownership;
        this.itemResolver = itemResolver;
        this.state = state;
        this.scheduler = scheduler;
        this.executor = executor;
        this.log = log == null ? BackupLog.NONE : log;
    }

    @Override
    public void onTripChanged(String tripId) {
        if (!BackupEligibility.isEligible(tripId)) {
            return;
        }
        submit(() -> handle(tripId));
    }

    @Override
    public void onItemDetailsChanged(String itemId) {
        if (itemId == null) {
            return;
        }
        submit(() -> {
            String tripId = itemResolver.tripIdForItem(itemId);
            if (BackupEligibility.isEligible(tripId)) {
                handle(tripId);
            }
        });
    }

    /**
     * Queues every given trip for upload, for one user, in one atomic state write. THE entry point
     * for bulk marking: S8e (the user just turned backup on) and S8d (sign-in or launch reconcile)
     * must use it instead of {@link BackupStateStore#markAllDirty}, because it applies the same
     * gates as a single change: consent, trip eligibility, ownership, and "{@code userId} is the
     * signed-in user". Non-matching ids are skipped silently. Returns immediately; the work runs on
     * the executor.
     */
    public void markAllEligible(String userId, Collection<String> tripIds) {
        if (userId == null || tripIds == null) {
            return;
        }
        List<String> candidates = new ArrayList<>(tripIds);
        submit(() -> markAll(userId, candidates));
    }

    /**
     * A sign-in or sign-up just saved a session (register with
     * {@code SessionEvents.registerEstablished}). Drops every other account's queue and cancels its
     * scheduled uploads, and cancels every backup job by the shared tag (the new user's are
     * rescheduled by the reconciler). Runs on the executor, ahead of any change queued later.
     */
    public void onSessionEstablished() {
        submit(() -> {
            // Safety net first: whatever the queue state says, no job of an earlier session may
            // survive. The reconciler schedules what the new user still owes.
            scheduler.cancelEverything();
            String userId = currentUserId.get();
            if (userId == null) {
                return;
            }
            for (String other : state.users()) {
                if (!other.equals(userId)) {
                    scheduler.cancelAll(other);
                }
            }
            state.discardOtherUsers(userId);
        });
    }

    /**
     * Sign-out cleanup: cancels queued uploads and empties the queue of every user. Runs on the
     * same executor as changes, so an in-flight change finishes first and none can run between the
     * cancel and the clear. Waits up to the timeout so the caller knows the queue is clear; on
     * timeout the work stays queued and still runs, in order.
     *
     * @return true when the cleanup finished within the timeout without a fault
     */
    public boolean clearAllUsers(long timeout, TimeUnit unit) {
        FutureTask<Void> task = new FutureTask<>(this::clearEveryone, null);
        try {
            executor.execute(task);
            task.get(timeout, unit);
            return true;
        } catch (TimeoutException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | RuntimeException e) {
            report(e.getCause() == null ? e : e.getCause());
            return false;
        }
    }

    private void clearEveryone() {
        scheduler.cancelEverything(); // by tag: also covers jobs the queue state no longer knows
        for (String userId : state.users()) {
            scheduler.cancelAll(userId);
            state.clearUser(userId);
        }
    }

    private void handle(String tripId) {
        String userId = currentUserId.get();
        if (userId == null || !settings.isBackupEnabled(userId)
                || !ownership.isOwnedBy(tripId, userId)) {
            return;
        }
        state.markDirty(userId, tripId); // throws when not persisted: then nothing is scheduled
        if (sessionChangedFrom(userId)) {
            state.clearUser(userId);
            return;
        }
        scheduler.schedule(userId, tripId);
    }

    private void markAll(String userId, List<String> candidates) {
        if (!userId.equals(currentUserId.get()) || !settings.isBackupEnabled(userId)) {
            return;
        }
        List<String> accepted = new ArrayList<>();
        for (String tripId : candidates) {
            if (BackupEligibility.isEligible(tripId) && ownership.isOwnedBy(tripId, userId)
                    && !accepted.contains(tripId)) {
                accepted.add(tripId);
            }
        }
        Map<String, Long> marked = state.markAllDirty(userId, accepted);
        if (sessionChangedFrom(userId)) {
            state.clearUser(userId);
            return;
        }
        for (String tripId : marked.keySet()) {
            scheduler.schedule(userId, tripId);
        }
    }

    private boolean sessionChangedFrom(String userId) {
        return !userId.equals(currentUserId.get());
    }

    /** The one guard: runs on the executor, reports any fault, never lets it escape. */
    private void submit(Runnable work) {
        executor.execute(() -> {
            try {
                work.run();
            } catch (RuntimeException e) {
                report(e);
            }
        });
    }

    private void report(@Nullable Throwable error) {
        try {
            log.warn(TAG, error);
        } catch (RuntimeException ignored) {
            // a broken log sink must not break backup either
        }
    }
}
