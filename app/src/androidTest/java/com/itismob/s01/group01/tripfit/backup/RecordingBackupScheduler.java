package com.itismob.s01.group01.tripfit.backup;

import java.util.ArrayList;
import java.util.List;

/** Remembers every call as "schedule:user/trip", "cancelAll:user", ...; never touches WorkManager. */
public final class RecordingBackupScheduler implements BackupScheduler {

    private final List<String> calls = new ArrayList<>();

    @Override
    public synchronized void schedule(String userId, String tripId) {
        calls.add("schedule:" + userId + "/" + tripId);
    }

    @Override
    public synchronized void scheduleFollowUp(String userId, String tripId) {
        calls.add("followUp:" + userId + "/" + tripId);
    }

    @Override
    public synchronized void cancelAll(String userId) {
        calls.add("cancelAll:" + userId);
    }

    @Override
    public synchronized void cancelEverything() {
        calls.add("cancelEverything");
    }

    public synchronized List<String> calls() {
        return new ArrayList<>(calls);
    }

    public synchronized void clear() {
        calls.clear();
    }
}
