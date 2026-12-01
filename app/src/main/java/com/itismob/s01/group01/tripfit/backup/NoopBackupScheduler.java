package com.itismob.s01.group01.tripfit.backup;

/** Scheduler that does nothing: dirty state is recorded but nothing is uploaded. */
public final class NoopBackupScheduler implements BackupScheduler {

    @Override
    public void schedule(String userId, String tripId) {
    }

    @Override
    public void scheduleFollowUp(String userId, String tripId) {
    }

    @Override
    public void cancelAll(String userId) {
    }

    @Override
    public void cancelEverything() {
    }
}
