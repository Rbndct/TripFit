package com.itismob.s01.group01.tripfit.prototype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.itismob.s01.group01.tripfit.auth.AuthResult;
import com.itismob.s01.group01.tripfit.auth.InMemorySessionStore;
import com.itismob.s01.group01.tripfit.auth.Session;
import com.itismob.s01.group01.tripfit.auth.SignOutCoordinator;
import com.itismob.s01.group01.tripfit.backup.TripChangeListener;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SampleTripResetTest {

    private static final String SEED = SampleTripSeed.SEED_TRIP_ID;
    private static final String OTHER = "11111111-1111-4111-8111-111111111111";
    private static final Gson GSON = new Gson();

    private static FaultyStorage throwingStorage() {
        FaultyStorage storage = new FaultyStorage();
        storage.throwOnPut = true;
        return storage;
    }

    private PrototypeStore store;
    private final List<Throwable> logged = new ArrayList<>();
    private boolean rowsFail;
    private int rowRestores;

    /** Stands in for the Room part: the old stops go, fresh seed stops (new ids) come. */
    private final SampleTripReset.SampleRows rows = () -> {
        rowRestores++;
        docWasResetWhenRowsRan = !"Manila".equals(store.meta(SEED).getCity());
        if (rowsFail) {
            throw new IllegalStateException("db closed");
        }
        Map<String, ItemDetails> fresh = new HashMap<>();
        fresh.put("new-1", new ItemDetails(1000, "JPY", "ACTIVITIES", true));
        return new SampleTripReset.Restored(Arrays.asList("old-1", "old-2"), fresh);
    };

    private boolean docWasResetWhenRowsRan;

    private SampleTripReset reset() {
        return new SampleTripReset(store, rows, (tag, error) -> logged.add(error));
    }

    private static PrototypeStore seeded() {
        PrototypeStore fresh = PrototypeStore.forStorage(new InMemoryKeyValueStorage());
        SampleTripSeed.seedStoreState(fresh);
        return fresh;
    }

    private static String docJson(PrototypeStore from, String tripId) {
        return GSON.toJson(from.tripDocCopy(tripId));
    }

    private void userEditsTheSampleTrip() {
        store.setMeta(SEED, new TripMeta("Manila", "Edited", 5, "USD", "2027-01-01"));
        store.addExpense(SEED, "Souvenirs", Category.OTHER, 9999, "JPY");
        store.removeExpense(SEED, store.expenses(SEED).get(store.expenses(SEED).size() - 1).getId());
        store.addJournalEntry(SEED, new JournalEntry(2, "Shibuya", "my private note", false));
        store.toggleVote(SEED, "Skytree");
        store.addCompanion(SEED, "Bob");
        store.markSynced(SEED);
        store.setForecastCondition(SEED, 1, WeatherPlanning.Condition.values()[0]);
        store.setItemDetails("old-1", new ItemDetails(5, "USD", "FOOD", false));
        store.setItemDetails("old-2", new ItemDetails(6, "USD", "FOOD", false));
    }

    @Before
    public void setUp() {
        store = seeded();
        store.setItemDetails("old-1", new ItemDetails(1, "JPY", "FOOD", false));
        store.setItemDetails("old-2", new ItemDetails(2, "JPY", "FOOD", false));
    }

    @Test
    public void reset_restoresSeedDocAndItems() {
        userEditsTheSampleTrip();

        reset().run();

        assertEquals("the document is the seed state again", docJson(seeded(), SEED),
                docJson(store, SEED));
        assertEquals("Tokyo", store.meta(SEED).getCity());
        assertEquals(2, store.meta(SEED).getDays());
        assertTrue(store.isSample(SEED));
        assertEquals(4, store.expenses(SEED).size());
        assertEquals("seed-journal-1", store.journal(SEED).get(0).getId());
        assertEquals(1, store.journal(SEED).size());
        assertEquals(Arrays.asList("You", "Alex (sample)"), store.members(SEED));
        assertFalse(store.isSynced(SEED));
        assertTrue(store.weather(SEED).isEmpty());
        assertNull("old stops' details are gone", store.itemDetails("old-1"));
        assertNull(store.itemDetails("old-2"));
        assertNotNull("the fresh stops' details are in", store.itemDetails("new-1"));
        assertEquals(1000, store.itemDetails("new-1").getCost(), 0.0);
    }

    @Test
    public void reset_doesNotTouchOtherTrips() {
        store.setMeta(OTHER, new TripMeta("Manila", "Mine", 3, "PHP", "2027-02-02"));
        store.addExpense(OTHER, "Dinner", Category.FOOD, 500, "PHP");
        store.addJournalEntry(OTHER, new JournalEntry(1, "Rizal Park", "keep me", false));
        store.setItemDetails("other-item", new ItemDetails(7, "PHP", "FOOD", false));
        String otherBefore = docJson(store, OTHER);
        userEditsTheSampleTrip();

        reset().run();

        assertEquals(otherBefore, docJson(store, OTHER));
        assertNotNull(store.itemDetails("other-item"));
        assertEquals(7, store.itemDetails("other-item").getCost(), 0.0);
        assertEquals("Manila", store.meta(OTHER).getCity());
    }

    @Test
    public void reset_doesNotNotifyBackupListener() {
        List<String> calls = new ArrayList<>();
        store.setChangeListener(new TripChangeListener() {
            @Override
            public void onTripChanged(String tripId) {
                calls.add("trip:" + tripId);
            }

            @Override
            public void onItemDetailsChanged(String itemId) {
                calls.add("item:" + itemId);
            }
        });
        userEditsTheSampleTrip();
        calls.clear();

        reset().run();

        assertEquals(Collections.emptyList(), calls);
    }

    @Test
    public void reset_runsTheStoreStepBeforeTheRoomTransaction() {
        userEditsTheSampleTrip();

        reset().run();

        assertTrue("the in-memory document was already reset when Room ran", docWasResetWhenRowsRan);
    }

    @Test
    public void reset_whenTheRoomPartFails_keepsTheStopDetailsAndReportsOnlyTheClass() {
        userEditsTheSampleTrip();
        rowsFail = true;

        reset().run(); // must not throw: a hook that throws is swallowed by the coordinator anyway

        assertNotNull("details of stops that still exist are kept", store.itemDetails("old-1"));
        assertNull("no fresh details without fresh stops", store.itemDetails("new-1"));
        assertEquals(1, logged.size());
        assertTrue(logged.get(0) instanceof IllegalStateException);
    }

    @Test
    public void tryReset_reportsSuccessAndFailure() {
        assertTrue(reset().tryReset());
        rowsFail = true;
        assertFalse(reset().tryReset());
    }

    @Test
    public void reset_throwsWhenRoomFails_soACallerCanKeepItsMarker() {
        rowsFail = true;

        assertThrows(IllegalStateException.class, () -> reset().reset());
    }

    @Test
    public void reset_whenTheStoreStepFails_throwsAndNeverStartsRoom() {
        PrototypeStore broken = PrototypeStore.forStorage(throwingStorage());

        SampleTripReset failing = new SampleTripReset(broken, rows, (tag, error) -> logged.add(error));

        assertThrows(IllegalStateException.class, failing::reset);
        assertEquals("Room is not touched when the store step failed", 0, rowRestores);
        assertFalse(failing.tryReset());
        assertEquals(1, logged.size());
    }

    @Test
    public void reset_usesTheSeedCurrency_notTheDeviceWideDefault() {
        store.setDefaultHomeCurrency("USD"); // the previous user's global choice
        userEditsTheSampleTrip();

        reset().run();

        assertEquals(SampleTripSeed.HOME_CURRENCY, store.meta(SEED).getHomeCurrency());
        assertEquals(SampleTripSeed.HOME_CURRENCY, store.budget(SEED).getHomeCurrency());
    }

    @Test
    public void reset_isIdempotent() {
        userEditsTheSampleTrip();

        reset().run();
        String once = docJson(store, SEED);
        reset().run();

        assertEquals(once, docJson(store, SEED));
        assertEquals(2, rowRestores);
    }

    @Test
    public void userSwitch_triggersReset() {
        InMemorySessionStore sessions = new InMemorySessionStore();
        sessions.save(new Session("a", "r", 9_999_999_999L, "user-a", "a@x.y"));
        SignOutCoordinator coordinator = new SignOutCoordinator(
                callback -> {
                    sessions.clear();
                    callback.onResult(AuthResult.<Void>success(null));
                },
                Collections.singletonList(reset()), Runnable::run, Runnable::run,
                () -> sessions, SignOutCoordinator.NO_OBSERVER);
        userEditsTheSampleTrip();

        coordinator.signOut(null); // user A signs out

        // user B signs in next and must see the pristine sample
        assertEquals(docJson(seeded(), SEED), docJson(store, SEED));
        assertNull(store.itemDetails("old-1"));
        assertNull(sessions.get());
    }
}
