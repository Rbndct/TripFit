package com.itismob.s01.group01.tripfit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.itismob.s01.group01.tripfit.auth.PrefsSampleUserStore;
import com.itismob.s01.group01.tripfit.auth.Session;
import com.itismob.s01.group01.tripfit.data.local.TripFitDatabase;
import com.itismob.s01.group01.tripfit.data.local.entity.ItineraryItemEntity;
import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;
import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The account wiring of {@link TripFitApp} itself (not a hand-built repository): the guest claim,
 * the in-memory current user and the sample reset on a user switch, all through the real session
 * events, on the app's own database and executors.
 */
@RunWith(AndroidJUnit4.class)
public class AccountScopingWiringTest {

    private static final long WAIT_MS = 10_000L;
    private static final String SAMPLE = SampleTripSeed.SEED_TRIP_ID;

    private final List<String> createdTrips = new ArrayList<>();
    private TripFitDatabase database;
    private String userA;
    private String userB;

    private static TripFitTestApp app() {
        return (TripFitTestApp) ApplicationProvider.getApplicationContext();
    }

    private static Session session(String userId) {
        return new Session("access", "refresh", 9_999_999_999L, userId, userId + "@example.test");
    }

    @Before
    public void setUp() {
        app().resetForTest();
        database = TripFitDatabase.getInstance(app());
        userA = "wiring-a-" + UUID.randomUUID();
        userB = "wiring-b-" + UUID.randomUUID();
    }

    @After
    public void tearDown() {
        for (String id : createdTrips) {
            database.getOpenHelper().getWritableDatabase()
                    .execSQL("DELETE FROM trips WHERE id = ?", new Object[]{id});
        }
        app().resetForTest();
    }

    private String insertTrip(String owner) {
        String id = UUID.randomUUID().toString();
        database.tripDao().insert(new TripEntity(id, owner, "Wiring trip", null, null, null, null));
        createdTrips.add(id);
        return id;
    }

    private static void sessionStarts(Session session) {
        app().storeSessionWithoutUserUpdate(session);
        app().sessionEvents().notifySessionEstablished(); // what AuthRepository does after sign-in
        assertTrue("auth work did not finish", app().awaitAuthIdle(WAIT_MS));
    }

    private List<String> visibleTripIds() throws InterruptedException {
        List<TripEntity> trips = observeOnce(app().getTripRepository().observeTrips());
        List<String> ids = new ArrayList<>();
        for (TripEntity trip : trips) {
            ids.add(trip.getId());
        }
        return ids;
    }

    // ---- guest claim ----

    @Test
    public void guestTrip_isClaimedWhenAStoredSessionStarts_andVisibleOnlyToThatUser() throws Exception {
        String guestTrip = insertTrip(null);
        assertFalse("hidden before anyone claims it", visibleToNobodyYet(guestTrip));

        sessionStarts(session(userA));

        assertEquals(userA, database.tripDao().ownerOf(guestTrip));
        assertTrue("the claiming user sees it", visibleTripIds().contains(guestTrip));
        sessionStarts(session(userB));
        assertFalse("another user never does", visibleTripIds().contains(guestTrip));
    }

    private boolean visibleToNobodyYet(String tripId) throws InterruptedException {
        app().setSession(session(userA)); // signed in, but the claim has not run for this reset
        return visibleTripIds().contains(tripId);
    }

    // ---- the in-memory current user follows the session events ----

    @Test
    public void sessionEstablished_updatesTheUserTripReadsUse() throws Exception {
        String tripA = insertTrip(userA);

        sessionStarts(session(userA));
        assertEquals(userA, app().currentUser().get());
        assertTrue(visibleTripIds().contains(tripA));

        sessionStarts(session(userB));
        assertEquals(userB, app().currentUser().get());
        assertFalse(visibleTripIds().contains(tripA));
    }

    @Test
    public void deadSession_signsTheReadsOut() throws Exception {
        String tripA = insertTrip(userA);
        sessionStarts(session(userA));
        assertTrue(visibleTripIds().contains(tripA));

        app().sessionEvents().notifySessionInvalidated();

        assertNull(app().currentUser().get());
        assertFalse("only the sample is left", visibleTripIds().contains(tripA));
    }

    @Test
    public void signOut_signsTheReadsOutAtOnce() throws Exception {
        String tripA = insertTrip(userA);
        sessionStarts(session(userA));
        CountDownLatch done = new CountDownLatch(1);

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() ->
                app().signOutCoordinator().signOut(result -> done.countDown()));

        assertTrue(done.await(WAIT_MS, TimeUnit.MILLISECONDS));
        assertNull(app().currentUser().get());
        assertFalse(visibleTripIds().contains(tripA));
    }

    // ---- sample trip safety across a dead-session switch ----

    @Test
    public void sample_isResetWhenADifferentUserSessionStarts() throws Exception {
        sessionStarts(session(userA)); // A is the last sample user
        String extraStop = addStopToSample();

        sessionStarts(session(userB)); // A's session died; B signs in: no sign-out hook ran

        assertEquals("the sample was reset for B", 0, database.itineraryItemDao()
                .itemIdsSync(SAMPLE).stream().filter(extraStop::equals).count());
        assertEquals(userB, new PrefsSampleUserStore(app().sampleUserStorageForTest()).lastSampleUser());
    }

    @Test
    public void sample_isKeptWhenTheSameUserSignsInAgain() throws Exception {
        sessionStarts(session(userA));
        String extraStop = addStopToSample();

        sessionStarts(session(userA));

        assertTrue("same user: their own edits stay", database.itineraryItemDao()
                .itemIdsSync(SAMPLE).contains(extraStop));
        database.itineraryItemDao().deleteById(extraStop);
    }

    private String addStopToSample() {
        String id = UUID.randomUUID().toString();
        if (database.tripDao().countByIdSync(SAMPLE) == 0) {
            database.tripDao().insert(new TripEntity(SAMPLE, null, SampleTripSeed.NAME,
                    null, null, null, null));
        }
        database.itineraryItemDao().insert(new ItineraryItemEntity(id, SAMPLE, null, "Extra stop",
                1, null, 30, false, null, null, 99));
        return id;
    }

    // ---- helper ----

    private static <T> T observeOnce(LiveData<T> liveData) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        List<T> holder = new ArrayList<>();
        Observer<T> observer = value -> {
            holder.add(value);
            latch.countDown();
        };
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> liveData.observeForever(observer));
        boolean arrived = latch.await(WAIT_MS, TimeUnit.MILLISECONDS);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> liveData.removeObserver(observer));
        assertTrue("LiveData never emitted", arrived);
        return holder.get(0);
    }
}
