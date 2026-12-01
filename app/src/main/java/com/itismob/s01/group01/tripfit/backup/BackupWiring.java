package com.itismob.s01.group01.tripfit.backup;

import com.itismob.s01.group01.tripfit.auth.SessionEvents;
import com.itismob.s01.group01.tripfit.auth.SignOutHook;
import com.itismob.s01.group01.tripfit.prototype.PrototypeStore;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Builds the backup trigger and everything it needs, and hooks it into the app's events, so
 * {@code TripFitApp.onCreate} only names the steps. The ORDER of those steps still matters and stays
 * in {@code onCreate}: {@link #attachTo(PrototypeStore)} before anything can change a trip,
 * {@link #registerOn(SessionEvents)} before any other "session established" listener (it drops other
 * accounts' queues before anything can schedule), and {@link #discardOnSignOut()} registered as a
 * sign-out hook ahead of the hooks that touch trips. The real scheduler comes in through
 * {@link #create}'s {@code scheduler} argument; the worker's uploader and the reconciler are built here.
 *
 * <p>Nothing here reads the Keystore or the disk at construction: the session lookup and the state
 * store are only touched from {@link #executor()}, when a change actually arrives.
 */
public final class BackupWiring {

    private static final long CLEAR_TIMEOUT_SEC = 5;
    private static final String TAG = "BackupWiring";

    /** Reported (class name only) when the sign-out queue clear did not finish in time. */
    static final class ClearTimedOutException extends RuntimeException {
        ClearTimedOutException() {
            super("backup queue clear did not finish in time");
        }
    }

    private final BackupTrigger trigger;
    private final BackupLog log;
    private final Executor executor;
    private final BackupSettings settings;
    private final BackupStateStore state;
    private final BackupScheduler scheduler;

    private BackupWiring(BackupTrigger trigger, BackupLog log, Executor executor,
                         BackupSettings settings, BackupStateStore state, BackupScheduler scheduler) {
        this.trigger = trigger;
        this.log = log;
        this.executor = executor;
        this.settings = settings;
        this.state = state;
        this.scheduler = scheduler;
    }

    /**
     * @param currentUserId the signed-in user's id or null; runs on the backup executor only
     * @param stateStore    the real store, built on first use (a memoising accessor)
     * @param settings      the consent setting
     */
    public static BackupWiring create(Supplier<String> currentUserId,
                                      TripOwnershipCheck.OwnerLookup ownerLookup,
                                      ItemTripResolver itemResolver,
                                      Supplier<BackupStateStore> stateStore,
                                      BackupScheduler scheduler, BackupLog log,
                                      BackupSettings settings) {
        Executor executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "tripfit-backup-io");
            thread.setDaemon(true);
            return thread;
        });
        BackupStateStore state = new LazyBackupStateStore(stateStore);
        BackupTrigger trigger = new BackupTrigger(currentUserId, settings,
                new TripOwnershipCheck(ownerLookup), // queue-time gate; the uploader re-checks
                itemResolver, state, scheduler, executor, log);
        return new BackupWiring(trigger, log, executor, settings, state, scheduler);
    }

    /** The run-time upload logic the worker calls; every dependency is checked again at run time. */
    public BackupUploader uploader(Supplier<String> sessionUser,
                                   TripOwnershipCheck.OwnerLookup ownerLookup,
                                   BackupStatusStore status, BackupSnapshotSource source,
                                   BackupUploader.Upload upload) {
        return new BackupUploader(sessionUser, ownerLookup, settings, state, status, source, upload,
                System::currentTimeMillis, log, BackupUploader.DEFAULT_MAX_ATTEMPTS);
    }

    /**
     * Queue repair for launch, sign-in and "backup turned on" (S8e calls {@code reconcile}). Runs on
     * {@link #executor()}, the same thread as every other queue change.
     */
    public BackupReconciler reconciler(Supplier<String> sessionUser,
                                       BackupReconciler.OwnedTripIds ownedTrips,
                                       BackupStatusStore status) {
        return new BackupReconciler(sessionUser, settings, ownedTrips, trigger, state, status,
                scheduler, executor, log);
    }

    /** The listener for trip writes (repository) and the store's own changes. */
    public BackupTrigger trigger() {
        return trigger;
    }

    /** Backup state writes and the session lookup behind them run here, never on the main thread. */
    public Executor executor() {
        return executor;
    }

    /** Tells the prototype store's writes to the trigger and its faults to the backup log. */
    public void attachTo(PrototypeStore store) {
        store.setChangeListener(trigger);
        store.setBackupLog(log);
    }

    /** On a session established: drops other accounts' queues and cancels every backup job by tag. */
    public void registerOn(SessionEvents events) {
        events.registerEstablished(trigger::onSessionEstablished);
    }

    /**
     * Sign-out hook: stop queued uploads and forget the dirty queue of every user on this device.
     * The clearing runs on the backup executor, the same thread as every queue change, so it cannot
     * interleave with an in-flight change; the hook waits (bounded) so the queue is empty when
     * sign-out reports done. On timeout the clear stays queued and still runs, in order.
     */
    public SignOutHook discardOnSignOut() {
        return () -> {
            if (!trigger.clearAllUsers(CLEAR_TIMEOUT_SEC, TimeUnit.SECONDS)) {
                log.warn(TAG, new ClearTimedOutException());
            }
        };
    }
}
