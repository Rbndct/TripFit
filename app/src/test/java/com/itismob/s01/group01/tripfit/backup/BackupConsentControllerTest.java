package com.itismob.s01.group01.tripfit.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.prototype.InMemoryKeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class BackupConsentControllerTest {

    private static final String USER = "user-a";
    private static final String OTHER = "user-b";
    private static final String TRIP = "11111111-1111-4111-8111-111111111111";

    private final List<String> events = Collections.synchronizedList(new ArrayList<>());
    private volatile String signedIn;
    private volatile boolean refuseSettingsWrite;
    private PrefsBackupSettings settings;
    private BackupStateStore state;
    private BackupStatusStore status;
    private BackupConsentController controller;

    /** Logs every durable write, so the ORDER of persist, cancel and clear can be asserted. */
    private static final class LoggingStorage implements KeyValueStorage {
        private final InMemoryKeyValueStorage delegate = new InMemoryKeyValueStorage();
        private final String name;
        private final List<String> events;
        volatile boolean refuse;

        LoggingStorage(String name, List<String> events) {
            this.name = name;
            this.events = events;
        }

        @Override
        public String getString(String key) {
            return delegate.getString(key);
        }

        @Override
        public void putString(String key, String value) {
            delegate.putString(key, value);
        }

        @Override
        public boolean putStringSync(String key, String value) {
            if (refuse) {
                return false;
            }
            events.add(name + ":write");
            return delegate.putStringSync(key, value);
        }

        @Override
        public boolean removeSync(String key) {
            if (refuse) {
                return false;
            }
            events.add(name + ":write");
            return delegate.removeSync(key);
        }
    }

    private LoggingStorage settingsStorage;

    @Before
    public void setUp() {
        events.clear();
        signedIn = USER;
        settingsStorage = new LoggingStorage("settings", events);
        settings = new PrefsBackupSettings(settingsStorage);
        state = new PrefsBackupStateStore(new LoggingStorage("state", events));
        status = new PrefsBackupStatusStore(new LoggingStorage("status", events));
        BackupScheduler scheduler = new BackupScheduler() {
            @Override
            public void schedule(String userId, String tripId) {
                events.add("schedule:" + userId);
            }

            @Override
            public void scheduleFollowUp(String userId, String tripId) {
                events.add("followUp:" + userId);
            }

            @Override
            public void cancelAll(String userId) {
                events.add("cancelAll:" + userId);
            }

            @Override
            public void cancelEverything() {
                events.add("cancelEverything");
            }
        };
        controller = new BackupConsentController(() -> signedIn, settings,
                (userId, markAll, done) -> events.add("reconcile:" + userId + ":" + markAll),
                scheduler, state, status, Runnable::run, BackupLog.NONE);
    }

    private void seedQueueAndStatus() {
        state.markDirty(USER, TRIP);
        status.record(USER, TRIP, TripBackupStatus.State.PENDING, 1L);
        events.clear();
    }

    @Test
    public void enable_persistsThenReconcilesAll() {
        assertEquals(BackupConsentController.Result.ENABLED, controller.enable(USER, null));
        assertTrue(settings.isBackupEnabled(USER));
        assertEquals(java.util.Arrays.asList("settings:write", "reconcile:" + USER + ":true"), events);
    }

    @Test
    public void enable_persistFailureStaysOff_noReconcile() {
        settingsStorage.refuse = true;
        assertEquals(BackupConsentController.Result.PERSIST_FAILED, controller.enable(USER, null));
        assertFalse(settings.isBackupEnabled(USER));
        assertTrue("nothing may be queued when consent was not stored", events.isEmpty());
    }

    @Test
    public void disable_persistsFirstThenCancelsAndClears() {
        controller.enable(USER, null);
        seedQueueAndStatus();
        assertEquals(BackupConsentController.Result.DISABLED, controller.disable(USER));
        assertFalse(settings.isBackupEnabled(USER));
        assertEquals(java.util.Arrays.asList("settings:write", "cancelAll:" + USER,
                "cancelEverything", "state:write", "status:write"), events);
        assertTrue(state.pending(USER).isEmpty());
    }

    @Test
    public void disable_clearsStatusForUser() {
        controller.enable(USER, null);
        seedQueueAndStatus();
        status.record(OTHER, TRIP, TripBackupStatus.State.BACKED_UP, 2L);
        controller.disable(USER);
        assertNull(status.get(USER, TRIP));
        assertTrue(status.forUser(USER).isEmpty());
        assertEquals("another user's record is not this user's to clear", 1, status.forUser(OTHER).size());
    }

    @Test
    public void disable_isIdempotent() {
        controller.enable(USER, null);
        seedQueueAndStatus();
        assertEquals(BackupConsentController.Result.DISABLED, controller.disable(USER));
        assertEquals(BackupConsentController.Result.DISABLED, controller.disable(USER));
        assertFalse(settings.isBackupEnabled(USER));
        assertTrue(state.pending(USER).isEmpty());
        assertTrue(status.forUser(USER).isEmpty());
    }

    @Test
    public void disable_persistFailure_changesNothingAndSaysSo() {
        controller.enable(USER, null);
        seedQueueAndStatus();
        settingsStorage.refuse = true;
        assertEquals(BackupConsentController.Result.PERSIST_FAILED, controller.disable(USER));
        assertTrue("still on, so the queue must stay consistent with it", settings.isBackupEnabled(USER));
        assertTrue(events.isEmpty());
        assertEquals(1, state.pending(USER).size());
    }

    @Test
    public void wrongUser_refused() {
        assertEquals(BackupConsentController.Result.WRONG_USER, controller.enable(OTHER, null));
        assertEquals(BackupConsentController.Result.WRONG_USER, controller.disable(OTHER));
        assertFalse(settings.isBackupEnabled(OTHER));
        assertTrue(events.isEmpty());
    }

    @Test
    public void signedOut_refused() {
        signedIn = null;
        assertEquals(BackupConsentController.Result.SIGNED_OUT, controller.enable(USER, null));
        assertEquals(BackupConsentController.Result.SIGNED_OUT, controller.disable(USER));
        assertEquals(BackupConsentController.Result.SIGNED_OUT, controller.enable(null, null));
        assertFalse(settings.isBackupEnabled(USER));
        assertTrue(events.isEmpty());
    }

    @Test
    public void cleanupFault_isLoggedAndConsentStaysOff() {
        controller.enable(USER, null);
        RecordingBackupLog log = new RecordingBackupLog();
        BackupConsentController faulty = new BackupConsentController(() -> signedIn, settings,
                (userId, markAll, done) -> { },
                new BackupScheduler() {
                    @Override
                    public void schedule(String userId, String tripId) { }

                    @Override
                    public void scheduleFollowUp(String userId, String tripId) { }

                    @Override
                    public void cancelAll(String userId) {
                        throw new IllegalStateException("work manager down");
                    }

                    @Override
                    public void cancelEverything() { }
                }, state, status, Runnable::run, log);
        assertEquals(BackupConsentController.Result.DISABLED, faulty.disable(USER));
        assertFalse(settings.isBackupEnabled(USER));
        assertEquals(1, log.errors().size());
    }
}
