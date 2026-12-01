package com.itismob.s01.group01.tripfit.prototype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.auth.PrefsSampleUserStore;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;

public class SampleTripUserSwitchTest {

    private static final String SEED = SampleTripSeed.SEED_TRIP_ID;

    private final List<Throwable> logged = new ArrayList<>();
    private final List<Runnable> queued = new ArrayList<>();
    private final Executor deferred = queued::add;
    private PrototypeStore store;
    private InMemoryKeyValueStorage markerStorage;
    private PrefsSampleUserStore marker;
    private String currentUser;
    private int roomRuns;
    private boolean roomFails;

    private final SampleTripReset.SampleRows rows = () -> {
        roomRuns++;
        if (roomFails) {
            throw new IllegalStateException("db locked: secret trip");
        }
        return new SampleTripReset.Restored(Collections.<String>emptyList(),
                Collections.<String, ItemDetails>emptyMap());
    };

    private SampleTripUserSwitch guard(PrototypeStore forStore, PrefsSampleUserStore forMarker) {
        return new SampleTripUserSwitch(() -> currentUser,
                new SampleTripReset(forStore, rows, (tag, error) -> logged.add(error)),
                forMarker, deferred, (tag, error) -> logged.add(error));
    }

    private SampleTripUserSwitch guard() {
        return guard(store, marker);
    }

    private void runQueued() {
        List<Runnable> now = new ArrayList<>(queued);
        queued.clear();
        now.forEach(Runnable::run);
    }

    private void aUserEditsTheSample() {
        store.setMeta(SEED, new TripMeta("Manila", "Edited", 5, "USD", "2027-01-01"));
        store.addCompanion(SEED, "Bob");
    }

    @Before
    public void setUp() {
        store = PrototypeStore.forStorage(new InMemoryKeyValueStorage());
        SampleTripSeed.seedStoreState(store);
        markerStorage = new InMemoryKeyValueStorage();
        marker = new PrefsSampleUserStore(markerStorage);
        currentUser = "user-b";
    }

    @Test
    public void differentUserEstablished_resetsTheSample_offTheCallingThread() {
        marker.markSampleUser("user-a");
        aUserEditsTheSample();

        guard().onSessionEstablished();

        assertEquals("nothing runs on the notifying thread", 0, roomRuns);
        runQueued();
        assertEquals(1, roomRuns);
        assertEquals("Tokyo", store.meta(SEED).getCity());
        assertTrue(store.members(SEED).contains("Alex (sample)"));
        assertEquals("user-b", marker.lastSampleUser());
    }

    @Test
    public void sameUserEstablished_doesNotResetAndKeepsTheirEdits() {
        marker.markSampleUser("user-b");
        aUserEditsTheSample();

        guard().onSessionEstablished();
        runQueued();

        assertEquals(0, roomRuns);
        assertEquals("Manila", store.meta(SEED).getCity());
    }

    @Test
    public void noMarkerYet_resetsOnTheFirstSignIn() {
        aUserEditsTheSample();
        assertNull(marker.lastSampleUser());

        guard().resetIfUserChanged();
        runQueued();

        assertEquals(1, roomRuns);
        assertEquals("Tokyo", store.meta(SEED).getCity());
        assertEquals("user-b", marker.lastSampleUser());
    }

    @Test
    public void signedOut_doesNothing() {
        currentUser = null;
        aUserEditsTheSample();

        guard().resetIfUserChanged();
        runQueued();

        assertEquals(0, roomRuns);
        assertNull(marker.lastSampleUser());
        assertEquals("Manila", store.meta(SEED).getCity());
    }

    @Test
    public void roomFailure_leavesTheMarkerUnchanged_andTheNextEventRetries() {
        marker.markSampleUser("user-a");
        aUserEditsTheSample();
        roomFails = true;
        SampleTripUserSwitch guard = guard();

        guard.onSessionEstablished();
        runQueued();

        assertEquals("user-a", marker.lastSampleUser());
        assertEquals(1, logged.size()); // reported once, by the reset (class name only)

        roomFails = false;
        guard.resetIfUserChanged(); // next launch
        runQueued();

        assertEquals(2, roomRuns);
        assertEquals("user-b", marker.lastSampleUser());
    }

    @Test
    public void storeFailure_leavesTheMarkerUnchanged_andNeverStartsRoom() {
        marker.markSampleUser("user-a");
        FaultyStorage storage = new FaultyStorage();
        storage.throwOnPut = true;
        PrototypeStore broken = PrototypeStore.forStorage(storage);

        guard(broken, marker).onSessionEstablished();
        runQueued();

        assertEquals("user-a", marker.lastSampleUser());
        assertEquals(0, roomRuns);
        assertEquals(1, logged.size());
    }

    @Test
    public void markerWriteFailure_isReportedAndRetriedNextTime() {
        FaultyStorage refusingDisk = new FaultyStorage();
        refusingDisk.refuseSync = true;
        PrefsSampleUserStore refusing = new PrefsSampleUserStore(refusingDisk);
        SampleTripUserSwitch guard = guard(store, refusing);

        guard.onSessionEstablished();
        runQueued();
        guard.onSessionEstablished();
        runQueued();

        assertEquals("the (idempotent) reset is attempted again", 2, roomRuns);
        assertNull(refusing.lastSampleUser());
        assertEquals(2, logged.size());
    }

    @Test
    public void userSwitchesBackAndForth_resetsOnEveryChange() {
        SampleTripUserSwitch guard = guard();
        guard.onSessionEstablished();
        runQueued();
        currentUser = "user-c";
        guard.onSessionEstablished();
        runQueued();
        guard.onSessionEstablished(); // same user again
        runQueued();

        assertEquals(2, roomRuns);
        assertEquals("user-c", marker.lastSampleUser());
    }

    @Test
    public void sessionLookupFailure_isReportedAndChangesNothing() {
        aUserEditsTheSample();
        SampleTripUserSwitch guard = new SampleTripUserSwitch(() -> {
            throw new IllegalStateException("keystore unavailable");
        }, new SampleTripReset(store, rows, null), marker, deferred, (tag, error) -> logged.add(error));

        guard.resetIfUserChanged();
        runQueued();

        assertEquals(0, roomRuns);
        assertNull(marker.lastSampleUser());
        assertEquals(1, logged.size());
    }

    @Test
    public void markerStore_roundTripsAndTreatsEmptyAsNone() {
        assertNull(marker.lastSampleUser());
        marker.markSampleUser("user-a");
        assertEquals("user-a", marker.lastSampleUser());
        markerStorage.putString(PrefsSampleUserStore.KEY_LAST_SAMPLE_USER, "");
        assertNull(marker.lastSampleUser());
    }
}
