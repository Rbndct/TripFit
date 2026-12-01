package com.itismob.s01.group01.tripfit.prototype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.backup.TripChangeListener;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** Archiving is a flag in the trip's document meta: reversible, persisted, never a delete. */
public class PrototypeStoreArchiveTest {

    private static final String TRIP = "22222222-2222-4222-8222-222222222222";
    private static final String OTHER = "33333333-3333-4333-8333-333333333333";

    private InMemoryKeyValueStorage storage;
    private PrototypeStore store;
    private final List<String> notified = new ArrayList<>();

    @Before
    public void setUp() {
        storage = new InMemoryKeyValueStorage();
        store = PrototypeStore.forStorage(storage);
        store.setChangeListener(new TripChangeListener() {
            @Override
            public void onTripChanged(String tripId) {
                notified.add(tripId);
            }

            @Override
            public void onItemDetailsChanged(String itemId) {
                // not under test
            }
        });
    }

    private static TripMeta meta() {
        return new TripMeta("Kyoto", "Dec 1-3", 3, "PHP", "2026-12-01");
    }

    @Test
    public void defaultsFalse() {
        assertFalse(store.isArchived(TRIP));
        store.setMeta(TRIP, meta());
        assertFalse(store.isArchived(TRIP));
    }

    @Test
    public void setArchived_persistsAcrossReload() {
        store.setMeta(TRIP, meta());

        assertTrue(store.setArchived(TRIP, true));

        PrototypeStore reloaded = PrototypeStore.forStorage(storage);
        assertTrue(reloaded.isArchived(TRIP));
        assertFalse(reloaded.isArchived(OTHER));
    }

    @Test
    public void setArchived_keepsEveryOtherDetailOfTheTrip() {
        store.setMeta(TRIP, meta());
        store.addExpense(TRIP, "Ramen", Category.FOOD, 900, "JPY");

        store.setArchived(TRIP, true);

        assertEquals("Kyoto", store.meta(TRIP).getCity());
        assertEquals(3, store.meta(TRIP).getDays());
        assertEquals(1, store.expenses(TRIP).size());
    }

    @Test
    public void setArchived_notifiesBackupListener() {
        store.setMeta(TRIP, meta());
        notified.clear();

        store.setArchived(TRIP, true);
        store.setArchived(TRIP, false);

        assertEquals(java.util.Arrays.asList(TRIP, TRIP), notified);
    }

    @Test
    public void setArchived_sameValueTwice_doesNotNotifyAgain() {
        store.setMeta(TRIP, meta());
        store.setArchived(TRIP, true);
        notified.clear();

        assertFalse(store.setArchived(TRIP, true));

        assertTrue(notified.isEmpty());
    }

    @Test
    public void sampleTrip_cannotBeArchived() {
        SampleTripSeed.seedStoreState(store);
        notified.clear();

        assertFalse(store.setArchived(SampleTripSeed.SEED_TRIP_ID, true));

        assertFalse(store.isArchived(SampleTripSeed.SEED_TRIP_ID));
        assertTrue("a rejected archive must not touch the backup", notified.isEmpty());
    }

    @Test
    public void flaggedSampleTrip_cannotBeArchivedEither() {
        store.setSample(TRIP, true);

        assertFalse(store.setArchived(TRIP, true));
        assertFalse(store.isArchived(TRIP));
    }

    @Test
    public void staleFlagOnTheSampleTripIsIgnored() {
        storage.putString("trip." + SampleTripSeed.SEED_TRIP_ID,
                "{\"meta\":{\"city\":\"Tokyo\",\"days\":2,\"archived\":true}}");

        assertFalse(PrototypeStore.forStorage(storage).isArchived(SampleTripSeed.SEED_TRIP_ID));
    }

    @Test
    public void oldDocWithoutFlagLoadsAsNotArchived() {
        storage.putString("trip." + TRIP,
                "{\"meta\":{\"city\":\"Osaka\",\"dates\":\"\",\"days\":4,\"homeCurrency\":\"USD\"}}");

        PrototypeStore reloaded = PrototypeStore.forStorage(storage);

        assertFalse(reloaded.isArchived(TRIP));
        assertEquals("Osaka", reloaded.meta(TRIP).getCity());
    }

    @Test
    public void restoreClearsFlag() {
        store.setMeta(TRIP, meta());
        store.setArchived(TRIP, true);

        assertTrue(store.setArchived(TRIP, false));

        assertFalse(store.isArchived(TRIP));
        assertFalse(PrototypeStore.forStorage(storage).isArchived(TRIP));
    }

    @Test
    public void editingTheTripDetailsKeepsItArchived() {
        store.setMeta(TRIP, meta());
        store.setArchived(TRIP, true);

        store.setMeta(TRIP, new TripMeta("Nara", "Dec 5-6", 2, "PHP", "2026-12-05"));

        assertTrue(store.isArchived(TRIP));
        assertEquals("Nara", store.meta(TRIP).getCity());
    }

    @Test
    public void archivingATripWithNoSavedDetails_doesNotInventDetails() {
        store.setArchived(TRIP, true);

        assertTrue(store.isArchived(TRIP));
        assertFalse("archiving alone is not saved trip details", store.hasMeta(TRIP));
        assertEquals("Tokyo", store.meta(TRIP).getCity());
    }

    @Test
    public void archivedFlagIsPerTripId() {
        store.setMeta(TRIP, meta());
        store.setMeta(OTHER, meta());

        store.setArchived(TRIP, true);

        assertTrue(store.isArchived(TRIP));
        assertFalse(store.isArchived(OTHER));
    }

    @Test
    public void nullOrBlankTripId_isRejected() {
        assertFalse(store.setArchived(null, true));
        assertFalse(store.setArchived("  ", true));
        assertFalse(store.isArchived(null));
    }

    @Test
    public void archivedOnlyTrip_budgetFallsBackToDefaultsWithoutFailing() {
        assertTrue(store.setArchived(TRIP, true)); // meta holds only the flag: no trip details
        assertFalse(store.hasMeta(TRIP));

        BudgetSettings budget = store.budget(TRIP);

        assertTrue(budget.getAmount() > 0);
        assertTrue(store.isArchived(TRIP));
    }

    @Test
    public void archivedOnlyTrip_setBudgetPersistsAndKeepsTheFlagWithoutInventingDetails() {
        store.setArchived(TRIP, true);
        BudgetSettings saved = new BudgetSettings("USD", "JPY", 1234, true,
                BudgetMath.defaultLimits(1234));

        store.setBudget(TRIP, saved);

        PrototypeStore reloaded = PrototypeStore.forStorage(storage);
        assertTrue(reloaded.isArchived(TRIP));
        assertEquals(1234, reloaded.budget(TRIP).getAmount(), 0.0001);
        assertTrue(reloaded.budget(TRIP).isPerDay());
        assertEquals("USD", reloaded.budget(TRIP).getHomeCurrency());
        // the budget did not turn the flag-only meta into trip details
        assertFalse(reloaded.hasMeta(TRIP));
    }
}
