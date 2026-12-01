package com.itismob.s01.group01.tripfit.backup;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.prototype.InMemoryKeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;

import org.junit.Test;

public class PrefsBackupSettingsTest {

    private static final String A = "user-a";
    private static final String B = "user-b";

    /** In-memory storage whose reads can throw and whose durable writes can be refused or throw. */
    private static final class FlakyStorage implements KeyValueStorage {
        final InMemoryKeyValueStorage delegate = new InMemoryKeyValueStorage();
        volatile boolean throwOnRead;
        volatile boolean refuseWrites;
        volatile boolean throwOnWrite;

        @Override
        public String getString(String key) {
            if (throwOnRead) {
                throw new IllegalStateException("prefs unreadable");
            }
            return delegate.getString(key);
        }

        @Override
        public void putString(String key, String value) {
            delegate.putString(key, value);
        }

        @Override
        public boolean putStringSync(String key, String value) {
            if (throwOnWrite) {
                throw new IllegalStateException("disk full");
            }
            return !refuseWrites && delegate.putStringSync(key, value);
        }

        @Override
        public boolean removeSync(String key) {
            if (throwOnWrite) {
                throw new IllegalStateException("disk full");
            }
            return !refuseWrites && delegate.removeSync(key);
        }
    }

    @Test
    public void defaultsOff() {
        PrefsBackupSettings settings = new PrefsBackupSettings(new InMemoryKeyValueStorage());
        assertFalse(settings.isBackupEnabled(A));
    }

    @Test
    public void nullOrEmptyUser_isOffAndCannotBeEnabled() {
        PrefsBackupSettings settings = new PrefsBackupSettings(new InMemoryKeyValueStorage());
        assertFalse(settings.isBackupEnabled(null));
        assertFalse(settings.setBackupEnabled(null, true));
        assertFalse(settings.setBackupEnabled("", true));
        assertFalse(settings.isBackupEnabled(""));
    }

    @Test
    public void perUser_oneUsersConsentIsNotAnothers() {
        PrefsBackupSettings settings = new PrefsBackupSettings(new InMemoryKeyValueStorage());
        assertTrue(settings.setBackupEnabled(A, true));
        assertTrue(settings.isBackupEnabled(A));
        assertFalse(settings.isBackupEnabled(B));
        assertTrue(settings.setBackupEnabled(B, true));
        assertTrue(settings.setBackupEnabled(A, false));
        assertFalse(settings.isBackupEnabled(A));
        assertTrue(settings.isBackupEnabled(B));
    }

    @Test
    public void persistsAcrossInstances() {
        InMemoryKeyValueStorage storage = new InMemoryKeyValueStorage();
        new PrefsBackupSettings(storage).setBackupEnabled(A, true);
        assertTrue(new PrefsBackupSettings(storage).isBackupEnabled(A));
        new PrefsBackupSettings(storage).setBackupEnabled(A, false);
        assertFalse(new PrefsBackupSettings(storage).isBackupEnabled(A));
    }

    @Test
    public void storageFailureFailsClosed() {
        FlakyStorage storage = new FlakyStorage();
        PrefsBackupSettings settings = new PrefsBackupSettings(storage);
        settings.setBackupEnabled(A, true);
        storage.throwOnRead = true;
        assertFalse("an unreadable store reads as off", settings.isBackupEnabled(A));
    }

    @Test
    public void refusedWrite_reportsFalseAndLeavesTheSettingUnchanged() {
        FlakyStorage storage = new FlakyStorage();
        PrefsBackupSettings settings = new PrefsBackupSettings(storage);
        storage.refuseWrites = true;
        assertFalse(settings.setBackupEnabled(A, true));
        assertFalse(settings.isBackupEnabled(A));
        storage.refuseWrites = false;
        assertTrue(settings.setBackupEnabled(A, true));
        storage.refuseWrites = true;
        assertFalse("turning off must report that it did not persist",
                settings.setBackupEnabled(A, false));
        assertTrue(settings.isBackupEnabled(A));
    }

    @Test
    public void throwingWrite_isReportedAsFailureNotThrown() {
        FlakyStorage storage = new FlakyStorage();
        storage.throwOnWrite = true;
        assertFalse(new PrefsBackupSettings(storage).setBackupEnabled(A, true));
    }

    @Test
    public void corruptDataIsOff() {
        InMemoryKeyValueStorage storage = new InMemoryKeyValueStorage();
        PrefsBackupSettings settings = new PrefsBackupSettings(storage);
        settings.setBackupEnabled(A, true);
        // overwrite whatever was stored for the user with junk, whatever the key scheme is
        storage.putStringSync(PrefsBackupSettings.keyFor(A), "{not-a-flag");
        assertFalse(settings.isBackupEnabled(A));
        storage.putStringSync(PrefsBackupSettings.keyFor(A), "");
        assertFalse(settings.isBackupEnabled(A));
        storage.putStringSync(PrefsBackupSettings.keyFor(A), "TRUE ");
        assertFalse("only the exact flag value counts as consent", settings.isBackupEnabled(A));
    }

    @Test
    public void concurrentToggles_endInAConsistentState() throws Exception {
        PrefsBackupSettings settings = new PrefsBackupSettings(new InMemoryKeyValueStorage());
        Thread[] threads = new Thread[8];
        for (int i = 0; i < threads.length; i++) {
            final String user = "user-" + (i % 4);
            final boolean on = i % 2 == 0;
            threads[i] = new Thread(() -> {
                for (int n = 0; n < 200; n++) {
                    settings.setBackupEnabled(user, on);
                    settings.isBackupEnabled(user);
                }
            });
            threads[i].start();
        }
        for (Thread thread : threads) {
            thread.join();
        }
        // user-0 and user-4%4 pairs: i=0 (on) and i=4 (on) -> user-0 on; i=1 off, i=5 off -> user-1 off
        assertTrue(settings.isBackupEnabled("user-0"));
        assertFalse(settings.isBackupEnabled("user-1"));
    }
}
