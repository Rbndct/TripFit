package com.itismob.s01.group01.tripfit.prototype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.backup.BackupLog;
import com.itismob.s01.group01.tripfit.backup.TripChangeListener;
import com.itismob.s01.group01.tripfit.prototype.WeatherPlanning.Condition;

import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Which {@link PrototypeStore} writes tell the backup listener, and which must stay silent. */
public class DocumentStoreChangeNotificationTest {

    private static final String TRIP = "11111111-1111-4111-8111-111111111111";

    private static final class Recorder implements TripChangeListener {
        final List<String> trips = new ArrayList<>();
        final List<String> items = new ArrayList<>();

        @Override
        public void onTripChanged(String tripId) {
            trips.add(tripId);
        }

        @Override
        public void onItemDetailsChanged(String itemId) {
            items.add(itemId);
        }

        void clear() {
            trips.clear();
            items.clear();
        }
    }

    private InMemoryKeyValueStorage storage;
    private PrototypeStore store;
    private Recorder recorder;

    @Before
    public void setUp() {
        storage = new InMemoryKeyValueStorage();
        store = PrototypeStore.forStorage(storage);
        recorder = new Recorder();
        store.setChangeListener(recorder);
    }

    private void assertTripNotifiedOnce() {
        assertEquals(Collections.singletonList(TRIP), recorder.trips);
        assertTrue(recorder.items.isEmpty());
    }

    private void assertSilent() {
        assertTrue("unexpected trip events " + recorder.trips, recorder.trips.isEmpty());
        assertTrue("unexpected item events " + recorder.items, recorder.items.isEmpty());
    }

    private static TripMeta meta() {
        return new TripMeta("Tokyo", "Dec 1-2", 2, "PHP");
    }

    private static BudgetSettings budget() {
        return new BudgetSettings("PHP", "JPY", 5000, false, BudgetMath.defaultLimits(5000));
    }

    // ---- notifying mutators ----

    @Test
    public void setMeta_notifies() {
        store.setMeta(TRIP, meta());
        assertTripNotifiedOnce();
    }

    @Test
    public void setBudget_notifies() {
        store.setBudget(TRIP, budget());
        assertTripNotifiedOnce();
    }

    @Test
    public void addExpense_notifies() {
        store.addExpense(TRIP, "Ramen", Category.FOOD, 900, "JPY");
        assertTripNotifiedOnce();
    }

    @Test
    public void removeExpense_notifies() {
        Expense expense = store.addExpense(TRIP, "Ramen", Category.FOOD, 900, "JPY");
        recorder.clear();

        assertTrue(store.removeExpense(TRIP, expense.getId()));

        assertTripNotifiedOnce();
    }

    @Test
    public void removeExpense_unknownId_doesNotNotify() {
        store.addExpense(TRIP, "Ramen", Category.FOOD, 900, "JPY");
        recorder.clear();

        assertFalse(store.removeExpense(TRIP, "missing"));

        assertSilent();
    }

    @Test
    public void addJournalEntry_notifies() {
        store.addJournalEntry(TRIP, new JournalEntry(1, "Senso-ji", "note", false));
        assertTripNotifiedOnce();
    }

    @Test
    public void updateJournalEntry_notifies() {
        JournalEntry entry = new JournalEntry(1, "Senso-ji", "note", false);
        store.addJournalEntry(TRIP, entry);
        recorder.clear();

        assertTrue(store.updateJournalEntry(TRIP, entry));

        assertTripNotifiedOnce();
    }

    @Test
    public void removeJournalEntry_notifies() {
        JournalEntry entry = new JournalEntry(1, "Senso-ji", "note", false);
        store.addJournalEntry(TRIP, entry);
        recorder.clear();

        assertTrue(store.removeJournalEntry(TRIP, entry.getId()));

        assertTripNotifiedOnce();
    }

    @Test
    public void setForecastCondition_notifies() {
        store.setForecastCondition(TRIP, 1, Condition.STORM);
        assertTripNotifiedOnce();
    }

    @Test
    public void setWeather_notifies() {
        store.setWeather(TRIP, Arrays.asList("Clear", "Rain"));
        assertTripNotifiedOnce();
    }

    @Test
    public void addCompanion_notifies() {
        assertTrue(store.addCompanion(TRIP, "Mika"));
        assertTripNotifiedOnce();
    }

    @Test
    public void removeCompanion_notifies() {
        store.addCompanion(TRIP, "Mika");
        recorder.clear();

        assertTrue(store.removeCompanion(TRIP, "Mika"));

        assertTripNotifiedOnce();
    }

    @Test
    public void setMembers_notifies() {
        store.setMembers(TRIP, Arrays.asList("You", "Mika"));
        assertTripNotifiedOnce();
    }

    @Test
    public void toggleVote_notifies() {
        store.toggleVote(TRIP, "Kyoto");
        assertTripNotifiedOnce();
    }

    @Test
    public void setArchived_notifies() {
        assertTrue(store.setArchived(TRIP, true));
        assertTripNotifiedOnce();
    }

    @Test
    public void setItemDetails_notifiesItemChange() {
        store.setItemDetails("item-1", new ItemDetails(100, "JPY", "FOOD", false));

        assertEquals(Collections.singletonList("item-1"), recorder.items);
        assertTrue(recorder.trips.isEmpty());
    }

    @Test
    public void removeItemDetails_notifiesItemChange() {
        store.setItemDetails("item-1", new ItemDetails(100, "JPY", "FOOD", false));
        recorder.clear();

        store.removeItemDetails("item-1");

        assertEquals(Collections.singletonList("item-1"), recorder.items);
        assertTrue(recorder.trips.isEmpty());
    }

    @Test
    public void removeItemDetails_whenNothingStored_doesNotNotify() {
        store.removeItemDetails("never-set");
        assertSilent();
    }

    // ---- silent writes ----

    @Test
    public void applyLiveForecast_doesNotNotify() {
        store.applyLiveForecast(TRIP, Collections.singletonMap(0, Condition.RAIN));

        assertSilent();
        assertFalse("the write itself must still happen", store.weather(TRIP).isEmpty());
    }

    @Test
    public void seededExpensesLazyWrite_doesNotNotify() {
        store.expenses(SampleTripSeed.SEED_TRIP_ID);
        store.expenses(TRIP);

        assertSilent();
        assertNotNullStored("trip." + TRIP);
    }

    @Test
    public void seededJournalLazyWrite_doesNotNotify() {
        store.journal(SampleTripSeed.SEED_TRIP_ID);
        store.journal(TRIP);

        assertSilent();
        assertNotNullStored("trip." + TRIP);
    }

    @Test
    public void tripNormalise_doesNotNotify() {
        storage.putString("trip." + TRIP,
                "{\"expenses\":[{\"title\":\"x\",\"category\":\"FOOD\"}],"
                        + "\"journal\":[{\"note\":\"y\"}]}");

        store.hasMeta(TRIP); // loads the document, which backfills the missing ids

        assertSilent();
        assertFalse("ids were backfilled and saved",
                storage.getString("trip." + TRIP).contains("\"id\":null"));
        assertTrue(storage.getString("trip." + TRIP).contains("\"id\""));
    }

    @Test
    public void markSynced_doesNotNotify() {
        store.markSynced(TRIP);

        assertSilent(); // calendar-sync state is stripped from backup snapshots
        assertTrue(store.isSynced(TRIP));
        assertNotNullStored("trip." + TRIP);
    }

    @Test
    public void putItemDetailsQuietly_doesNotNotify() {
        store.putItemDetailsQuietly(java.util.Collections.singletonMap("item-1",
                new ItemDetails(1, "JPY", "FOOD", false)));

        assertSilent();
        assertTrue(store.itemDetails("item-1") != null);
    }

    @Test
    public void sampleTripResetSteps_doNotNotify() {
        store.resetSampleDocQuietly(TRIP, new TripMeta("Tokyo", "", 2, "PHP", "2026-12-01"));
        store.replaceItemDetailsQuietly(java.util.Collections.singletonList("old"),
                java.util.Collections.singletonMap("new", new ItemDetails(1, "JPY", "FOOD", false)));

        assertSilent();
        assertTrue(store.hasMeta(TRIP));
        assertNotNullStored("trip." + TRIP);
    }

    @Test
    public void setSample_doesNotNotify() {
        store.setSample(TRIP, true);

        assertSilent();
        assertTrue(store.isSample(TRIP));
    }

    @Test
    public void globalSettings_doNotNotify() {
        store.setDefaultHomeCurrency("USD");
        store.setBufferMin(30);

        assertSilent();
    }

    @Test
    public void nullListener_isSafe() {
        store.setChangeListener(null);

        store.setMeta(TRIP, meta());
        store.setItemDetails("item-1", new ItemDetails(1, "JPY", "FOOD", false));
        store.removeItemDetails("item-1");
        store.toggleVote(TRIP, "Kyoto");

        assertEquals("Tokyo", store.meta(TRIP).getCity());
    }

    @Test
    public void throwingListener_doesNotBreakTheWrite() {
        store.setChangeListener(new TripChangeListener() {
            @Override
            public void onTripChanged(String tripId) {
                throw new IllegalStateException("boom");
            }

            @Override
            public void onItemDetailsChanged(String itemId) {
                throw new IllegalStateException("boom");
            }
        });

        store.setMeta(TRIP, meta());
        store.setItemDetails("item-1", new ItemDetails(1, "JPY", "FOOD", false));

        assertTrue(store.hasMeta(TRIP));
        assertEquals(1.0, store.itemDetails("item-1").getCost(), 0.0);
    }

    @Test
    public void throwingListener_isReportedToTheLog_byClassNameOnly() {
        List<String> logged = new ArrayList<>();
        store.setBackupLog((tag, error) -> logged.add(tag + ":" + BackupLog.describe(error)));
        store.setChangeListener(new TripChangeListener() {
            @Override
            public void onTripChanged(String tripId) {
                throw new IllegalStateException("secret for " + tripId);
            }

            @Override
            public void onItemDetailsChanged(String itemId) {
                throw new IllegalArgumentException("secret for " + itemId);
            }
        });

        store.setMeta(TRIP, meta());
        store.setItemDetails("item-1", new ItemDetails(1, "JPY", "FOOD", false));

        assertEquals(Arrays.asList("DocumentStore:IllegalStateException",
                "DocumentStore:IllegalArgumentException"), logged);
        for (String line : logged) {
            assertFalse(line, line.contains(TRIP) || line.contains("item-1") || line.contains("secret"));
        }
    }

    @Test
    public void nullBackupLog_isSafe() {
        store.setBackupLog(null);
        store.setChangeListener(new TripChangeListener() {
            @Override
            public void onTripChanged(String tripId) {
                throw new IllegalStateException("boom");
            }

            @Override
            public void onItemDetailsChanged(String itemId) {
                throw new IllegalStateException("boom");
            }
        });

        store.setMeta(TRIP, meta()); // must not throw

        assertTrue(store.hasMeta(TRIP));
    }

    @Test
    public void reloadedStoreWithNoListener_staysSilent() {
        PrototypeStore other = PrototypeStore.forStorage(storage);
        other.setMeta(TRIP, meta());
        assertSilent();
    }

    // ---- audit ----

    /** Public PrototypeStore methods that tell the listener. */
    private static final Set<String> NOTIFYING = new TreeSet<>(Arrays.asList(
            "setMeta", "setMembers", "addCompanion", "removeCompanion", "setWeather",
            "setForecastCondition", "setBudget", "addExpense", "removeExpense", "setItemDetails",
            "removeItemDetails", "addJournalEntry", "updateJournalEntry", "removeJournalEntry",
            "toggleVote", "setArchived"));

    /** Readers, lifecycle, and the writes that are deliberately silent (see each reason). */
    private static final Set<String> QUIET = new TreeSet<>(Arrays.asList(
            // deliberately silent writes: automatic or non-trip data
            "applyLiveForecast",     // automatic Open-Meteo refresh
            "setSample",             // seed/sample flag, never uploaded
            "setDefaultHomeCurrency", // global preference, not part of any trip
            "setBufferMin",          // global preference, not part of any trip
            "markSynced",            // calendar-sync flag, stripped from snapshots (never uploaded)
            "putItemDetailsQuietly", // first-run seed of the sample trip, never uploaded
            "resetSampleDocQuietly",     // sample-trip reset, document half, never uploaded
            "replaceItemDetailsQuietly", // sample-trip reset, item-details half, never uploaded
            // wiring and lifecycle
            "setChangeListener", "setBackupLog", "init", "resetForTesting", "get",
            // readers
            "getDefaultHomeCurrency", "getBufferMin", "meta", "hasMeta", "isSample", "members",
            "weather", "weatherSource", "weatherFetchedAt", "isArchived", "budget", "expenses", "itemDetails",
            "tripDocCopy", "itemDetailsFor", "journal", "voteCount", "hasVoted", "isSynced"));

    @Test
    public void everyPublicMutatorIsInAuditList() {
        Set<String> actual = new TreeSet<>();
        for (Method method : PrototypeStore.class.getDeclaredMethods()) {
            if (Modifier.isPublic(method.getModifiers()) && !method.isSynthetic()) {
                actual.add(method.getName());
            }
        }

        Set<String> overlap = new HashSet<>(NOTIFYING);
        overlap.retainAll(QUIET);
        assertTrue("classified twice: " + overlap, overlap.isEmpty());

        Set<String> classified = new TreeSet<>(NOTIFYING);
        classified.addAll(QUIET);

        Set<String> unclassified = new TreeSet<>(actual);
        unclassified.removeAll(classified);
        assertTrue("new public PrototypeStore method(s) not classified as notifying or quiet: "
                + unclassified, unclassified.isEmpty());

        Set<String> stale = new TreeSet<>(classified);
        stale.removeAll(actual);
        assertTrue("audit list names methods that no longer exist: " + stale, stale.isEmpty());
    }

    private void assertNotNullStored(String key) {
        assertTrue("expected " + key + " to be saved", storage.getString(key) != null);
    }
}
