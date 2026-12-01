package com.itismob.s01.group01.tripfit.auth;

/**
 * Names of SharedPreferences files that must never leave the device (Keystore-bound or
 * device-specific). They must stay excluded in backup_rules.xml and data_extraction_rules.xml;
 * BackupRulesTest enforces that.
 */
public final class LocalOnlyPrefs {

    /** Preferences file holding the backup queue state. */
    public static final String BACKUP_STATE_FILE = "tripfit_backup_state";

    /**
     * Preferences file holding the per-user "Back up my trips" consent. A restored flag would turn
     * uploads on for an account on another device that never agreed.
     */
    public static final String BACKUP_SETTINGS_FILE = "tripfit_backup_settings";

    private LocalOnlyPrefs() {
    }
}
