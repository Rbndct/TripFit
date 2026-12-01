package com.itismob.s01.group01.tripfit.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.itismob.s01.group01.tripfit.prototype.InMemoryKeyValueStorage;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class BackupStateStoreTest {

    private static final String USER = "user-a";
    private static final String OTHER = "user-b";
    private static final String TRIP = "11111111-1111-4111-8111-111111111111";
    private static final String TRIP_2 = "22222222-2222-4222-8222-222222222222";

    private InMemoryKeyValueStorage storage;
    private BackupStateStore store;

    @Before
    public void setUp() {
        storage = new InMemoryKeyValueStorage();
        store = new PrefsBackupStateStore(storage);
    }

    @Test
    public void markDirty_returnsIncreasingRevisionsAndListsTripOnce() {
        long first = store.markDirty(USER, TRIP);
        long second = store.markDirty(USER, TRIP);

        assertTrue(second > first);
        assertEquals(Collections.singletonMap(TRIP, second), store.pending(USER));
    }

    @Test
    public void persistsAcrossInstances() {
        long revision = store.markDirty(USER, TRIP);

        BackupStateStore reopened = new PrefsBackupStateStore(storage);

        assertEquals(Collections.singletonMap(TRIP, revision), reopened.pending(USER));
        assertTrue(reopened.markDirty(USER, TRIP) > revision);
    }

    @Test
    public void compareAndClear_clearsWhenRevisionMatches() {
        long revision = store.markDirty(USER, TRIP);

        assertTrue(store.compareAndClear(USER, TRIP, revision));

        assertTrue(store.pending(USER).isEmpty());
    }

    @Test
    public void compareAndClear_keepsDirtyWhenRevisionAdvanced() {
        long uploaded = store.markDirty(USER, TRIP);
        long newer = store.markDirty(USER, TRIP); // edited while the upload was in flight

        assertEquals(false, store.compareAndClear(USER, TRIP, uploaded));

        assertEquals(Collections.singletonMap(TRIP, newer), store.pending(USER));
    }

    @Test
    public void revisionNeverRepeatsAfterAClear() {
        long first = store.markDirty(USER, TRIP);
        store.compareAndClear(USER, TRIP, first);

        long again = store.markDirty(USER, TRIP);

        assertTrue("a stale in-flight upload of the old revision must not clear the new edit",
                again > first);
        assertEquals(false, store.compareAndClear(USER, TRIP, first));
        assertEquals(Collections.singletonMap(TRIP, again), store.pending(USER));
    }

    @Test
    public void compareAndClear_forUnknownTrip_isFalse() {
        assertEquals(false, store.compareAndClear(USER, TRIP, 1L));
    }

    @Test
    public void perUserIsolation() {
        long a = store.markDirty(USER, TRIP);
        long b = store.markDirty(OTHER, TRIP_2);

        assertEquals(Collections.singletonMap(TRIP, a), store.pending(USER));
        assertEquals(Collections.singletonMap(TRIP_2, b), store.pending(OTHER));
        assertEquals(false, store.compareAndClear(OTHER, TRIP, a));
        assertEquals(1, store.pending(USER).size());
    }

    @Test
    public void corruptDataTreatedAsEmpty() {
        storage.putStringSync("backup_state", "{not json");

        assertTrue(store.pending(USER).isEmpty());
        long revision = store.markDirty(USER, TRIP);
        assertEquals(Collections.singletonMap(TRIP, revision), store.pending(USER));
    }

    @Test
    public void wrongShapedDataTreatedAsEmpty() {
        storage.putStringSync("backup_state", "[1,2,3]");
        assertTrue(store.pending(USER).isEmpty());

        storage.putStringSync("backup_state", "{\"users\":{\"user-a\":{\"pending\":\"x\"}}}");
        assertTrue(store.pending(USER).isEmpty());

        storage.putStringSync("backup_state", "{\"users\":{\"user-a\":null}}");
        assertTrue(store.pending(USER).isEmpty());
    }

    @Test
    public void discardOtherUsers_keepsOnlyTheCurrentUser() {
        long a = store.markDirty(USER, TRIP);
        store.markDirty(OTHER, TRIP_2);

        store.discardOtherUsers(USER);

        assertEquals(Collections.singletonMap(TRIP, a), store.pending(USER));
        assertTrue(store.pending(OTHER).isEmpty());
        assertEquals(new HashSet<>(Collections.singletonList(USER)), store.users());
    }

    @Test
    public void clearUser_removesOnlyThatUsersQueue() {
        store.markDirty(USER, TRIP);
        long b = store.markDirty(OTHER, TRIP_2);

        store.clearUser(USER);

        assertTrue(store.pending(USER).isEmpty());
        assertEquals(Collections.singletonMap(TRIP_2, b), store.pending(OTHER));
        assertEquals(new HashSet<>(Collections.singletonList(OTHER)), store.users());
    }

    @Test
    public void clearUser_keepsRevisions_soTheyNeverRepeat() {
        store.markDirty(USER, TRIP);
        long second = store.markDirty(USER, TRIP);

        store.clearUser(USER);
        long again = store.markDirty(USER, TRIP);

        assertTrue("a stale in-flight upload of an old revision must never match a new edit",
                again > second);
        assertEquals(false, store.compareAndClear(USER, TRIP, second));
        assertEquals(Collections.singletonMap(TRIP, again), store.pending(USER));
    }

    @Test
    public void clearUser_survivesReopen_withRevisionsKept() {
        long before = store.markDirty(USER, TRIP);
        store.clearUser(USER);

        BackupStateStore reopened = new PrefsBackupStateStore(storage);

        assertTrue(reopened.pending(USER).isEmpty());
        assertTrue(reopened.markDirty(USER, TRIP) > before);
    }

    @Test
    public void forgetTrip_dropsTheQueueEntryAndItsRevision() {
        store.markDirty(USER, TRIP);
        long keep = store.markDirty(USER, TRIP_2);

        store.forgetTrip(USER, TRIP);

        assertEquals(Collections.singletonMap(TRIP_2, keep), store.pending(USER));
        assertEquals("a forgotten trip starts over", 1L, store.markDirty(USER, TRIP));
    }

    @Test
    public void forgetTrip_afterAClear_prunesTheRetainedRevision() {
        store.markDirty(USER, TRIP);
        store.markDirty(USER, TRIP);
        store.clearUser(USER);

        store.forgetTrip(USER, TRIP);

        assertEquals(1L, store.markDirty(USER, TRIP));
    }

    @Test
    public void forgetTrip_unknownUserOrTrip_isANoOp() {
        SyncOnlyStorage counting = new SyncOnlyStorage();
        BackupStateStore strict = new PrefsBackupStateStore(counting);

        strict.forgetTrip(USER, TRIP);
        strict.markDirty(USER, TRIP);
        int writes = counting.syncWrites;
        strict.forgetTrip(USER, TRIP_2);
        strict.forgetTrip(OTHER, TRIP);

        assertEquals(writes, counting.syncWrites);
        assertTrue(strict.pending(USER).containsKey(TRIP));
    }

    @Test
    public void discardOtherUsers_dropsTheirRevisionsToo() {
        store.markDirty(OTHER, TRIP_2);
        store.markDirty(OTHER, TRIP_2);
        store.clearUser(OTHER); // revision-only record

        store.discardOtherUsers(USER);

        assertEquals("another account keeps no trace of its trips", 1L,
                store.markDirty(OTHER, TRIP_2));
    }

    @Test
    public void markAllDirty_marksEveryTripInOneWrite() {
        SyncOnlyStorage counting = new SyncOnlyStorage();
        BackupStateStore strict = new PrefsBackupStateStore(counting);

        Map<String, Long> revisions = strict.markAllDirty(USER, Arrays.asList(TRIP, TRIP_2));

        assertEquals(1, counting.syncWrites);
        Map<String, Long> expected = new LinkedHashMap<>();
        expected.put(TRIP, 1L);
        expected.put(TRIP_2, 1L);
        assertEquals(expected, revisions);
        assertEquals(expected, strict.pending(USER));
    }

    @Test
    public void markAllDirty_bumpsExistingRevisions_andSkipsNulls() {
        long first = store.markDirty(USER, TRIP);

        Map<String, Long> revisions = store.markAllDirty(USER, Arrays.asList(TRIP, null, TRIP_2));

        assertEquals(first + 1, (long) revisions.get(TRIP));
        assertEquals(2, revisions.size());
        assertEquals(revisions, store.pending(USER));
    }

    @Test
    public void markAllDirty_emptyOrNull_writesNothing() {
        SyncOnlyStorage counting = new SyncOnlyStorage();
        BackupStateStore strict = new PrefsBackupStateStore(counting);

        assertTrue(strict.markAllDirty(USER, Collections.emptyList()).isEmpty());
        assertTrue(strict.markAllDirty(USER, null).isEmpty());
        assertTrue(strict.markAllDirty(USER, Collections.singletonList(null)).isEmpty());

        assertEquals(0, counting.syncWrites);
    }

    @Test
    public void markAllDirty_isAllOrNothing_whenTheWriteFails() {
        RejectingStorage rejecting = new RejectingStorage();
        BackupStateStore failing = new PrefsBackupStateStore(rejecting);
        rejecting.reject = true;

        try {
            failing.markAllDirty(USER, Arrays.asList(TRIP, TRIP_2));
            fail("a write that did not persist must not look like success");
        } catch (BackupStorageException expected) {
            // ok
        }
        rejecting.reject = false;

        assertTrue("nothing was recorded", failing.pending(USER).isEmpty());
    }

    @Test
    public void everyMutation_throwsWhenTheWriteDoesNotPersist() {
        RejectingStorage rejecting = new RejectingStorage();
        BackupStateStore failing = new PrefsBackupStateStore(rejecting);
        long revision = failing.markDirty(USER, TRIP);
        failing.markDirty(OTHER, TRIP_2);
        rejecting.reject = true;

        assertThrowsStorage(() -> failing.markDirty(USER, TRIP_2));
        assertThrowsStorage(() -> failing.compareAndClear(USER, TRIP, revision));
        assertThrowsStorage(() -> failing.clearUser(USER));
        assertThrowsStorage(() -> failing.forgetTrip(USER, TRIP));
        assertThrowsStorage(() -> failing.discardOtherUsers(USER));

        rejecting.reject = false;
        assertEquals("the failed writes changed nothing",
                Collections.singletonMap(TRIP, revision), failing.pending(USER));
        assertEquals(Collections.singleton(TRIP_2), failing.pending(OTHER).keySet());
    }

    @Test
    public void persistedFormat_hasAVersionAndPinnedNames() {
        store.markDirty(USER, TRIP);

        String json = storage.getString("backup_state");

        assertTrue(json, json.contains("\"v\":1"));
        assertTrue(json, json.contains("\"users\""));
        assertTrue(json, json.contains("\"revisions\""));
        assertTrue(json, json.contains("\"pending\""));
    }

    @Test
    public void documentWithoutAVersion_isReadAsVersionOne() {
        storage.putStringSync("backup_state",
                "{\"users\":{\"user-a\":{\"revisions\":{\"" + TRIP + "\":4},\"pending\":[\"" + TRIP + "\"]}}}");

        assertEquals(Collections.singletonMap(TRIP, 4L), store.pending(USER));
    }

    @Test
    public void documentFromANewerVersion_isNotTrusted() {
        storage.putStringSync("backup_state",
                "{\"v\":2,\"users\":{\"user-a\":{\"revisions\":{\"" + TRIP + "\":4},\"pending\":[\"" + TRIP + "\"]}}}");

        assertTrue(store.pending(USER).isEmpty());
        assertFalse(store.users().contains(USER));
    }

    @Test
    public void usersListsOnlyUsersWithQueuedTrips() {
        store.markDirty(USER, TRIP);
        store.markDirty(OTHER, TRIP_2);
        store.clearUser(OTHER);

        assertEquals(Collections.singleton(USER), store.users());
    }

    @Test
    public void pending_returnsAnUnmodifiableSnapshot() {
        store.markDirty(USER, TRIP);
        Map<String, Long> snapshot = store.pending(USER);

        store.markDirty(USER, TRIP_2);

        assertEquals(1, snapshot.size());
        try {
            snapshot.put("x", 1L);
            throw new AssertionError("snapshot must be unmodifiable");
        } catch (UnsupportedOperationException expected) {
            // ok
        }
    }

    @Test
    public void writesAreSynchronous() {
        SyncOnlyStorage syncOnly = new SyncOnlyStorage();
        BackupStateStore strict = new PrefsBackupStateStore(syncOnly);

        long revision = strict.markDirty(USER, TRIP);
        strict.compareAndClear(USER, TRIP, revision);
        strict.markDirty(USER, TRIP_2);
        strict.clearUser(USER);

        assertTrue("state must be written with the synchronous calls only", syncOnly.syncWrites >= 4);
    }

    @Test
    public void concurrentMarkDirty_losesNoRevision() throws Exception {
        int threads = 8;
        int perThread = 50;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch done = new CountDownLatch(threads);
        for (int t = 0; t < threads; t++) {
            pool.execute(() -> {
                for (int i = 0; i < perThread; i++) {
                    store.markDirty(USER, TRIP);
                }
                done.countDown();
            });
        }
        assertTrue(done.await(20, TimeUnit.SECONDS));
        pool.shutdown();

        assertEquals((long) threads * perThread, (long) store.pending(USER).get(TRIP));
    }

    private static void assertThrowsStorage(Runnable action) {
        try {
            action.run();
            fail("expected BackupStorageException");
        } catch (BackupStorageException expected) {
            assertFalse("no ids in the message", expected.getMessage().contains("-"));
        }
    }

    /** Can refuse every synchronous write, like a SharedPreferences commit() that returned false. */
    private static final class RejectingStorage implements com.itismob.s01.group01.tripfit.prototype.KeyValueStorage {
        private final InMemoryKeyValueStorage delegate = new InMemoryKeyValueStorage();
        volatile boolean reject;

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
            return !reject && delegate.putStringSync(key, value);
        }

        @Override
        public boolean removeSync(String key) {
            return !reject && delegate.removeSync(key);
        }
    }

    /** Fails if the store uses the asynchronous write, which could lose the queue on process death. */
    private static final class SyncOnlyStorage implements com.itismob.s01.group01.tripfit.prototype.KeyValueStorage {
        private final InMemoryKeyValueStorage delegate = new InMemoryKeyValueStorage();
        int syncWrites;

        @Override
        public String getString(String key) {
            return delegate.getString(key);
        }

        @Override
        public void putString(String key, String value) {
            throw new AssertionError("asynchronous write used for backup state");
        }

        @Override
        public boolean putStringSync(String key, String value) {
            syncWrites++;
            return delegate.putStringSync(key, value);
        }

        @Override
        public boolean removeSync(String key) {
            syncWrites++;
            return delegate.removeSync(key);
        }
    }
}
