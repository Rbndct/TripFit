package com.itismob.s01.group01.tripfit.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.prototype.InMemoryKeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class BackupTriggerTest {

    private static final String USER = "user-a";
    private static final String OTHER = "user-b";
    private static final String TRIP = "11111111-1111-4111-8111-111111111111";
    private static final String TRIP_2 = "22222222-2222-4222-8222-222222222222";
    private static final String TRIP_3 = "33333333-3333-4333-8333-333333333333";
    private static final String ITEM = "item-1";
    private static final long WAIT_SEC = 10;

    private static final class RecordingScheduler implements BackupScheduler {
        final List<String> scheduled = Collections.synchronizedList(new ArrayList<>());
        final AtomicInteger cancelEverythingCalls = new AtomicInteger();

        @Override
        public void schedule(String userId, String tripId) {
            scheduled.add(userId + "/" + tripId);
        }

        @Override
        public void scheduleFollowUp(String userId, String tripId) {
            scheduled.add("followUp/" + userId + "/" + tripId);
        }

        @Override
        public void cancelAll(String userId) {
            scheduled.add("cancel/" + userId);
        }

        @Override
        public void cancelEverything() {
            cancelEverythingCalls.incrementAndGet();
        }
    }

    /** Counts synchronous writes and can refuse them (a failed commit). */
    private static final class FlakyStorage implements KeyValueStorage {
        private final InMemoryKeyValueStorage delegate = new InMemoryKeyValueStorage();
        final AtomicInteger syncWrites = new AtomicInteger();
        volatile boolean rejectWrites;

        @Nullable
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
            syncWrites.incrementAndGet();
            return !rejectWrites && delegate.putStringSync(key, value);
        }

        @Override
        public boolean removeSync(String key) {
            return !rejectWrites && delegate.removeSync(key);
        }
    }

    private volatile String currentUser;
    private boolean enabled;
    private boolean owned;
    private final Map<String, String> itemTrips = new HashMap<>();
    private FlakyStorage storage;
    private BackupStateStore state;
    private RecordingScheduler scheduler;
    private RecordingBackupLog log;
    private BackupTrigger trigger;
    private final ExecutorService pool = Executors.newSingleThreadExecutor();

    @Before
    public void setUp() {
        currentUser = USER;
        enabled = true;
        owned = true;
        storage = new FlakyStorage();
        state = new PrefsBackupStateStore(storage);
        scheduler = new RecordingScheduler();
        log = new RecordingBackupLog();
        trigger = inline(() -> currentUser);
    }

    @After
    public void tearDown() {
        pool.shutdownNow();
    }

    private BackupTrigger inline(java.util.function.Supplier<String> user) {
        return new BackupTrigger(user, userId -> enabled, (tripId, userId) -> owned,
                itemTrips::get, state, scheduler, Runnable::run, log);
    }

    @Test
    public void signedOut_ignored() {
        currentUser = null;

        trigger.onTripChanged(TRIP);

        assertNothingHappened();
    }

    @Test
    public void backupDisabled_ignored() {
        enabled = false;

        trigger.onTripChanged(TRIP);

        assertNothingHappened();
    }

    @Test
    public void sampleTrip_ignored() {
        trigger.onTripChanged(SampleTripSeed.SEED_TRIP_ID);
        assertNothingHappened();
    }

    @Test
    public void nonUuidTrip_ignored() {
        trigger.onTripChanged("default");
        trigger.onTripChanged("");
        trigger.onTripChanged(null);
        assertNothingHappened();
    }

    @Test
    public void notOwnedByCurrentUser_ignored() {
        owned = false;

        trigger.onTripChanged(TRIP);

        assertNothingHappened();
    }

    @Test
    public void productionOwnershipDefault_deniesEverything() {
        assertFalse(BackupTrigger.OwnershipCheck.DENY_ALL.isOwnedBy(TRIP, USER));

        BackupTrigger production = new BackupTrigger(() -> USER, userId -> true,
                BackupTrigger.OwnershipCheck.DENY_ALL, itemTrips::get, state, scheduler,
                Runnable::run, log);
        production.onTripChanged(TRIP);
        production.markAllEligible(USER, Collections.singletonList(TRIP));

        assertNothingHappened();
    }

    @Test
    public void defaultSettings_areOff() {
        assertEquals(false, BackupSettings.DISABLED.isBackupEnabled(USER));
    }

    @Test
    public void eligible_marksDirtyAndSchedules() {
        trigger.onTripChanged(TRIP);

        assertEquals(1L, (long) state.pending(USER).get(TRIP));
        assertEquals(Collections.singletonList(USER + "/" + TRIP), scheduler.scheduled);
    }

    @Test
    public void tenRapidChanges_leaveOnePendingEntryWithHigherRevision() {
        trigger.onTripChanged(TRIP);
        long first = state.pending(USER).get(TRIP);

        for (int i = 0; i < 9; i++) {
            trigger.onTripChanged(TRIP);
        }

        assertEquals(1, state.pending(USER).size());
        assertTrue(state.pending(USER).get(TRIP) > first);
        assertEquals(10, scheduler.scheduled.size());
    }

    @Test
    public void itemChange_resolvesOwningTrip() {
        itemTrips.put(ITEM, TRIP);

        trigger.onItemDetailsChanged(ITEM);

        assertTrue(state.pending(USER).containsKey(TRIP));
        assertEquals(Collections.singletonList(USER + "/" + TRIP), scheduler.scheduled);
    }

    @Test
    public void itemWithNoTrip_ignored() {
        trigger.onItemDetailsChanged("unknown-item");
        trigger.onItemDetailsChanged(null);
        assertNothingHappened();
    }

    @Test
    public void itemOfSampleTrip_ignored() {
        itemTrips.put(ITEM, SampleTripSeed.SEED_TRIP_ID);

        trigger.onItemDetailsChanged(ITEM);

        assertNothingHappened();
    }

    @Test
    public void workRunsOnTheInjectedExecutor_notTheCallerThread() {
        List<Runnable> queued = new ArrayList<>();
        BackupTrigger deferred = new BackupTrigger(() -> USER, userId -> true,
                TestOwnership.ALLOW_ALL, itemTrips::get, state, scheduler, queued::add, log);

        deferred.onTripChanged(TRIP);
        deferred.onItemDetailsChanged(ITEM);
        deferred.markAllEligible(USER, Collections.singletonList(TRIP));
        deferred.onSessionEstablished();

        assertTrue("no disk work on the caller thread", state.pending(USER).isEmpty());
        assertEquals(4, queued.size());
        queued.forEach(Runnable::run);
        assertTrue(state.pending(USER).containsKey(TRIP));
    }

    // ---- logging, never data ----

    @Test
    public void faultInCollaborator_doesNotPropagate_andIsLoggedByClassOnly() {
        BackupTrigger broken = inline(() -> {
            throw new IllegalStateException("keystore unavailable for " + TRIP);
        });

        broken.onTripChanged(TRIP); // must not throw

        assertTrue(state.pending(USER).isEmpty());
        assertEquals(1, log.errors().size());
        assertEquals("IllegalStateException", BackupLog.describe(log.errors().get(0)));
        assertEquals(Collections.singletonList("BackupTrigger"), log.tags());
    }

    @Test
    public void faultInItemResolver_isGuardedAndLogged() {
        BackupTrigger broken = new BackupTrigger(() -> USER, userId -> true,
                TestOwnership.ALLOW_ALL, id -> {
                    throw new IllegalStateException("db closed");
                }, state, scheduler, Runnable::run, log);

        broken.onItemDetailsChanged(ITEM); // must not throw

        assertNothingHappened();
        assertEquals(1, log.errors().size());
    }

    @Test
    public void throwingLogSink_doesNotPropagate() {
        BackupTrigger loud = new BackupTrigger(() -> {
            throw new IllegalStateException("x");
        }, userId -> true, TestOwnership.ALLOW_ALL, itemTrips::get, state, scheduler,
                Runnable::run, (tag, error) -> {
                    throw new IllegalArgumentException("sink broke");
                });

        loud.onTripChanged(TRIP); // must not throw
    }

    // ---- persistence failure ----

    @Test
    public void markDirtyNotPersisted_doesNotSchedule_andIsLogged() {
        storage.rejectWrites = true;

        trigger.onTripChanged(TRIP);

        assertTrue("nothing may be scheduled for a change that was not recorded",
                scheduler.scheduled.isEmpty());
        assertEquals(1, log.errors().size());
        assertEquals("BackupStorageException", BackupLog.describe(log.errors().get(0)));
        storage.rejectWrites = false;
        assertTrue(state.pending(USER).isEmpty());
    }

    // ---- session changes ----

    @Test
    public void userChangesWhileHandling_clearsWhatItWrote_andDoesNotSchedule() {
        AtomicInteger reads = new AtomicInteger();
        // first read (the gate check) sees USER, the re-read after markDirty sees nobody
        BackupTrigger racing = inline(() -> reads.getAndIncrement() == 0 ? USER : null);

        racing.onTripChanged(TRIP);

        assertTrue("the queue entry written for the old user must be removed",
                state.pending(USER).isEmpty());
        assertTrue(scheduler.scheduled.isEmpty());
    }

    @Test
    public void signOutClear_cannotInterleaveWithAnInFlightChange() throws Exception {
        CountDownLatch inFlight = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger reads = new AtomicInteger();
        BackupTrigger gated = new BackupTrigger(() -> {
            if (reads.getAndIncrement() == 0) { // the change is mid-flight, session already read
                inFlight.countDown();
                await(release);
            }
            return USER;
        }, userId -> true, TestOwnership.ALLOW_ALL, itemTrips::get, state, scheduler, pool, log);

        gated.onTripChanged(TRIP);
        assertTrue(inFlight.await(WAIT_SEC, TimeUnit.SECONDS));
        ExecutorService caller = Executors.newSingleThreadExecutor();
        try {
            Future<Boolean> cleared = caller.submit(
                    () -> gated.clearAllUsers(WAIT_SEC, TimeUnit.SECONDS));
            Thread.sleep(100); // give a broken (non-serialised) clear the chance to finish early
            assertFalse("the clear must wait behind the in-flight change", cleared.isDone());

            release.countDown();

            assertTrue(cleared.get(WAIT_SEC, TimeUnit.SECONDS));
        } finally {
            caller.shutdownNow();
        }
        assertTrue("the queue must end empty, the change cannot re-add after the clear",
                state.pending(USER).isEmpty());
        assertEquals("the change ran first, then the clear cancelled",
                Arrays.asList(USER + "/" + TRIP, "cancel/" + USER), scheduler.scheduled);
    }

    @Test
    public void changeQueuedAfterSignOutClear_findsNoSession_andQueuesNothing() {
        trigger.onTripChanged(TRIP);
        assertTrue(trigger.clearAllUsers(WAIT_SEC, TimeUnit.SECONDS));
        currentUser = null; // the session was cleared before the hook ran

        trigger.onTripChanged(TRIP_2);

        assertTrue(state.pending(USER).isEmpty());
        assertEquals(Arrays.asList(USER + "/" + TRIP, "cancel/" + USER), scheduler.scheduled);
    }

    @Test
    public void clearAllUsers_clearsAndCancelsEveryUser() {
        state.markDirty(USER, TRIP);
        state.markDirty(OTHER, TRIP_2);

        assertTrue(trigger.clearAllUsers(WAIT_SEC, TimeUnit.SECONDS));

        assertTrue(state.users().isEmpty());
        assertTrue(scheduler.scheduled.contains("cancel/" + USER));
        assertTrue(scheduler.scheduled.contains("cancel/" + OTHER));
    }

    @Test
    public void clearAllUsers_timesOutWithoutBlockingForever_andStillRunsLater() {
        state.markDirty(USER, TRIP);
        List<Runnable> queued = new ArrayList<>();
        BackupTrigger stuck = new BackupTrigger(() -> USER, userId -> true,
                TestOwnership.ALLOW_ALL, itemTrips::get, state, scheduler, queued::add, log);

        assertFalse(stuck.clearAllUsers(50, TimeUnit.MILLISECONDS));

        assertFalse("not cleared yet", state.users().isEmpty());
        queued.forEach(Runnable::run);
        assertTrue("the queued clear still ran in order", state.users().isEmpty());
    }

    @Test
    public void clearAllUsers_faultIsReported_andReturnsFalse() {
        BackupStateStore broken = new PrefsBackupStateStore(storage);
        broken.markDirty(USER, TRIP);
        storage.rejectWrites = true;

        assertFalse(trigger.clearAllUsers(WAIT_SEC, TimeUnit.SECONDS));

        assertEquals(1, log.errors().size());
        assertEquals("BackupStorageException", BackupLog.describe(log.errors().get(0)));
    }

    @Test
    public void clearAllUsers_alsoCancelsEveryBackupJobByTag_evenWithNoQueuedUsers() {
        assertTrue(state.users().isEmpty()); // corrupted or empty state must not leave jobs behind

        assertTrue(trigger.clearAllUsers(WAIT_SEC, TimeUnit.SECONDS));

        assertEquals(1, scheduler.cancelEverythingCalls.get());
    }

    // ---- session established ----

    @Test
    public void sessionEstablished_alsoCancelsEveryBackupJobByTag() {
        trigger.onSessionEstablished();

        assertEquals(1, scheduler.cancelEverythingCalls.get());
    }

    @Test
    public void sessionEstablished_withoutASession_stillCancelsEveryBackupJobByTag() {
        currentUser = null;

        trigger.onSessionEstablished();

        assertEquals(1, scheduler.cancelEverythingCalls.get());
    }

    @Test
    public void sessionEstablished_discardsOtherUsersQueues_keepsTheNewUser() {
        state.markDirty(OTHER, TRIP_2);
        state.markDirty(USER, TRIP);

        trigger.onSessionEstablished();

        assertTrue(state.pending(OTHER).isEmpty());
        assertEquals(Collections.singleton(TRIP), state.pending(USER).keySet());
        assertEquals(Collections.singletonList("cancel/" + OTHER), scheduler.scheduled);
    }

    @Test
    public void sessionEstablished_runsBeforeAChangeQueuedAfterIt() throws Exception {
        state.markDirty(OTHER, TRIP_2);
        BackupTrigger real = new BackupTrigger(() -> USER, userId -> true,
                TestOwnership.ALLOW_ALL, itemTrips::get, state, scheduler, pool, log);

        real.onSessionEstablished();
        real.onTripChanged(TRIP);
        pool.submit(() -> { }).get(WAIT_SEC, TimeUnit.SECONDS); // drain the single thread

        assertEquals(new HashSet<>(Collections.singletonList(USER)), state.users());
        assertEquals(Arrays.asList("cancel/" + OTHER, USER + "/" + TRIP), scheduler.scheduled);
    }

    @Test
    public void sessionEstablished_withNoSession_discardsNothing() {
        state.markDirty(OTHER, TRIP_2);
        currentUser = null;

        trigger.onSessionEstablished();

        assertEquals(Collections.singleton(TRIP_2), state.pending(OTHER).keySet());
    }

    // ---- markAllEligible ----

    @Test
    public void markAllEligible_queuesAndSchedulesEachEligibleTrip_inOneWrite() {
        int before = storage.syncWrites.get();

        trigger.markAllEligible(USER, Arrays.asList(TRIP, TRIP_2, TRIP_3));

        assertEquals("one atomic write for all trips", before + 1, storage.syncWrites.get());
        assertEquals(new HashSet<>(Arrays.asList(TRIP, TRIP_2, TRIP_3)),
                state.pending(USER).keySet());
        assertEquals(Arrays.asList(USER + "/" + TRIP, USER + "/" + TRIP_2, USER + "/" + TRIP_3),
                scheduler.scheduled);
    }

    @Test
    public void markAllEligible_appliesEligibilityAndOwnershipPerTrip() {
        BackupTrigger selective = new BackupTrigger(() -> USER, userId -> true,
                (tripId, userId) -> !TRIP_2.equals(tripId), itemTrips::get, state, scheduler,
                Runnable::run, log);

        selective.markAllEligible(USER, Arrays.asList(TRIP, TRIP_2, SampleTripSeed.SEED_TRIP_ID,
                "default", null, TRIP, TRIP_3));

        assertEquals(new HashSet<>(Arrays.asList(TRIP, TRIP_3)), state.pending(USER).keySet());
        assertEquals(Arrays.asList(USER + "/" + TRIP, USER + "/" + TRIP_3), scheduler.scheduled);
    }

    @Test
    public void markAllEligible_needsConsent() {
        enabled = false;

        trigger.markAllEligible(USER, Arrays.asList(TRIP, TRIP_2));

        assertNothingHappened();
    }

    @Test
    public void markAllEligible_forSomeoneElseThanTheSignedInUser_isIgnored() {
        trigger.markAllEligible(OTHER, Collections.singletonList(TRIP));

        assertTrue(state.pending(OTHER).isEmpty());
        assertTrue(scheduler.scheduled.isEmpty());
    }

    @Test
    public void markAllEligible_signedOut_isIgnored() {
        currentUser = null;

        trigger.markAllEligible(USER, Collections.singletonList(TRIP));

        assertNothingHappened();
    }

    @Test
    public void markAllEligible_nothingEligible_writesNothing() {
        int before = storage.syncWrites.get();

        trigger.markAllEligible(USER, Arrays.asList("default", SampleTripSeed.SEED_TRIP_ID));
        trigger.markAllEligible(USER, Collections.emptyList());
        trigger.markAllEligible(USER, null);
        trigger.markAllEligible(null, Collections.singletonList(TRIP));

        assertEquals(before, storage.syncWrites.get());
        assertTrue(scheduler.scheduled.isEmpty());
    }

    @Test
    public void markAllEligible_notPersisted_schedulesNothing() {
        storage.rejectWrites = true;

        trigger.markAllEligible(USER, Arrays.asList(TRIP, TRIP_2));

        assertTrue(scheduler.scheduled.isEmpty());
        assertEquals(1, log.errors().size());
    }

    @Test
    public void markAllEligible_userChangesMidway_clearsAndSchedulesNothing() {
        AtomicInteger reads = new AtomicInteger();
        // gate check sees USER, the re-read after the write sees nobody
        BackupTrigger racing = inline(() -> reads.getAndIncrement() == 0 ? USER : null);

        racing.markAllEligible(USER, Arrays.asList(TRIP, TRIP_2));

        assertTrue(state.pending(USER).isEmpty());
        assertTrue(scheduler.scheduled.isEmpty());
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue("latch timed out", latch.await(WAIT_SEC, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    private void assertNothingHappened() {
        assertTrue(state.pending(USER).isEmpty());
        assertTrue(scheduler.scheduled.isEmpty());
    }
}
