package com.itismob.s01.group01.tripfit.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.itismob.s01.group01.tripfit.auth.CurrentUser;
import com.itismob.s01.group01.tripfit.data.local.TripFitDatabase;
import com.itismob.s01.group01.tripfit.data.local.TripItemCount;
import com.itismob.s01.group01.tripfit.data.local.dao.TripDao;
import com.itismob.s01.group01.tripfit.data.local.entity.ItineraryItemEntity;
import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;
import com.itismob.s01.group01.tripfit.prototype.PrototypeStore;
import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Owner scoping of local trips, over an in-memory Room database. */
@RunWith(AndroidJUnit4.class)
public class TripOwnerScopingTest {

    private static final String SAMPLE = SampleTripSeed.SEED_TRIP_ID;

    private TripFitDatabase database;
    private TripDao dao;
    private volatile String currentUser;
    private TripRepository repository;

    @Before
    public void setUp() {
        database = Room.inMemoryDatabaseBuilder(
                ApplicationProvider.getApplicationContext(), TripFitDatabase.class
        ).allowMainThreadQueries().build();
        dao = database.tripDao();
        PrototypeStore.resetForTesting();
        currentUser = "user-a";
        repository = new TripRepositoryImpl(database, AppExecutors.getInstance(),
                new RemoteDataSource(), null, null, () -> currentUser);
    }

    @After
    public void tearDown() {
        database.close();
        PrototypeStore.resetForTesting();
    }

    private void insert(String id, String owner) {
        dao.insert(new TripEntity(id, owner, "Trip " + id, null, null, null, null));
    }

    private static List<String> ids(List<TripEntity> trips) {
        List<String> ids = new ArrayList<>();
        for (TripEntity trip : trips) {
            ids.add(trip.getId());
        }
        return ids;
    }

    @Test
    public void tripsForOwner_returnsOnlyThatOwnersTrips() {
        insert("a1", "user-a");
        insert("b1", "user-b");
        insert("a2", "user-a");

        assertEquals(java.util.Arrays.asList("a2", "a1"), ids(dao.tripsForOwner("user-a", SAMPLE)));
        assertEquals(java.util.Collections.singletonList("b1"),
                ids(dao.tripsForOwner("user-b", SAMPLE)));
    }

    @Test
    public void tripsForOwner_includesSampleTrip() {
        insert(SAMPLE, null);
        insert("a1", "user-a");

        assertTrue(ids(dao.tripsForOwner("user-a", SAMPLE)).contains(SAMPLE));
        assertEquals("everyone sees the sample, nobody else's trips",
                java.util.Collections.singletonList(SAMPLE),
                ids(dao.tripsForOwner("user-b", SAMPLE)));
    }

    @Test
    public void tripsForOwner_excludesNullOwnerGuestTrips() {
        insert("guest", null);
        insert("a1", "user-a");

        assertFalse(ids(dao.tripsForOwner("user-a", SAMPLE)).contains("guest"));
        assertTrue(dao.tripsForOwner("user-b", SAMPLE).isEmpty());
    }

    @Test
    public void tripsForOwner_withNoSession_showsOnlyTheSample() {
        insert(SAMPLE, null);
        insert("guest", null);
        insert("a1", "user-a");

        assertEquals(java.util.Collections.singletonList(SAMPLE),
                ids(dao.tripsForOwner(null, SAMPLE)));
    }

    @Test
    public void ownerOf_returnsOwnerOrNull() {
        insert("a1", "user-a");
        insert("guest", null);

        assertEquals("user-a", dao.ownerOf("a1"));
        assertNull(dao.ownerOf("guest"));
        assertNull(dao.ownerOf("no-such-trip"));
    }

    @Test
    public void createTrip_setsOwnerFromSession() throws Exception {
        Result<String> created = await(cb -> repository.createTrip("Kyoto", cb));

        assertTrue(created.isSuccess());
        assertEquals("user-a", dao.ownerOf(created.getData()));
    }

    @Test
    public void createTrip_withoutSession_returnsError() throws Exception {
        currentUser = null;

        Result<String> created = await(cb -> repository.createTrip("Kyoto", cb));

        assertFalse(created.isSuccess());
        assertEquals("no row may be written without an owner", 0, dao.countSync());
    }

    @Test
    public void createTrip_whenTheSessionLookupFails_returnsErrorAndWritesNothing() throws Exception {
        repository = new TripRepositoryImpl(database, AppExecutors.getInstance(),
                new RemoteDataSource(), null, null, () -> {
                    throw new IllegalStateException("keystore unavailable");
                });

        Result<String> created = await(cb -> repository.createTrip("Kyoto", cb));

        assertFalse(created.isSuccess());
        assertEquals(0, dao.countSync());
    }

    @Test
    public void ensureSeedData_isIdempotentAndLeavesOwnerNull() throws Exception {
        TripOwnerScopingTest.<Void>await(cb -> repository.ensureSeedData(cb));
        TripOwnerScopingTest.<Void>await(cb -> repository.ensureSeedData(cb));

        assertEquals(1, dao.countSync());
        assertEquals(1, dao.countByIdSync(SAMPLE));
        assertNull(dao.ownerOf(SAMPLE));
    }

    @Test
    public void observeTrips_listsOnlyTheSignedInUsersTripsAndTheSample() throws Exception {
        TripOwnerScopingTest.<Void>await(cb -> repository.ensureSeedData(cb));
        insert("a1", "user-a");
        insert("b1", "user-b");
        insert("guest", null);

        List<TripEntity> seenByA = observeOnce(repository.observeTrips());
        currentUser = "user-b";
        List<TripEntity> seenByB = observeOnce(repository.observeTrips());
        currentUser = null;
        List<TripEntity> seenSignedOut = observeOnce(repository.observeTrips());

        assertEquals(java.util.Arrays.asList("a1", SAMPLE), ids(seenByA));
        assertEquals(java.util.Arrays.asList("b1", SAMPLE), ids(seenByB));
        assertEquals(java.util.Collections.singletonList(SAMPLE), ids(seenSignedOut));
    }

    @Test
    public void observeTrip_ofAnotherUsersTrip_emitsNull() throws Exception {
        insert("b1", "user-b");
        insert("guest", null);
        insert("a1", "user-a");
        insert(SAMPLE, null);

        assertNull(observeOnce(repository.observeTrip("b1")));
        assertNull(observeOnce(repository.observeTrip("guest")));
        assertEquals("a1", observeOnce(repository.observeTrip("a1")).getId());
        assertEquals(SAMPLE, observeOnce(repository.observeTrip(SAMPLE)).getId());
    }

    @Test
    public void observeTripItemCounts_countsOnlyTheVisibleTrips() throws Exception {
        insert(SAMPLE, null);
        insert("a1", "user-a");
        insert("b1", "user-b");
        insert("guest", null);
        for (String trip : new String[]{SAMPLE, "a1", "b1", "guest"}) {
            database.itineraryItemDao().insert(new ItineraryItemEntity(
                    "item-" + trip, trip, null, "Stop", 1, null, 30, false, null, null, 0));
        }

        List<TripItemCount> seenByA = observeOnce(repository.observeTripItemCounts());
        currentUser = "user-b";
        List<TripItemCount> seenByB = observeOnce(repository.observeTripItemCounts());
        currentUser = null;
        List<TripItemCount> seenSignedOut = observeOnce(repository.observeTripItemCounts());

        assertEquals(new HashSet<>(java.util.Arrays.asList("a1", SAMPLE)), tripIds(seenByA));
        assertEquals(new HashSet<>(java.util.Arrays.asList("b1", SAMPLE)), tripIds(seenByB));
        assertEquals(java.util.Collections.singleton(SAMPLE), tripIds(seenSignedOut));
    }

    @Test
    public void observeTrips_whileTheUserIsNotYetKnown_emitsNothingThenTheRealUsersTrips()
            throws Exception {
        insert(SAMPLE, null);
        insert("a1", "user-a");
        CurrentUser launching = new CurrentUser(() -> { }, 10_000);
        repository = new TripRepositoryImpl(database, AppExecutors.getInstance(),
                new RemoteDataSource(), null, null, launching::get);
        CountDownLatch emitted = new CountDownLatch(1);
        List<List<TripEntity>> seen = new ArrayList<>();
        Observer<List<TripEntity>> observer = value -> {
            seen.add(value);
            emitted.countDown();
        };
        LiveData<List<TripEntity>> live = repository.observeTrips();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> live.observeForever(observer));
        try {
            assertFalse("no flash of a signed-out (sample-only) list before the user is known",
                    emitted.await(400, TimeUnit.MILLISECONDS));

            launching.set("user-a"); // the launch fill lands

            assertTrue(emitted.await(5, TimeUnit.SECONDS));
            assertEquals(java.util.Arrays.asList("a1", SAMPLE), ids(seen.get(0)));
            assertEquals("exactly one emission, already the right one", 1, seen.size());
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> live.removeObserver(observer));
        }
    }

    private static Set<String> tripIds(List<TripItemCount> counts) {
        Set<String> ids = new HashSet<>();
        for (TripItemCount count : counts) {
            ids.add(count.tripId);
        }
        return ids;
    }

    // ---- helpers ----

    private interface Call<T> {
        void run(Result.Callback<T> callback);
    }

    private static <T> Result<T> await(Call<T> call) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        List<Result<T>> holder = new ArrayList<>();
        call.run(result -> {
            holder.add(result);
            latch.countDown();
        });
        assertTrue("timed out", latch.await(5, TimeUnit.SECONDS));
        return holder.get(0);
    }

    private static <T> T observeOnce(LiveData<T> liveData) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        List<T> holder = new ArrayList<>();
        Observer<T> observer = value -> {
            holder.add(value);
            latch.countDown();
        };
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> liveData.observeForever(observer));
        boolean arrived = latch.await(5, TimeUnit.SECONDS);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> liveData.removeObserver(observer));
        assertTrue("LiveData never emitted", arrived);
        return holder.get(0);
    }
}
