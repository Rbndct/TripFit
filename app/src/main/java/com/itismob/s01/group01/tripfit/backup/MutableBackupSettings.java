package com.itismob.s01.group01.tripfit.backup;

/** The consent setting with a durable write, for the code that changes it (the consent controller). */
public interface MutableBackupSettings extends BackupSettings {

    /**
     * Stores the choice and blocks until it is on disk (not for the main thread).
     *
     * @return true only when the new value was persisted; false leaves the old value in force
     */
    boolean setBackupEnabled(String userId, boolean enabled);
}
