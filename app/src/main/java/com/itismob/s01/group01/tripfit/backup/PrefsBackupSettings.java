package com.itismob.s01.group01.tripfit.backup;

import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;

/**
 * The per-user "Back up my trips" consent, in its own local-only preferences file
 * ({@code LocalOnlyPrefs.BACKUP_SETTINGS_FILE}, excluded from every Android backup path). Off by
 * default and fails closed: a missing key, an unexpected value or a storage error all read as off.
 * Writes are synchronous and report whether they reached disk. Thread-safe. Holds one flag per
 * user id and nothing else.
 */
public final class PrefsBackupSettings implements MutableBackupSettings {

    private static final String KEY_PREFIX = "backup_enabled.";
    private static final String ENABLED = "true";

    private final KeyValueStorage storage;
    private final Object lock = new Object();

    public PrefsBackupSettings(KeyValueStorage storage) {
        this.storage = storage;
    }

    static String keyFor(String userId) {
        return KEY_PREFIX + userId;
    }

    @Override
    public boolean isBackupEnabled(String userId) {
        if (userId == null || userId.isEmpty()) {
            return false;
        }
        synchronized (lock) {
            try {
                return ENABLED.equals(storage.getString(keyFor(userId)));
            } catch (RuntimeException e) {
                return false; // fail closed
            }
        }
    }

    @Override
    public boolean setBackupEnabled(String userId, boolean enabled) {
        if (userId == null || userId.isEmpty()) {
            return false;
        }
        synchronized (lock) {
            try {
                return enabled
                        ? storage.putStringSync(keyFor(userId), ENABLED)
                        : storage.removeSync(keyFor(userId)); // off is the absence of the flag
            } catch (RuntimeException e) {
                return false;
            }
        }
    }
}
