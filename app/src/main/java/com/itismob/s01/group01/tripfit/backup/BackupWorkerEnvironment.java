package com.itismob.s01.group01.tripfit.backup;

/**
 * What {@link TripBackupWorker} needs from the Application (the service locator). A test
 * application overrides these to install fakes.
 */
public interface BackupWorkerEnvironment {

    /** Null while the Application is still starting: the worker then asks to be retried. */
    BackupUploader backupUploader();

    /** Used to queue a follow-up run ({@code scheduleFollowUp}) when an edit landed during an upload. */
    BackupScheduler backupScheduler();

    BackupLog backupLog();

    /** The user's current consent; the worker re-checks it before queueing a follow-up run. */
    boolean isBackupEnabled(String userId);
}
