package com.itismob.s01.group01.tripfit.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.prototype.InMemoryKeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;

import org.junit.Before;
import org.junit.Test;

public class PrefsCalendarSyncStoreTest {

    private InMemoryKeyValueStorage storage;
    private CalendarSyncStore store;

    @Before
    public void setUp() {
        storage = new InMemoryKeyValueStorage();
        store = new PrefsCalendarSyncStore(storage);
    }

    @Test
    public void unknownUserHasNoCalendar() {
        assertNull(store.calendarId("u1"));
        assertNull(store.calendarId(null));
        assertNull(store.calendarId(""));
    }

    @Test
    public void savedIdIsReadBack() {
        store.saveCalendarId("u1", "cal-1@group.calendar.google.com");
        assertEquals("cal-1@group.calendar.google.com", store.calendarId("u1"));
        assertEquals("cal-1@group.calendar.google.com",
                new PrefsCalendarSyncStore(storage).calendarId("u1"));
    }

    @Test
    public void usersAreKeptApart() {
        store.saveCalendarId("u1", "c1");
        store.saveCalendarId("u2", "c2");
        assertEquals("c1", store.calendarId("u1"));
        assertEquals("c2", store.calendarId("u2"));
        store.clearCalendarId("u1");
        assertNull(store.calendarId("u1"));
        assertEquals("c2", store.calendarId("u2"));
    }

    @Test
    public void persistsOnlyTheVersionedCalendarId() {
        store.saveCalendarId("u1", "c1");
        assertEquals("{\"v\":1,\"users\":{\"u1\":{\"calendarId\":\"c1\"}}}",
                storage.getString(PrefsCalendarSyncStore.KEY));
    }

    @Test
    public void clearingAnUnknownUserWritesNothing() {
        store.clearCalendarId("nobody");
        assertNull(storage.getString(PrefsCalendarSyncStore.KEY));
    }

    @Test
    public void corruptOrWrongShapedDataReadsAsEmpty() {
        for (String junk : new String[]{"not json", "[]", "{\"v\":1}", "{\"v\":1,\"users\":[]}",
                "{\"v\":1,\"users\":{\"u1\":null}}", "{\"v\":1,\"users\":{\"u1\":{\"calendarId\":{}}}}"}) {
            storage.putString(PrefsCalendarSyncStore.KEY, junk);
            assertNull(junk, store.calendarId("u1"));
        }
    }

    @Test
    public void aNewerFormatReadsAsEmpty() {
        storage.putString(PrefsCalendarSyncStore.KEY,
                "{\"v\":2,\"users\":{\"u1\":{\"calendarId\":\"c1\"}}}");
        assertNull(store.calendarId("u1"));
    }

    @Test
    public void aWriteThatDoesNotPersistThrowsAndKeepsTheOldValue() {
        store.saveCalendarId("u1", "c1");
        CalendarSyncStore refusing = new PrefsCalendarSyncStore(new RefusingStorage(storage));
        assertThrows(IllegalStateException.class, () -> refusing.saveCalendarId("u1", "c2"));
        assertEquals("c1", store.calendarId("u1"));
    }

    @Test
    public void blankIdsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> store.saveCalendarId("u1", " "));
        assertThrows(IllegalArgumentException.class, () -> store.saveCalendarId("", "c1"));
    }

    /** Reads through, refuses every durable write. */
    private static final class RefusingStorage implements KeyValueStorage {
        private final KeyValueStorage delegate;

        RefusingStorage(KeyValueStorage delegate) {
            this.delegate = delegate;
        }

        @Nullable
        @Override
        public String getString(String key) {
            return delegate.getString(key);
        }

        @Override
        public void putString(String key, String value) {
        }

        @Override
        public boolean putStringSync(String key, String value) {
            return false;
        }

        @Override
        public boolean removeSync(String key) {
            return false;
        }
    }
}
