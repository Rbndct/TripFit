package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;

/**
 * Whose edits the shared sample trip currently holds: the id of the last user the sample was reset
 * for. Lives next to the guest-claim flag and, like it, is NOT excluded from backup (it describes
 * the restored sample document, so it must travel with it).
 */
public final class PrefsSampleUserStore {

    /** Preferences file name (without ".xml"). */
    public static final String PREFS_FILE = "tripfit_sample_user";
    public static final String KEY_LAST_SAMPLE_USER = "lastSampleUser";

    private final KeyValueStorage storage;

    public PrefsSampleUserStore(KeyValueStorage storage) {
        this.storage = storage;
    }

    /** The user the sample was last reset for, or null when it never was. */
    @Nullable
    public String lastSampleUser() {
        String value = storage.getString(KEY_LAST_SAMPLE_USER);
        return value == null || value.isEmpty() ? null : value;
    }

    /**
     * Blocks until the value is on disk (do not call from the main thread).
     *
     * @throws IllegalStateException when the write was not persisted, so the caller treats the
     *                               reset as not done and retries later
     */
    public void markSampleUser(String userId) {
        if (!storage.putStringSync(KEY_LAST_SAMPLE_USER, userId)) {
            throw new IllegalStateException("Could not persist the sample-user marker");
        }
    }
}
