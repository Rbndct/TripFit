package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

/** Reads the XML as text; Gradle runs unit tests with the module (app/) as working directory. */
public class BackupRulesTest {

    private static final String[] EXCLUDED = {
            EncryptedPrefsSessionStore.PREFS_FILE + ".xml",
            LocalOnlyPrefs.BACKUP_STATE_FILE + ".xml",
            LocalOnlyPrefs.BACKUP_SETTINGS_FILE + ".xml",
            LocalOnlyPrefs.CALENDAR_SYNC_FILE + ".xml"};

    private static String read(String name) throws IOException {
        File file = new File("src/main/res/xml/" + name);
        if (!file.exists()) file = new File("app/src/main/res/xml/" + name);
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
                .replaceAll("(?s)<!--.*?-->", "");
    }

    private static boolean excludes(String xmlSection, String file) {
        Matcher m = Pattern.compile("<exclude\\s+domain=\"sharedpref\"\\s+path=\"" + Pattern.quote(file) + "\"\\s*/>")
                .matcher(xmlSection);
        return m.find();
    }

    /** WorkManager's own database holds the job inputs (user and trip ids): device-bound. */
    private static final String[] WORK_DB = {
            "androidx.work.workdb", "androidx.work.workdb-wal", "androidx.work.workdb-shm"};

    private static boolean excludesDatabase(String xmlSection, String path) {
        return Pattern.compile("<exclude\\s+domain=\"database\"\\s+path=\"" + Pattern.quote(path)
                + "\"\\s*/>").matcher(xmlSection).find();
    }

    @Test
    public void backupRules_excludeTheWorkManagerDatabase() throws IOException {
        String xml = read("backup_rules.xml");
        for (String path : WORK_DB) assertTrue(path, excludesDatabase(xml, path));
    }

    @Test
    public void dataExtractionRules_excludeTheWorkManagerDatabaseFromCloudBackupAndDeviceTransfer()
            throws IOException {
        String xml = read("data_extraction_rules.xml");
        String cloud = section(xml, "cloud-backup");
        String transfer = section(xml, "device-transfer");
        for (String path : WORK_DB) {
            assertTrue("cloud " + path, excludesDatabase(cloud, path));
            assertTrue("transfer " + path, excludesDatabase(transfer, path));
        }
    }

    private static String section(String xml, String tag) {
        Matcher m = Pattern.compile("(?s)<" + tag + ">(.*?)</" + tag + ">").matcher(xml);
        assertTrue("missing <" + tag + ">", m.find());
        return m.group(1);
    }

    @Test
    public void backupRules_excludeSessionPrefsFile() throws IOException {
        String xml = read("backup_rules.xml");
        for (String file : EXCLUDED) assertTrue(file, excludes(xml, file));
    }

    @Test
    public void dataExtractionRules_excludeSessionPrefsFromCloudBackupAndDeviceTransfer() throws IOException {
        String xml = read("data_extraction_rules.xml");
        String cloud = section(xml, "cloud-backup");
        String transfer = section(xml, "device-transfer");
        for (String file : EXCLUDED) {
            assertTrue("cloud " + file, excludes(cloud, file));
            assertTrue("transfer " + file, excludes(transfer, file));
        }
    }

    /**
     * The guest-claim flag must travel with restored trip data: if it were excluded, a restore
     * onto a new device would re-open "claim all unowned trips" to whoever signs in first there.
     */
    @Test
    public void guestClaimFlag_isNotExcludedFromBackup() throws IOException {
        String file = PrefsGuestClaimStore.PREFS_FILE + ".xml";
        assertFalse(excludes(read("backup_rules.xml"), file));
        String extraction = read("data_extraction_rules.xml");
        assertFalse(excludes(section(extraction, "cloud-backup"), file));
        assertFalse(excludes(section(extraction, "device-transfer"), file));
    }

    /** The sample-user marker describes the restored sample document, so it travels with it. */
    @Test
    public void sampleUserMarker_isNotExcludedFromBackup() throws IOException {
        String file = PrefsSampleUserStore.PREFS_FILE + ".xml";
        assertFalse(excludes(read("backup_rules.xml"), file));
        String extraction = read("data_extraction_rules.xml");
        assertFalse(excludes(section(extraction, "cloud-backup"), file));
        assertFalse(excludes(section(extraction, "device-transfer"), file));
    }

    /** A consent flag restored onto another device would switch uploads on without that user's say. */
    @Test
    public void backupConsentFlag_isExcludedFromEveryBackupPath() throws IOException {
        String file = LocalOnlyPrefs.BACKUP_SETTINGS_FILE + ".xml";
        assertTrue("backup_rules", excludes(read("backup_rules.xml"), file));
        String extraction = read("data_extraction_rules.xml");
        assertTrue("cloud-backup", excludes(section(extraction, "cloud-backup"), file));
        assertTrue("device-transfer", excludes(section(extraction, "device-transfer"), file));
    }
}
