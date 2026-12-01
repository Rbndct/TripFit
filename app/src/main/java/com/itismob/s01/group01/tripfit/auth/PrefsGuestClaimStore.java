package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;

/**
 * The persisted "guest trips were already claimed" flag, plus who claimed them. Stored in a small
 * preferences file that is deliberately NOT excluded from backup (it is not in {@link LocalOnlyPrefs}):
 * it must travel with restored trip data, so a restore onto a new device does not reopen the claim
 * for whoever signs in first there. BackupRulesTest enforces that.
 */
public final class PrefsGuestClaimStore {

    /** Preferences file name (without ".xml"). */
    public static final String PREFS_FILE = "tripfit_guest_claim";
    public static final String KEY_CLAIMED_BY = "claimedBy";

    private final KeyValueStorage storage;

    public PrefsGuestClaimStore(KeyValueStorage storage) {
        this.storage = storage;
    }

    public boolean isClaimed() {
        return claimedBy() != null;
    }

    /** The user id that claimed the guest trips, or null when nobody has yet. */
    @Nullable
    public String claimedBy() {
        String value = storage.getString(KEY_CLAIMED_BY);
        return value == null || value.isEmpty() ? null : value;
    }

    /**
     * Blocks until the flag is on disk (do not call from the main thread).
     *
     * @throws IllegalStateException when the write was not persisted, so the caller treats the
     *                               claim as not done and retries later
     */
    public void markClaimed(String userId) {
        if (!storage.putStringSync(KEY_CLAIMED_BY, userId)) {
            throw new IllegalStateException("Could not persist the guest-claim flag");
        }
    }
}
