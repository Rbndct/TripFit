package com.itismob.s01.group01.tripfit.backup;

/** Whether the user turned trip backup on. S8e supplies the real per-user setting. */
public interface BackupSettings {

    /** Backup stays off until the real per-user setting exists. */
    BackupSettings DISABLED = userId -> false;

    boolean isBackupEnabled(String userId);
}
