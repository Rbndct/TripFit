package com.itismob.s01.group01.tripfit.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.itismob.s01.group01.tripfit.backup.BackupLog;
import com.itismob.s01.group01.tripfit.backup.TripChangeListener;
import com.itismob.s01.group01.tripfit.data.local.TripFitDatabase;
import com.itismob.s01.group01.tripfit.data.local.entity.CityEntity;
import com.itismob.s01.group01.tripfit.data.local.entity.ItineraryItemEntity;
import com.itismob.s01.group01.tripfit.data.remote.dto.PlaceDto;
import com.itismob.s01.group01.tripfit.prototype.DemoCatalog;
import com.itismob.s01.group01.tripfit.prototype.ItemDetails;
import com.itismob.s01.group01.tripfit.prototype.PrototypeStore;
import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;
import com.itismob.s01.group01.tripfit.prototype.TripSnapshots;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Every Room write must tell the backup listener which trip it changed, on success only. The
 * listener is told before the callback is delivered, so events can be read once the callback ran.
 */
@RunWith(AndroidJUnit4.class)
public class TripRepositoryBackupHooksTest {

    private static final String A1 = "item-a1";
    private static final String A2 = "item-a2";
    private static final String CATALOG_ITEM = "item-catalog";

    private TripFitDatabase database;
    private TripRepository repository;
    private final List<String> events = Collections.synchronizedList(new ArrayList<>());
    private String tripId;

    @Before
    public void setUp() throws Exception {
        database = Room.inMemoryDatabaseBuilder(
                ApplicationProvider.getApplicationContext(), TripFitDatabase.class
        ).allowMainThreadQueries().build();
        PrototypeStore.resetForTesting();
        repository = TestRepositories.withFixtureOwner(database, recorderListener());
        database.cityDao().upsert(new CityEntity(
                "city-1", "Tokyo", "JP", 35.68, 139.76, null, null, 0L));

        Result<String> created = await(callback -> repository.createTrip("Trip", callback));
        assertTrue(created.isSuccess());
        tripId = created.getData();
        events.clear();
    }

    @After
    public void tearDown() {
        database.close();
        PrototypeStore.resetForTesting();
    }

    // ---- one independent case per Room mutator: each builds only the fixture it needs ----

    @Test
    public void renameTrip_notifiesItsTrip() throws Exception {
        expectNotified("renameTrip", cb -> repository.renameTrip(tripId, "Renamed", cb));
    }

    @Test
    public void addItineraryItem_notifiesItsTrip() throws Exception {
        expectNotified("addItineraryItem", cb -> repository.addItineraryItem(
                A1, tripId, "Walk", 1, null, 60, false, cb));
    }

    @Test
    public void addItineraryItemFromPlace_notifiesItsTrip() throws Exception {
        PlaceDto place = new PlaceDto("place-1", "city-1", "Ueno Zoo", "zoo",
                35.71, 139.77, null, null, null, false, null, null);

        expectNotified("addItineraryItemFromPlace", cb -> repository.addItineraryItemFromPlace(
                "item-place", tripId, place, 1, null, 60, false, cb));
    }

    @Test
    public void addCatalogPlace_notifiesItsTrip() throws Exception {
        DemoCatalog.Place sensoJi = DemoCatalog.findById("offline-senso-ji");

        expectNotified("addCatalogPlace", cb -> repository.addCatalogPlace(
                CATALOG_ITEM, tripId, sensoJi, 1, null, sensoJi.minutes, false,
                sensoJi.itemDetails(), cb));
    }

    @Test
    public void addCatalogPlaces_notifiesItsTrip() throws Exception {
        expectNotified("addCatalogPlaces", cb -> repository.addCatalogPlaces(tripId,
                Arrays.asList(DemoCatalog.findById("offline-skytree"),
                        DemoCatalog.findById("offline-meiji")), 1, false, cb));
    }

    @Test
    public void swapWeatherStops_notifiesItsTrip() throws Exception {
        insertStop(A1, 1, 0);
        insertStop(A2, 2, 0);
        PrototypeStore.get().setItemDetails(A1, new ItemDetails(0, "JPY", "ACTIVITIES", true));
        PrototypeStore.get().setItemDetails(A2, new ItemDetails(0, "JPY", "ACTIVITIES", false));

        expectNotified("swapWeatherStops", cb -> repository.swapWeatherStops(tripId, A1, A2, cb));
    }

    @Test
    public void replaceWithCatalogPlace_notifiesItsTrip() throws Exception {
        insertStop(A1, 1, 0);

        expectNotified("replaceWithCatalogPlace", cb -> repository.replaceWithCatalogPlace(
                tripId, A1, DemoCatalog.findById("offline-nakamise"), cb));
    }

    @Test
    public void updateItineraryItem_notifiesItsTrip() throws Exception {
        insertStop(A1, 2, 0);

        expectNotified("updateItineraryItem", cb -> repository.updateItineraryItem(
                tripId, A1, 2, 0, 1, "10:00", 45, false, 10, null, cb));
    }

    @Test
    public void updateItineraryItemWithPin_notifiesItsTrip() throws Exception {
        insertStop(A1, 1, 0);

        expectNotified("updateItineraryItemWithPin", cb -> repository.updateItineraryItemWithPin(
                tripId, A1, 1, 0, 1, "11:00", 45, false, 10, null, "Pin", 35.0, 139.0, cb));
    }

    @Test
    public void updateLegSettings_notifiesItsTrip() throws Exception {
        insertStop(A1, 1, 0);

        expectNotified("updateLegSettings", cb -> repository.updateLegSettings(A1, 5, null, cb));
    }

    @Test
    public void updateBuffer_notifiesItsTrip() throws Exception {
        insertStop(A1, 1, 0);

        expectNotified("updateBuffer", cb -> repository.updateBuffer(A1, 20, cb));
    }

    @Test
    public void updateTransportMode_notifiesItsTrip() throws Exception {
        insertStop(A1, 1, 0);

        expectNotified("updateTransportMode", cb -> repository.updateTransportMode(A1, null, cb));
    }

    @Test
    public void adjustPin_notifiesItsTrip() throws Exception {
        insertStop(A1, 1, 0);

        expectNotified("adjustPin", cb -> repository.adjustPin(
                A1, "city-1", "Pin", 35.1, 139.1, cb));
    }

    @Test
    public void applyMoves_notifiesItsTrip() throws Exception {
        insertStop(A1, 1, 0);

        expectNotified("applyMoves", cb -> repository.applyMoves(
                Collections.singletonList(new TripSnapshots.ItemMove(A1, 2, 0)), cb));
    }

    @Test
    public void applyItemOrders_notifiesItsTripOnce() throws Exception {
        insertStop(A1, 1, 0);
        insertStop(A2, 1, 1);

        expectNotified("applyItemOrders", cb -> repository.applyItemOrders(
                Collections.singletonList(Arrays.asList(A2, A1)), cb));
    }

    @Test
    public void deleteItineraryItem_notifiesItsTrip() throws Exception {
        insertStop(A1, 1, 0);

        expectNotified("deleteItineraryItem", cb -> repository.deleteItineraryItem(A1, cb));
    }

    @Test
    public void createTrip_notifiesTheNewTripId() throws Exception {
        events.clear();

        Result<String> created = await(callback -> repository.createTrip("Another", callback));

        assertTrue(created.isSuccess());
        assertEquals(Collections.singletonList(created.getData()), snapshot());
    }

    @Test
    public void addCatalogPlaces_notifiesOnce() throws Exception {
        List<DemoCatalog.Place> picks = Arrays.asList(
                DemoCatalog.findById("offline-skytree"), DemoCatalog.findById("offline-meiji"),
                DemoCatalog.findById("offline-shibuya"));

        Result<Void> result = await(cb -> repository.addCatalogPlaces(tripId, picks, 1, false, cb));

        assertTrue(result.isSuccess());
        assertEquals(Collections.singletonList(tripId), snapshot());
    }

    @Test
    public void failedMutation_doesNotNotify() throws Exception {
        DemoCatalog.Place sensoJi = DemoCatalog.findById("offline-senso-ji");

        // day out of range for the trip
        assertFalse(awaitVoid(cb -> repository.addCatalogPlace("x", tripId, sensoJi, 99, null,
                sensoJi.minutes, false, sensoJi.itemDetails(), cb)).isSuccess());
        // no such flexible stop to replace
        assertFalse(awaitVoid(cb -> repository.replaceWithCatalogPlace(
                tripId, "missing-item", sensoJi, cb)).isSuccess());
        // swap needs two stops that exist
        assertFalse(awaitVoid(cb -> repository.swapWeatherStops(
                tripId, "missing-1", "missing-2", cb)).isSuccess());
        // invalid pin coordinates are rejected before any write
        assertFalse(awaitVoid(cb -> repository.adjustPin(
                "missing-item", "city-1", "Pin", 123.0, 0.0, cb)).isSuccess());

        assertTrue("events after failures: " + snapshot(), snapshot().isEmpty());
    }

    @Test
    public void failedMutation_rolledBackInTheDatabase_doesNotNotify() throws Exception {
        DemoCatalog.Place skytree = DemoCatalog.findById("offline-skytree");
        // The duplicate is the SECOND pick: the first stop really is inserted, then the call
        // fails and the whole transaction rolls back.
        List<DemoCatalog.Place> picks = Arrays.asList(skytree, skytree);
        int stopsBefore = database.itineraryItemDao().listWithPlaceSync(tripId).size();
        events.clear();

        Result<Void> result = awaitVoid(cb -> repository.addCatalogPlaces(tripId, picks, 1, false, cb));

        assertFalse("a duplicate pick must fail the call", result.isSuccess());
        assertEquals("the first pick must have been rolled back", stopsBefore,
                database.itineraryItemDao().listWithPlaceSync(tripId).size());
        assertTrue("events after a rolled back write: " + snapshot(), snapshot().isEmpty());
    }

    @Test
    public void listenerFault_doesNotFailTheWrite_andIsLoggedByClassOnly() throws Exception {
        List<String> logged = Collections.synchronizedList(new ArrayList<>());
        TripChangeListener broken = new TripChangeListener() {
            @Override
            public void onTripChanged(String changedTripId) {
                throw new IllegalStateException("secret " + changedTripId);
            }

            @Override
            public void onItemDetailsChanged(String itemId) {
                throw new IllegalStateException("secret " + itemId);
            }
        };
        TripRepository guarded = TestRepositories.withFixtureOwner(database, broken,
                (tag, error) -> logged.add(BackupLog.describe(error)));
        insertStop(A1, 1, 0);

        Result<Void> viaRunVoid = await(cb -> guarded.updateBuffer(A1, 5, cb));
        Result<Void> viaDirect = await(cb -> guarded.renameTrip(tripId, "Still saved", cb));

        assertTrue(viaRunVoid.isSuccess());
        assertTrue(viaDirect.isSuccess());
        assertEquals(Arrays.asList("IllegalStateException", "IllegalStateException"),
                new ArrayList<>(logged));
    }

    @Test
    public void writeToUnknownItem_doesNotNotify() throws Exception {
        events.clear();

        assertTrue(awaitVoid(cb -> repository.updateLegSettings("missing-item", 5, null, cb)).isSuccess());
        assertTrue(awaitVoid(cb -> repository.deleteItineraryItem("missing-item", cb)).isSuccess());

        assertTrue("no trip owns the item: " + snapshot(), snapshot().isEmpty());
    }

    @Test
    public void ensureSeedData_doesNotNotify() throws Exception {
        // setUp already created a trip; seeding only runs on a database with zero trips.
        TripFitDatabase empty = Room.inMemoryDatabaseBuilder(
                ApplicationProvider.getApplicationContext(), TripFitDatabase.class
        ).allowMainThreadQueries().build();
        try {
            assertEquals(0, empty.tripDao().countSync());
            TripRepository seeding = TestRepositories.withFixtureOwner(empty, recorderListener());
            events.clear();

            Result<Void> seeded = await(cb -> seeding.ensureSeedData(cb));
            Result<Void> again = await(cb -> seeding.ensureSeedData(cb));

            assertTrue(seeded.isSuccess());
            assertTrue(again.isSuccess());
            assertEquals("seeding really ran", 1, empty.tripDao().countByIdSync(
                    SampleTripSeed.SEED_TRIP_ID));
            assertTrue("seeding must stay silent: " + snapshot(), snapshot().isEmpty());
        } finally {
            empty.close();
        }
    }

    @Test
    public void nullListener_isSafe() throws Exception {
        TripRepository plain = TestRepositories.withFixtureOwner(database);

        Result<Void> result = await(cb -> plain.renameTrip(tripId, "Quiet", cb));

        assertTrue(result.isSuccess());
    }

    // ---- helpers ----

    private TripChangeListener recorderListener() {
        return new TripChangeListener() {
            @Override
            public void onTripChanged(String changedTripId) {
                events.add(changedTripId);
            }

            @Override
            public void onItemDetailsChanged(String itemId) {
                events.add("item:" + itemId);
            }
        };
    }

    /** A plain stop written straight to the DAO, so it does not notify and needs no other test. */
    private void insertStop(String itemId, int day, int position) {
        database.itineraryItemDao().insert(new ItineraryItemEntity(
                itemId, tripId, null, "Stop " + itemId, day, null, 60, false, null, null, position));
    }

    private void expectNotified(String label, Consumer<Result.Callback<Void>> operation)
            throws Exception {
        events.clear();
        Result<Void> result = await(operation);
        assertTrue(label + " should succeed: " + result.getErrorMessage(), result.isSuccess());
        assertEquals(label + " should notify its trip exactly once",
                Collections.singletonList(tripId), snapshot());
    }

    private List<String> snapshot() {
        synchronized (events) {
            return new ArrayList<>(events);
        }
    }

    private static Result<Void> awaitVoid(Consumer<Result.Callback<Void>> operation) throws Exception {
        return await(operation);
    }

    private static <T> Result<T> await(Consumer<Result.Callback<T>> operation) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        List<Result<T>> holder = new ArrayList<>();
        operation.accept(result -> {
            holder.add(result);
            latch.countDown();
        });
        assertTrue("callback not delivered", latch.await(10, TimeUnit.SECONDS));
        assertNotNull(holder.get(0));
        return holder.get(0);
    }
}
