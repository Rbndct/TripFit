package com.itismob.s01.group01.tripfit.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.itismob.s01.group01.tripfit.prototype.InMemoryKeyValueStorage;

import org.junit.Before;
import org.junit.Test;

import java.util.Map;

public class BackupStatusStoreTest {

    private static final String USER = "user-a";
    private static final String OTHER = "user-b";
    private static final String TRIP = "11111111-1111-4111-8111-111111111111";
    private static final String TRIP_2 = "22222222-2222-4222-8222-222222222222";

    private InMemoryKeyValueStorage storage;
    private BackupStatusStore store;

    @Before
    public void setUp() {
        storage = new InMemoryKeyValueStorage();
        store = new PrefsBackupStatusStore(storage);
    }

    @Test
    public void unknownTrip_isNull() {
        assertNull(store.get(USER, TRIP));
        assertTrue(store.forUser(USER).isEmpty());
    }

    @Test
    public void backedUp_setsAttemptAndSuccessTimes() {
        store.record(USER, TRIP, TripBackupStatus.State.BACKED_UP, 1000L);

        assertEquals(new TripBackupStatus(TripBackupStatus.State.BACKED_UP, 1000L, 1000L),
                store.get(USER, TRIP));
    }

    @Test
    public void failure_keepsTheEarlierSuccessTime() {
        store.record(USER, TRIP, TripBackupStatus.State.BACKED_UP, 1000L);

        store.record(USER, TRIP, TripBackupStatus.State.FAILED_RETRY, 2000L);

        assertEquals(new TripBackupStatus(TripBackupStatus.State.FAILED_RETRY, 2000L, 1000L),
                store.get(USER, TRIP));
    }

    @Test
    public void pending_isNotAnAttempt() {
        store.record(USER, TRIP, TripBackupStatus.State.FAILED, 1000L);

        store.record(USER, TRIP, TripBackupStatus.State.PENDING, 5000L);

        assertEquals(new TripBackupStatus(TripBackupStatus.State.PENDING, 1000L, 0L),
                store.get(USER, TRIP));
    }

    @Test
    public void everyStateRoundTrips() {
        for (TripBackupStatus.State state : TripBackupStatus.State.values()) {
            store.record(USER, TRIP, state, 7L);
            assertEquals(state, new PrefsBackupStatusStore(storage).get(USER, TRIP).state);
        }
    }

    @Test
    public void usersAreIsolated() {
        store.record(USER, TRIP, TripBackupStatus.State.BACKED_UP, 1L);
        store.record(OTHER, TRIP_2, TripBackupStatus.State.TOO_LARGE, 2L);

        assertEquals(1, store.forUser(USER).size());
        assertNull(store.get(USER, TRIP_2));
        assertEquals(TripBackupStatus.State.TOO_LARGE, store.get(OTHER, TRIP_2).state);
    }

    @Test
    public void forget_removesOneTrip() {
        store.record(USER, TRIP, TripBackupStatus.State.BACKED_UP, 1L);
        store.record(USER, TRIP_2, TripBackupStatus.State.INVALID, 2L);

        store.forget(USER, TRIP);

        assertNull(store.get(USER, TRIP));
        assertEquals(TripBackupStatus.State.INVALID, store.get(USER, TRIP_2).state);
    }

    @Test
    public void clearUser_andDiscardOtherUsers() {
        store.record(USER, TRIP, TripBackupStatus.State.BACKED_UP, 1L);
        store.record(OTHER, TRIP_2, TripBackupStatus.State.BACKED_UP, 2L);

        store.discardOtherUsers(USER);
        assertTrue(store.forUser(OTHER).isEmpty());
        assertEquals(1, store.forUser(USER).size());

        store.clearUser(USER);
        assertTrue(store.forUser(USER).isEmpty());
    }

    @Test
    public void forUser_isAnUnmodifiableSnapshot() {
        store.record(USER, TRIP, TripBackupStatus.State.BACKED_UP, 1L);
        Map<String, TripBackupStatus> snapshot = store.forUser(USER);

        store.record(USER, TRIP_2, TripBackupStatus.State.BACKED_UP, 2L);

        assertEquals(1, snapshot.size());
        try {
            snapshot.clear();
            fail("snapshot must be unmodifiable");
        } catch (UnsupportedOperationException expected) {
            // ok
        }
    }

    @Test
    public void persistedForm_holdsIdsStatesAndTimesOnly() {
        store.record(USER, TRIP, TripBackupStatus.State.BACKED_UP, 1234L);

        String json = storage.getString("backup_status");

        assertTrue(json, json.contains("\"v\":1"));
        assertTrue(json, json.contains("BACKED_UP"));
        assertTrue(json, json.contains("1234"));
        assertFalse("no free-text fields", json.contains("title") || json.contains("name"));
    }

    @Test
    public void sharesTheBackupStateFile_underItsOwnKey() {
        BackupStateStore queue = new PrefsBackupStateStore(storage);

        queue.markDirty(USER, TRIP);
        store.record(USER, TRIP, TripBackupStatus.State.PENDING, 1L);

        assertTrue("queue survives the status write", queue.pending(USER).containsKey(TRIP));
        assertEquals(TripBackupStatus.State.PENDING, store.get(USER, TRIP).state);
    }

    @Test
    public void corruptOrWrongShapedData_readsAsEmpty() {
        storage.putStringSync("backup_status", "{not json");
        assertNull(store.get(USER, TRIP));

        storage.putStringSync("backup_status", "[1,2]");
        assertNull(store.get(USER, TRIP));

        storage.putStringSync("backup_status", "{\"v\":1,\"users\":{\"user-a\":null}}");
        assertTrue(store.forUser(USER).isEmpty());

        store.record(USER, TRIP, TripBackupStatus.State.BACKED_UP, 1L); // recovers
        assertEquals(TripBackupStatus.State.BACKED_UP, store.get(USER, TRIP).state);
    }

    @Test
    public void unknownStateName_andNewerVersion_areIgnored() {
        storage.putStringSync("backup_status",
                "{\"v\":1,\"users\":{\"user-a\":{\"" + TRIP + "\":{\"state\":\"FROM_THE_FUTURE\"}}}}");
        assertNull(store.get(USER, TRIP));

        storage.putStringSync("backup_status",
                "{\"v\":9,\"users\":{\"user-a\":{\"" + TRIP + "\":{\"state\":\"BACKED_UP\"}}}}");
        assertNull(store.get(USER, TRIP));
    }

    @Test
    public void writeThatDoesNotPersist_throws() {
        BackupStatusStore failing = new PrefsBackupStatusStore(new RejectingWrites());

        try {
            failing.record(USER, TRIP, TripBackupStatus.State.BACKED_UP, 1L);
            fail("expected BackupStorageException");
        } catch (BackupStorageException expected) {
            // ok
        }
    }

    private static final class RejectingWrites implements com.itismob.s01.group01.tripfit.prototype.KeyValueStorage {
        @Override
        public String getString(String key) {
            return null;
        }

        @Override
        public void putString(String key, String value) {
        }

        @Override
        public boolean putStringSync(String key, String value) {
            return false;
        }

        @Override
        public boolean removeSync(String key) {
            return false;
        }
    }
}
