package com.itismob.s01.group01.tripfit;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.itismob.s01.group01.tripfit.backup.BackupConsentController;
import com.itismob.s01.group01.tripfit.backup.BackupModule;
import com.itismob.s01.group01.tripfit.backup.BackupStatusSummary;

import java.util.concurrent.Executor;

/**
 * The "Back up my trips" row's state, held on the Application (like the signing-out flag) so it
 * survives rotation and so no background callback has to capture an Activity: the status line, the
 * busy flag while a toggle is being stored, and the last toggle failure. Blocking work runs on the
 * injected executor (the auth thread); the LiveData values are posted back to the main thread.
 */
public final class BackupUiState {

    private final BackupModule module;
    private final Executor io;
    private final MutableLiveData<BackupStatusSummary> summary = new MutableLiveData<>();
    private final MutableLiveData<Boolean> busy = new MutableLiveData<>(false);
    private final MutableLiveData<Integer> error = new MutableLiveData<>(0);

    BackupUiState(BackupModule module, Executor io) {
        this.module = module;
        this.io = io;
    }

    /** What the status line says; null until the first read finishes. */
    public LiveData<BackupStatusSummary> summary() {
        return summary;
    }

    /** True while a toggle is being stored. */
    public LiveData<Boolean> busy() {
        return busy;
    }

    /** String resource of the last toggle failure, or 0 when there is none. */
    public LiveData<Integer> error() {
        return error;
    }

    /** Re-reads the settings, queue and statuses off the main thread. Any thread. */
    public void refresh() {
        io.execute(() -> summary.postValue(readSummary()));
    }

    /** Main thread only. Stores the choice off the main thread, then refreshes the status. */
    public void change(boolean on) {
        if (Boolean.TRUE.equals(busy.getValue())) {
            return; // one change at a time
        }
        busy.setValue(true);
        error.setValue(0);
        io.execute(() -> {
            BackupConsentController.Result result;
            try {
                BackupConsentController consent = module.consent();
                String userId = module.currentUserId();
                result = on ? consent.enable(userId, this::refresh) : consent.disable(userId);
            } catch (RuntimeException e) {
                result = BackupConsentController.Result.PERSIST_FAILED;
            }
            error.postValue(result == BackupConsentController.Result.PERSIST_FAILED
                    ? (on ? R.string.backup_turn_on_failed : R.string.backup_turn_off_failed) : 0);
            summary.postValue(readSummary());
            busy.postValue(false); // last: the screen re-enables once the status is current
        });
    }

    private BackupStatusSummary readSummary() {
        try {
            return module.summary();
        } catch (RuntimeException e) {
            return BackupStatusSummary.of(false, false, null, null); // fail closed
        }
    }

    /** Main thread only; for test isolation. */
    void reset(@Nullable BackupStatusSummary value) {
        summary.setValue(value);
        busy.setValue(false);
        error.setValue(0);
    }
}
