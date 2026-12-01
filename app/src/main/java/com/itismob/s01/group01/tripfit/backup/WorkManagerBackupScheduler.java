package com.itismob.s01.group01.tripfit.backup;

import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Queues the debounced upload as unique WorkManager work per (user, trip). A new change REPLACEs the
 * queued job, which restarts the 5 second delay (the debounce). The job carries only the user id and
 * the trip id: the snapshot is built when the job runs, from the then-current local state. Every job
 * is tagged with its user (so one account's work can be cancelled) and with {@link #ALL_TAG} (the
 * app's only WorkManager jobs are backup jobs, so sign-out and sign-in cancel everything by it).
 *
 * <p>A follow-up from inside a running job uses APPEND_OR_REPLACE: it waits for the running job
 * instead of cancelling it (REPLACE would cancel the very worker that asks).
 *
 * <p>WorkManager initialises itself at app start through androidx.startup (its initializer is in
 * the merged manifest and is not removed), so {@code WorkManager.getInstance} is always ready. The
 * supplier only defers the lookup: nothing here touches WorkManager at construction.
 */
public final class WorkManagerBackupScheduler implements BackupScheduler {

    /** Debounce: a burst of edits within this window produces one upload. */
    public static final long INITIAL_DELAY_SECONDS = 5;
    /** First backoff step after a retryable failure; doubles per attempt. */
    public static final long BACKOFF_SECONDS = 30;

    private static final String NAME_PREFIX = "tripfit-backup/";
    private static final String USER_TAG_PREFIX = "tripfit-backup-user/";
    /** On every backup job; the only WorkManager jobs the app has. */
    static final String ALL_TAG = "tripfit-backup-all";

    private final Supplier<WorkManager> workManager;

    public WorkManagerBackupScheduler(Supplier<WorkManager> workManager) {
        this.workManager = workManager;
    }

    static String uniqueName(String userId, String tripId) {
        return NAME_PREFIX + userId + "/" + tripId;
    }

    static String userTag(String userId) {
        return USER_TAG_PREFIX + userId;
    }

    @Override
    public void schedule(String userId, String tripId) {
        if (userId == null || tripId == null) {
            return;
        }
        enqueue(userId, tripId, ExistingWorkPolicy.REPLACE);
    }

    @Override
    public void scheduleFollowUp(String userId, String tripId) {
        if (userId == null || tripId == null) {
            return;
        }
        enqueue(userId, tripId, ExistingWorkPolicy.APPEND_OR_REPLACE);
    }

    private void enqueue(String userId, String tripId, ExistingWorkPolicy policy) {
        workManager.get().enqueueUniqueWork(uniqueName(userId, tripId), policy,
                buildRequest(userId, tripId));
    }

    @Override
    public void cancelEverything() {
        workManager.get().cancelAllWorkByTag(ALL_TAG);
    }

    @Override
    public void cancelAll(String userId) {
        if (userId == null) {
            return;
        }
        workManager.get().cancelAllWorkByTag(userTag(userId));
    }

    static OneTimeWorkRequest buildRequest(String userId, String tripId) {
        Data input = new Data.Builder()
                .putString(TripBackupWorker.KEY_USER_ID, userId)
                .putString(TripBackupWorker.KEY_TRIP_ID, tripId)
                .build();
        return new OneTimeWorkRequest.Builder(TripBackupWorker.class)
                .setInputData(input)
                .setInitialDelay(INITIAL_DELAY_SECONDS, TimeUnit.SECONDS)
                .setConstraints(new Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .addTag(userTag(userId))
                .addTag(ALL_TAG)
                .build();
    }
}
