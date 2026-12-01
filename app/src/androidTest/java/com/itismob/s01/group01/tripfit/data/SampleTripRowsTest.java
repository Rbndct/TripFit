package com.itismob.s01.group01.tripfit.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.itismob.s01.group01.tripfit.data.local.ItineraryItemWithPlace;
import com.itismob.s01.group01.tripfit.data.local.TripFitDatabase;
import com.itismob.s01.group01.tripfit.data.local.entity.ItineraryItemEntity;
import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;
import com.itismob.s01.group01.tripfit.prototype.ItemDetails;
import com.itismob.s01.group01.tripfit.prototype.PrototypeStore;
import com.itismob.s01.group01.tripfit.prototype.SampleTripReset;
import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** The Room half of the sample-trip reset, plus the whole hook wired to real Room and the store. */
@RunWith(AndroidJUnit4.class)
public class SampleTripRowsTest {

    private static final String SAMPLE = SampleTripSeed.SEED_TRIP_ID;

    private TripFitDatabase database;
    private SampleTripRows rows;

    @Before
    public void setUp() throws Exception {
        database = Room.inMemoryDatabaseBuilder(
                ApplicationProvider.getApplicationContext(), TripFitDatabase.class
        ).allowMainThreadQueries().build();
        PrototypeStore.resetForTesting();
        rows = new SampleTripRows(database);
        TripRepository repository = new TripRepositoryImpl(database, AppExecutors.getInstance(),
                new RemoteDataSource(), null, null, () -> "user-a");
        CountDownLatch seeded = new CountDownLatch(1);
        repository.ensureSeedData(result -> seeded.countDown());
        assertTrue(seeded.await(5, TimeUnit.SECONDS));
    }

    @After
    public void tearDown() {
        database.close();
        PrototypeStore.resetForTesting();
    }

    private List<ItineraryItemWithPlace> sampleStops() {
        return database.itineraryItemDao().listWithPlaceSync(SAMPLE);
    }

    private TreeSet<String> sampleStopNames() {
        TreeSet<String> names = new TreeSet<>();
        for (ItineraryItemWithPlace stop : sampleStops()) {
            names.add(stop.item.displayName(stop.placeName));
        }
        return names;
    }

    @Test
    public void ensureSeedData_writesItsItemDetailsToTheStore() {
        for (ItineraryItemWithPlace stop : sampleStops()) {
            assertNotNull(PrototypeStore.get().itemDetails(stop.item.getId()));
        }
    }

    @Test
    public void restore_putsTheSixSeedStopsBackAndKeepsTheTripName() {
        TreeSet<String> seedNames = sampleStopNames();
        database.tripDao().updateName(SAMPLE, "Hacked name");
        database.itineraryItemDao().deleteById(sampleStops().get(0).item.getId());
        database.itineraryItemDao().insertNew(new ItineraryItemEntity("extra", SAMPLE, null,
                "Extra stop", 1, null, 30, false, null, null, 9));

        SampleTripReset.Restored restored = rows.restoreSeedStops();

        assertEquals(seedNames, sampleStopNames());
        assertEquals(6, sampleStops().size());
        assertEquals(6, restored.newDetails.size());
        assertTrue(restored.removedItemIds.contains("extra"));
        assertEquals("5 remaining seed stops + the extra one", 6, restored.removedItemIds.size());
        for (ItineraryItemWithPlace stop : sampleStops()) {
            ItemDetails details = restored.newDetails.get(stop.item.getId());
            assertNotNull("every fresh stop comes with its details", details);
        }
        assertEquals("Tokyo Trip", ownerless(SAMPLE).getName());
    }

    @Test
    public void restore_keepsTheSampleTripsPlaceInTheList_andItsNullOwner() {
        database.tripDao().insert(new TripEntity("later", "user-a", "Later", null, null, null, null));
        List<String> orderBefore = tripIds();

        rows.restoreSeedStops();

        assertEquals("a REPLACE would move the sample to the top", orderBefore, tripIds());
        assertNull(database.tripDao().ownerOf(SAMPLE));
    }

    @Test
    public void restore_doesNotTouchOtherTripsOrTheirStops() {
        database.tripDao().insert(new TripEntity("mine", "user-a", "Mine", null, null, null, null));
        database.itineraryItemDao().insertNew(new ItineraryItemEntity("mine-1", "mine", null,
                "Keep me", 1, null, 30, false, null, null, 0));

        rows.restoreSeedStops();

        List<ItineraryItemWithPlace> kept = database.itineraryItemDao().listWithPlaceSync("mine");
        assertEquals(1, kept.size());
        assertEquals("mine-1", kept.get(0).item.getId());
        assertEquals("user-a", database.tripDao().ownerOf("mine"));
    }

    @Test
    public void restore_removesThePinPlacesOfTheStopsItReplaces() {
        String itemId = sampleStops().get(0).item.getId();
        database.placeDao().pinItem(itemId, "pin-" + itemId, null, "My pin", 35.0, 139.0);
        assertEquals(1, database.placeDao().countByIdSync("pin-" + itemId));

        rows.restoreSeedStops();

        assertEquals(0, database.placeDao().countByIdSync("pin-" + itemId));
    }

    @Test
    public void restore_isRepeatable() {
        TreeSet<String> seedNames = sampleStopNames();

        rows.restoreSeedStops();
        rows.restoreSeedStops();

        assertEquals(seedNames, sampleStopNames());
        assertEquals(6, sampleStops().size());
    }

    @Test
    public void hook_withRealRoomAndStore_restoresStopsAndDetailsTogether() {
        PrototypeStore store = PrototypeStore.get();
        List<String> oldIds = new ArrayList<>();
        for (ItineraryItemWithPlace stop : sampleStops()) {
            oldIds.add(stop.item.getId());
        }
        store.setItemDetails(oldIds.get(0), new ItemDetails(99999, "JPY", "FOOD", false));
        store.addExpense(SAMPLE, "Edited", com.itismob.s01.group01.tripfit.prototype.Category.FOOD,
                1, "JPY");

        new SampleTripReset(store, rows, (tag, error) -> { }).run();

        for (String oldId : oldIds) {
            assertNull("the replaced stops' details are dropped", store.itemDetails(oldId));
        }
        for (ItineraryItemWithPlace stop : sampleStops()) {
            assertNotNull(store.itemDetails(stop.item.getId()));
        }
        assertEquals(4, store.expenses(SAMPLE).size());
        assertFalse(store.expenses(SAMPLE).stream().anyMatch(e -> "Edited".equals(e.getTitle())));
    }

    private TripEntity ownerless(String id) {
        for (TripEntity trip : database.tripDao().tripsForOwner("nobody", SAMPLE)) {
            if (id.equals(trip.getId())) {
                return trip;
            }
        }
        throw new AssertionError("trip not listed: " + id);
    }

    private List<String> tripIds() {
        List<String> ids = new ArrayList<>();
        for (TripEntity trip : database.tripDao().tripsForOwner("user-a", SAMPLE)) {
            ids.add(trip.getId());
        }
        return ids;
    }
}
