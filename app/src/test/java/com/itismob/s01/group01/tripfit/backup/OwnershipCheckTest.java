package com.itismob.s01.group01.tripfit.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.prototype.InMemoryKeyValueStorage;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/** The production ownership check: a trip is the user's only when its recorded owner is that user. */
public class OwnershipCheckTest {

    private static final String TRIP = "11111111-1111-4111-8111-111111111111";

    private final Map<String, String> owners = new HashMap<>();
    private final TripOwnershipCheck check = new TripOwnershipCheck(owners::get);

    @Test
    public void ownedByTheSignedInUser_isOwned() {
        owners.put(TRIP, "user-a");

        assertTrue(check.isOwnedBy(TRIP, "user-a"));
    }

    @Test
    public void ownedBySomeoneElse_isNotOwned() {
        owners.put(TRIP, "user-b");

        assertFalse(check.isOwnedBy(TRIP, "user-a"));
    }

    @Test
    public void guestTripWithNoOwner_isNotOwnedByAnyone() {
        owners.put(TRIP, null);

        assertFalse(check.isOwnedBy(TRIP, "user-a"));
    }

    @Test
    public void unknownTrip_isNotOwned() {
        assertFalse(check.isOwnedBy(TRIP, "user-a"));
    }

    @Test
    public void nullArguments_areNotOwned() {
        owners.put(TRIP, "user-a");

        assertFalse(check.isOwnedBy(null, "user-a"));
        assertFalse(check.isOwnedBy(TRIP, null));
    }

    @Test
    public void userIdsAreComparedExactly() {
        owners.put(TRIP, "User-A");

        assertFalse(check.isOwnedBy(TRIP, "user-a"));
    }

    @Test
    public void lookupFault_propagates_soTheTriggerQueuesNothing() {
        TripOwnershipCheck failing = new TripOwnershipCheck(id -> {
            throw new IllegalStateException("db closed");
        });

        assertThrows(IllegalStateException.class, () -> failing.isOwnedBy(TRIP, "user-a"));
    }

    private static final class RecordingScheduler implements BackupScheduler {
        final java.util.List<String> scheduled = new java.util.ArrayList<>();

        @Override
        public void schedule(String userId, String tripId) {
            scheduled.add(userId + "/" + tripId);
        }

        @Override
        public void scheduleFollowUp(String userId, String tripId) {
        }

        @Override
        public void cancelAll(String userId) {
        }

        @Override
        public void cancelEverything() {
        }
    }

    private BackupTrigger triggerFor(BackupStateStore state, RecordingScheduler scheduler) {
        return new BackupTrigger(() -> "user-a", userId -> true, check, itemId -> null, state,
                scheduler, Runnable::run, BackupLog.NONE);
    }

    @Test
    public void wiredIntoTheTrigger_aTripOfAnotherUserIsNeverQueued() {
        owners.put(TRIP, "user-b");
        BackupStateStore state = new PrefsBackupStateStore(new InMemoryKeyValueStorage());
        RecordingScheduler scheduler = new RecordingScheduler();

        triggerFor(state, scheduler).onTripChanged(TRIP);

        assertTrue(scheduler.scheduled.isEmpty());
        assertTrue(state.pending("user-a").isEmpty());
    }

    @Test
    public void wiredIntoTheTrigger_theSignedInUsersTripIsQueued() {
        owners.put(TRIP, "user-a");
        BackupStateStore state = new PrefsBackupStateStore(new InMemoryKeyValueStorage());
        RecordingScheduler scheduler = new RecordingScheduler();

        triggerFor(state, scheduler).onTripChanged(TRIP);

        assertEquals(java.util.Collections.singletonList("user-a/" + TRIP), scheduler.scheduled);
        assertTrue(state.pending("user-a").containsKey(TRIP));
    }
}
