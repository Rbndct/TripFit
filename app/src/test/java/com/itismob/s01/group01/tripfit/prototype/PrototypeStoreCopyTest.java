package com.itismob.s01.group01.tripfit.prototype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.data.CurrencyRates;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

public class PrototypeStoreCopyTest {

    private InMemoryKeyValueStorage storage;
    private PrototypeStore store;

    @Before
    public void setUp() {
        CurrencyRates.useFallback();
        storage = new InMemoryKeyValueStorage();
        store = PrototypeStore.forStorage(storage);
    }

    @Test
    public void tripDocCopy_isIndependentOfLaterStoreEdits() {
        store.addExpense("t1", "Ramen", Category.FOOD, 900, "JPY");
        TripDoc copy = store.tripDocCopy("t1");
        assertNotNull(copy);
        assertEquals(1, copy.expenses.size());

        store.addExpense("t1", "Taxi", Category.TRANSPORT, 1500, "JPY");

        assertEquals(1, copy.expenses.size());
        assertEquals(2, store.tripDocCopy("t1").expenses.size());
    }

    @Test
    public void tripDocCopy_mutatingCopyDoesNotChangeStore() {
        store.addExpense("t1", "Ramen", Category.FOOD, 900, "JPY");
        TripDoc copy = store.tripDocCopy("t1");
        copy.expenses.get(0).title = "Hacked";
        copy.expenses.clear();

        TripDoc again = store.tripDocCopy("t1");
        assertNotSame(copy, again);
        assertEquals(1, again.expenses.size());
        assertEquals("Ramen", again.expenses.get(0).title);
    }

    @Test
    public void tripDocCopy_unknownId_returnsNullAndCreatesNothing() {
        assertNull(store.tripDocCopy("nope"));
        assertNull(storage.getString("trip.nope"));
        // Still unknown afterwards: the lookup did not cache an empty doc.
        assertNull(store.tripDocCopy("nope"));
        assertNull(storage.getString("trip.nope"));
    }

    @Test
    public void tripDocCopy_nullId_returnsNull() {
        assertNull(store.tripDocCopy(null));
    }

    @Test
    public void tripDocCopy_readsPersistedDocFromFreshStore() {
        store.addExpense("t1", "Ramen", Category.FOOD, 900, "JPY");
        TripDoc copy = PrototypeStore.forStorage(storage).tripDocCopy("t1");
        assertNotNull(copy);
        assertEquals("Ramen", copy.expenses.get(0).title);
    }

    @Test
    public void itemDetailsFor_filtersAndOmitsAbsentIds() {
        store.setItemDetails("a", new ItemDetails(10, "JPY", "FOOD", true));
        store.setItemDetails("b", new ItemDetails(20, "USD", "OTHER", false));
        store.setItemDetails("c", new ItemDetails(30, "PHP", "ACTIVITY", true));

        Map<String, ItemDetails> got = store.itemDetailsFor(Arrays.asList("a", "c", "missing"));

        assertEquals(2, got.size());
        assertEquals(10, got.get("a").getCost(), 0.0);
        assertEquals("PHP", got.get("c").getCostCurrency());
        assertTrue(!got.containsKey("b") && !got.containsKey("missing"));
    }

    @Test
    public void itemDetailsFor_returnsCopiesNotLiveEntries() {
        store.setItemDetails("a", new ItemDetails(10, "JPY", "FOOD", true));
        Map<String, ItemDetails> got = store.itemDetailsFor(Collections.singletonList("a"));
        got.clear();
        assertNotNull(store.itemDetails("a"));

        Map<String, ItemDetails> again = store.itemDetailsFor(Collections.singletonList("a"));
        assertNotSame(store.itemDetails("a"), again.get("a"));

        store.setItemDetails("a", new ItemDetails(99, "JPY", "FOOD", true));
        assertEquals(10, again.get("a").getCost(), 0.0);
    }

    @Test
    public void itemDetailsFor_emptyOrNull_returnsEmpty() {
        assertTrue(store.itemDetailsFor(Collections.<String>emptyList()).isEmpty());
        assertTrue(store.itemDetailsFor(null).isEmpty());
    }
}
