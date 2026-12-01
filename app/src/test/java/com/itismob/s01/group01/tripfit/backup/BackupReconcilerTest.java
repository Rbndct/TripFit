package com.itismob.s01.group01.tripfit.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.prototype.InMemoryKeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class BackupReconcilerTest {

    private static final String USER = "user-a";
    private static final String OTHER = "user-b";
    private static final String T1 = "11111111-1111-4111-8111-111111111111";
    private static final String T2 = "22222222-2222-4222-8222-222222222222";
    private static final String T3 = "33333333-3333-4333-8333-333333333333";
    private static final String T4 = "44444444-4444-4444-8444-444444444444";

    private final List<String> scheduled = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, String> owners = new HashMap<>();
    private List<String> listed;
    private volatile String sessionUser;
    private volatile boolean consent;
    private BackupStateStore state;
    private BackupStatusStore status;
    private BackupReconciler reconciler;

    @Before
    public void setUp() {
        scheduled.clear();
        owners.clear();
        sessionUser = USER;
        consent = true;
        state = new PrefsBackupStateStore(new InMemoryKeyValueStorage());
        status = new PrefsBackupStatusStore(new InMemoryKeyValueStorage());
        listed = new ArrayList<>();
        BackupScheduler scheduler = new BackupScheduler() {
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
                scheduled.add("cancelEverything");
            }
        };
        BackupTrigger trigger = new BackupTrigger(() -> sessionUser, userId -> consent,
                new TripOwnershipCheck(owners::get), itemId -> null, state, scheduler,
                Runnable::run, BackupLog.NONE);
        reconciler = new BackupReconciler(() -> sessionUser, userId -> consent, userId -> listed,
                trigger, state, status, scheduler, Runnable::run, BackupLog.NONE);
    }

    @Test
    public void reconcile_marksOwnedEligibleTripsAndSchedulesPending() {
        owners.put(T1, USER);
        owners.put(T2, USER);
        owners.put(T3, USER);
        listed = Arrays.asList(T1, T2, T3);
        state.markDirty(USER, T3); // pending from an earlier run whose work was lost

        reconciler.reconcile(USER, false);

        assertEquals(new HashSet<>(Arrays.asList(T1, T2, T3)), state.pending(USER).keySet());
        assertEquals(Arrays.asList(USER + "/" + T1, USER + "/" + T2, USER + "/" + T3),
                sortedSchedules());
    }

    @Test
    public void reconcile_skipsSampleAndOtherOwnersAndNullOwner() {
        owners.put(T1, USER);
        owners.put(T2, OTHER);
        owners.put(SampleTripSeed.SEED_TRIP_ID, null);
        // T3 has no owner at all
        listed = Arrays.asList(T1, SampleTripSeed.SEED_TRIP_ID, T2, T3, "not-a-uuid");

        reconciler.reconcile(USER, false);

        assertEquals(Collections.singleton(T1), state.pending(USER).keySet());
        // scheduling is idempotent (unique work), so a repeat for the same trip is harmless
        assertEquals(Collections.singleton(USER + "/" + T1), new HashSet<>(scheduled));
    }

    @Test
    public void reconcile_noSessionOrConsentOff_isNoop() {
        owners.put(T1, USER);
        listed = Collections.singletonList(T1);

        sessionUser = null;
        reconciler.reconcile(USER, false);
        sessionUser = OTHER; // a session for someone else is not this user's session
        reconciler.reconcile(USER, false);
        sessionUser = USER;
        consent = false;
        reconciler.reconcile(USER, false);

        assertTrue(state.pending(USER).isEmpty());
        assertTrue(scheduled.isEmpty());
    }

    @Test
    public void reconcile_discardsOtherUsersFirst() {
        owners.put(T1, USER);
        listed = Collections.singletonList(T1);
        state.markDirty(OTHER, T4);
        status.record(OTHER, T4, TripBackupStatus.State.FAILED, 5L);

        reconciler.reconcile(USER, false);

        assertTrue(state.pending(OTHER).isEmpty());
        assertNull(status.get(OTHER, T4));
        int cancel = scheduled.indexOf("cancel/" + OTHER);
        int first = scheduled.indexOf(USER + "/" + T1);
        assertTrue("other user's work must be cancelled", cancel >= 0);
        assertTrue("cancel comes before any schedule", cancel < first);
    }

    @Test
    public void reconcile_idempotent() {
        owners.put(T1, USER);
        owners.put(T2, USER);
        listed = Arrays.asList(T1, T2);

        reconciler.reconcile(USER, false);
        Map<String, Long> pendingOnce = new HashMap<>(state.pending(USER));
        Set<String> scheduledOnce = new HashSet<>(scheduled);
        reconciler.reconcile(USER, false);

        assertEquals("a second reconcile must not bump revisions", pendingOnce, state.pending(USER));
        assertEquals(scheduledOnce, new HashSet<>(scheduled));
    }

    private List<String> sortedSchedules() {
        List<String> sorted = new ArrayList<>();
        synchronized (scheduled) {
            for (String call : scheduled) {
                if (!call.startsWith("cancel")) {
                    sorted.add(call);
                }
            }
        }
        Collections.sort(sorted);
        return sorted;
    }

    private long backedUp(String tripId) {
        long revision = state.markDirty(USER, tripId);
        state.compareAndClear(USER, tripId, revision);
        status.record(USER, tripId, TripBackupStatus.State.BACKED_UP, 5L);
        return revision;
    }

    @Test
    public void backedUpTripKeepsItsRevisionAcrossTwoReconciles() {
        owners.put(T1, USER);
        owners.put(T2, USER);
        listed = Arrays.asList(T1, T2);
        long clean = backedUp(T1);
        // T2 changed since its last upload: still owed, so it is scheduled but never re-marked
        status.record(USER, T2, TripBackupStatus.State.BACKED_UP, 5L);
        long owed = state.markDirty(USER, T2);

        reconciler.reconcile(USER, false);
        reconciler.reconcile(USER, false);

        assertEquals(Collections.singletonMap(T2, owed), state.pending(USER));
        assertEquals("the clean trip's next revision proves it was never marked", clean + 1,
                state.markDirty(USER, T1));
        assertEquals(Arrays.asList(USER + "/" + T2, USER + "/" + T2), sortedSchedules());
    }

    @Test
    public void tooLargeTripStaysUnscheduled() {
        owners.put(T1, USER);
        owners.put(T2, USER);
        listed = Arrays.asList(T1, T2);
        long tooLarge = state.markDirty(USER, T1); // terminal outcomes keep the trip dirty
        status.record(USER, T1, TripBackupStatus.State.TOO_LARGE, 5L);
        backedUp(T2);
        status.record(USER, T2, TripBackupStatus.State.INVALID, 6L);

        reconciler.reconcile(USER, false);
        reconciler.reconcile(USER, false);

        assertEquals(Collections.emptyList(), sortedSchedules());
        assertEquals(Collections.singletonMap(T1, tooLarge), state.pending(USER));
    }

    @Test
    public void failedAndPendingAndUnrecordedTripsAreMarkedAndScheduled() {
        owners.put(T1, USER);
        owners.put(T2, USER);
        owners.put(T3, USER);
        owners.put(T4, USER);
        listed = Arrays.asList(T1, T2, T3, T4);
        status.record(USER, T1, TripBackupStatus.State.FAILED, 5L);
        status.record(USER, T2, TripBackupStatus.State.FAILED_RETRY, 5L);
        status.record(USER, T3, TripBackupStatus.State.PENDING, 5L);
        // T4 has no status record at all

        reconciler.reconcile(USER, false);

        assertEquals(new HashSet<>(Arrays.asList(T1, T2, T3, T4)), state.pending(USER).keySet());
        assertEquals(Arrays.asList(USER + "/" + T1, USER + "/" + T2, USER + "/" + T3,
                USER + "/" + T4), sortedSchedules());
    }

    @Test
    public void markAllTrue_marksEverything() {
        owners.put(T1, USER);
        owners.put(T2, USER);
        owners.put(T3, USER);
        owners.put(T4, USER);
        listed = Arrays.asList(T1, T2, T3, T4);
        backedUp(T1);
        status.record(USER, T2, TripBackupStatus.State.TOO_LARGE, 5L);
        status.record(USER, T3, TripBackupStatus.State.INVALID, 5L);

        reconciler.reconcile(USER, true);

        assertEquals(new HashSet<>(Arrays.asList(T1, T2, T3, T4)), state.pending(USER).keySet());
        assertEquals(Arrays.asList(USER + "/" + T1, USER + "/" + T2, USER + "/" + T3,
                USER + "/" + T4), sortedSchedules());
    }

    @Test
    public void noDoubleScheduling() {
        owners.put(T1, USER);
        owners.put(T2, USER);
        owners.put(T4, USER);
        listed = Arrays.asList(T1, T2, T4);
        state.markDirty(USER, T2); // already pending and owned
        state.markDirty(USER, T3); // pending, but T3 is not owned by the user

        reconciler.reconcile(USER, true);

        assertEquals("each owned trip once, the unowned one never",
                Arrays.asList(USER + "/" + T1, USER + "/" + T2, USER + "/" + T4), sortedSchedules());

        scheduled.clear();
        reconciler.reconcile(USER, false);

        assertEquals("one schedule per pending owned trip per reconcile",
                Arrays.asList(USER + "/" + T1, USER + "/" + T2, USER + "/" + T4), sortedSchedules());
    }

    @Test
    public void markAllFalse_marksAndSchedulesAnUnrecordedTripExactlyOnce() {
        owners.put(T1, USER);
        listed = Collections.singletonList(T1);

        reconciler.reconcile(USER, false);

        assertEquals(Collections.singletonList(USER + "/" + T1), sortedSchedules());
    }

    @Test
    public void reconcile_whenDoneRunsAfterTheQueueIsMarkedAndScheduled() {
        owners.put(T1, USER);
        listed = Arrays.asList(T1);
        List<String> seen = new ArrayList<>();
        reconciler.reconcile(USER, true, () -> {
            seen.add("pending=" + state.pending(USER).size());
            seen.add("scheduled=" + sortedSchedules().size());
        });
        assertEquals(Arrays.asList("pending=1", "scheduled=1"), seen);
    }

    @Test
    public void reconcile_whenDoneAlsoRunsWhenThereIsNoConsent() {
        consent = false;
        owners.put(T1, USER);
        listed = Arrays.asList(T1);
        int[] calls = {0};
        reconciler.reconcile(USER, true, () -> calls[0]++);
        assertEquals(1, calls[0]);
        assertTrue(state.pending(USER).isEmpty());
    }

    private BackupReconciler reconcilerOn(java.util.concurrent.Executor executor) {
        BackupScheduler none = new BackupScheduler() {
            @Override
            public void schedule(String userId, String tripId) { }

            @Override
            public void scheduleFollowUp(String userId, String tripId) { }

            @Override
            public void cancelAll(String userId) { }

            @Override
            public void cancelEverything() { }
        };
        BackupTrigger trigger = new BackupTrigger(() -> sessionUser, userId -> consent,
                new TripOwnershipCheck(owners::get), itemId -> null, state, none,
                Runnable::run, BackupLog.NONE);
        return new BackupReconciler(() -> sessionUser, userId -> consent, userId -> listed,
                trigger, state, status, none, executor, BackupLog.NONE);
    }

    @Test
    public void whenDone_runsExactlyOnce_forNullUser() {
        int[] calls = {0};
        reconciler.reconcile(null, true, () -> calls[0]++);
        assertEquals(1, calls[0]);
    }

    @Test
    public void whenDone_runsExactlyOnce_forAnotherUsersSession() {
        sessionUser = OTHER;
        int[] calls = {0};
        reconciler.reconcile(USER, true, () -> calls[0]++);
        assertEquals(1, calls[0]);
    }

    @Test
    public void whenDone_runsExactlyOnce_whenTheExecutorRejectsEverything() {
        BackupReconciler rejecting = reconcilerOn(task -> {
            throw new java.util.concurrent.RejectedExecutionException("shut down");
        });
        int[] calls = {0};
        rejecting.reconcile(USER, true, () -> calls[0]++);
        assertEquals(1, calls[0]);
    }

    @Test
    public void whenDone_runsExactlyOnce_whenTheExecutorRejectsLaterTasks() {
        int[] accepted = {0};
        BackupReconciler partial = reconcilerOn(task -> {
            if (accepted[0]++ >= 1) {
                throw new java.util.concurrent.RejectedExecutionException("full");
            }
            task.run();
        });
        owners.put(T1, USER);
        listed = Arrays.asList(T1);
        int[] calls = {0};
        partial.reconcile(USER, true, () -> calls[0]++);
        assertEquals(1, calls[0]);
    }

    @Test
    public void whenDone_runsExactlyOnce_whenReconcilingFaults() {
        listed = null; // the owned-trips lookup then throws
        owners.put(T1, USER);
        int[] calls = {0};
        reconciler.reconcile(USER, true, () -> calls[0]++);
        assertEquals(1, calls[0]);
    }

    @Test
    public void whenDone_aFaultingCallbackDoesNotRunTwice() {
        owners.put(T1, USER);
        listed = Arrays.asList(T1);
        int[] calls = {0};
        reconciler.reconcile(USER, true, () -> {
            calls[0]++;
            throw new IllegalStateException("callback fault");
        });
        assertEquals(1, calls[0]);
    }
}
