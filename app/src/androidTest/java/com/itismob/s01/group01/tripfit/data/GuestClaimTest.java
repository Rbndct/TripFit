package com.itismob.s01.group01.tripfit.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.itismob.s01.group01.tripfit.auth.GuestClaimer;
import com.itismob.s01.group01.tripfit.auth.PrefsGuestClaimStore;
import com.itismob.s01.group01.tripfit.data.local.TripFitDatabase;
import com.itismob.s01.group01.tripfit.data.local.dao.TripDao;
import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;
import com.itismob.s01.group01.tripfit.prototype.InMemoryKeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** The claim against real Room, with the real {@link GuestClaimer} on top. */
@RunWith(AndroidJUnit4.class)
public class GuestClaimTest {

    private static final String SAMPLE = SampleTripSeed.SEED_TRIP_ID;

    private TripFitDatabase database;
    private TripDao dao;

    @Before
    public void setUp() {
        database = Room.inMemoryDatabaseBuilder(
                ApplicationProvider.getApplicationContext(), TripFitDatabase.class
        ).allowMainThreadQueries().build();
        dao = database.tripDao();
        insert(SAMPLE, null);
        insert("guest-1", null);
        insert("guest-2", null);
        insert("owned-b", "user-b");
    }

    @After
    public void tearDown() {
        database.close();
    }

    private void insert(String id, String owner) {
        dao.insert(new TripEntity(id, owner, "Trip " + id, null, null, null, null));
    }

    @Test
    public void claim_assignsNullOwnerTripsToFirstUser() {
        int claimed = dao.claimGuestTrips("user-a", SAMPLE);

        assertEquals(2, claimed);
        assertEquals("user-a", dao.ownerOf("guest-1"));
        assertEquals("user-a", dao.ownerOf("guest-2"));
        assertEquals("another user's trip is never reassigned", "user-b", dao.ownerOf("owned-b"));
    }

    @Test
    public void claim_excludesSampleTrip() {
        dao.claimGuestTrips("user-a", SAMPLE);

        assertNull("the sample stays shared", dao.ownerOf(SAMPLE));
    }

    @Test
    public void claim_isIdempotentAfterPartialFailure() {
        // The first attempt claims, but the flag write is refused: nothing says "done".
        RefusingOnce storage = new RefusingOnce();
        PrefsGuestClaimStore store = new PrefsGuestClaimStore(storage);
        GuestClaimer claimer = new GuestClaimer(() -> "user-a",
                userId -> dao.claimGuestTrips(userId, SAMPLE), store, Runnable::run,
                (tag, error) -> { });

        claimer.onSessionEstablished();
        assertFalse(store.isClaimed());
        assertEquals("user-a", dao.ownerOf("guest-1"));

        claimer.onSessionEstablished(); // retry: nothing left to claim, and the flag lands

        assertTrue(store.isClaimed());
        assertEquals("user-a", dao.ownerOf("guest-1"));
        assertEquals("user-a", dao.ownerOf("guest-2"));
        assertEquals("user-b", dao.ownerOf("owned-b"));
        assertNull(dao.ownerOf(SAMPLE));
    }

    @Test
    public void secondAccount_inheritsNothing() {
        String[] user = {"user-a"};
        PrefsGuestClaimStore store = new PrefsGuestClaimStore(new InMemoryKeyValueStorage());
        GuestClaimer claimer = new GuestClaimer(() -> user[0],
                userId -> dao.claimGuestTrips(userId, SAMPLE), store, Runnable::run,
                (tag, error) -> { });
        claimer.onSessionEstablished();
        insert("late-guest", null); // e.g. restored later: still not for the next account

        user[0] = "user-c";
        claimer.onSessionEstablished();

        assertNull(dao.ownerOf("late-guest"));
        assertEquals("user-a", dao.ownerOf("guest-1"));
    }

    /** Refuses the first durable write, accepts the rest. */
    private static final class RefusingOnce implements KeyValueStorage {
        private final InMemoryKeyValueStorage delegate = new InMemoryKeyValueStorage();
        private boolean refused;

        @Override
        public String getString(String key) {
            return delegate.getString(key);
        }

        @Override
        public void putString(String key, String value) {
            delegate.putString(key, value);
        }

        @Override
        public boolean putStringSync(String key, String value) {
            if (!refused) {
                refused = true;
                return false;
            }
            return delegate.putStringSync(key, value);
        }

        @Override
        public boolean removeSync(String key) {
            return delegate.removeSync(key);
        }
    }
}
