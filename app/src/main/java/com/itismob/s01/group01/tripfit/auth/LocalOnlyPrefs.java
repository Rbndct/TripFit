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

    /**
     * Preferences file mapping a user to the Google calendar the app created for them. A restored
     * id could point at a calendar the restored account never created on this device's grant.
     */
    public static final String CALENDAR_SYNC_FILE = "tripfit_calendar_sync";

    private LocalOnlyPrefs() {
    }
}
