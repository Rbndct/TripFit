package com.itismob.s01.group01.tripfit.backup;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

/**
 * Runs {@link BackupUploader} for the (user, trip) it was queued for. The input data is the user id
 * and the trip id and nothing else: the snapshot is built at run time, so no trip content is ever
 * stored by WorkManager. The collaborators come from the Application ({@link BackupWorkerEnvironment}).
 *
 * <p>The uploader owns the attempt cap: it returns {@link WorkOutcome#RETRY} only below the cap, so
 * this class only maps outcomes to results. If the Application is not ready yet (no uploader), the
 * job asks to be retried without running anything, which counts as no attempt of ours (nothing is
 * recorded and no cap applies); WorkManager's own run counter still advances.
 */
public final class TripBackupWorker extends Worker {

    public static final String KEY_USER_ID = "userId";
    public static final String KEY_TRIP_ID = "tripId";

    private static final String TAG = "TripBackupWorker";

    public TripBackupWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Data input = getInputData();
        String userId = input.getString(KEY_USER_ID);
        String tripId = input.getString(KEY_TRIP_ID);
        Context app = getApplicationContext();
        if (userId == null || tripId == null || !(app instanceof BackupWorkerEnvironment)) {
            return Result.failure();
        }
        BackupWorkerEnvironment env = (BackupWorkerEnvironment) app;
        BackupUploader uploader = env.backupUploader();
        if (uploader == null) {
            return Result.retry(); // the Application is still starting: not an attempt
        }
        BackupUploader.Result result;
        try {
            result = uploader.run(userId, tripId, getRunAttemptCount(), this::isStopped);
        } catch (RuntimeException e) { // the uploader catches its own faults; this is the last line
            warn(env);
            return Result.failure();
        }
        if (result.reschedule() && !isStopped()) {
            requeue(env, userId, tripId);
        }
        switch (result.outcome()) {
            case RETRY:
                return Result.retry();
            case FAILURE:
                return Result.failure();
            case SUCCESS:
            case SKIP:
            default:
                return Result.success();
        }
    }

    private static void requeue(BackupWorkerEnvironment env, String userId, String tripId) {
        try {
            if (!env.isBackupEnabled(userId)) {
                return; // switched off meanwhile: no follow-up for a user who withdrew consent
            }
            env.backupScheduler().scheduleFollowUp(userId, tripId);
        } catch (RuntimeException e) {
            warn(env);
        }
    }

    /** Fixed, content-free report; a broken log sink must not fail the job either. */
    private static void warn(BackupWorkerEnvironment env) {
        try {
            env.backupLog().warn(TAG, new BackupUploader.RunFaultException());
        } catch (RuntimeException ignored) {
            // nothing more to do
        }
    }
}
