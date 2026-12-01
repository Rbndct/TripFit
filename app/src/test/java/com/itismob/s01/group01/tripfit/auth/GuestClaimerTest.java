package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.prototype.InMemoryKeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

public class GuestClaimerTest {

    private final List<String> claimedFor = new ArrayList<>();
    private final List<Throwable> logged = new ArrayList<>();
    private final List<Runnable> queued = new ArrayList<>();
    private final Executor deferred = queued::add;
    private InMemoryKeyValueStorage storage;
    private PrefsGuestClaimStore store;
    private String currentUser;
    private int claimFailuresLeft;
    private boolean flagWasSetDuringClaim;

    /** A disk that rejects every durable write. */
    private static final class RefusingStorage implements KeyValueStorage {
        @Override
        public String getString(String key) {
            return null;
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

    private GuestClaimer claimer() {
        return new GuestClaimer(() -> currentUser, userId -> {
            flagWasSetDuringClaim = store.isClaimed();
            if (claimFailuresLeft > 0) {
                claimFailuresLeft--;
                throw new IllegalStateException("database is locked: secret trip name");
            }
            claimedFor.add(userId);
        }, store, deferred, (tag, error) -> logged.add(error));
    }

    private void runQueued() {
        List<Runnable> now = new ArrayList<>(queued);
        queued.clear();
        now.forEach(Runnable::run);
    }

    @Before
    public void setUp() {
        storage = new InMemoryKeyValueStorage();
        store = new PrefsGuestClaimStore(storage);
        currentUser = "user-a";
    }

    @Test
    public void sessionEstablished_claimsForTheSignedInUser_offTheCallingThread() {
        GuestClaimer claimer = claimer();

        claimer.onSessionEstablished();

        assertTrue("nothing runs on the notifying thread", claimedFor.isEmpty());
        runQueued();
        assertEquals(java.util.Collections.singletonList("user-a"), claimedFor);
    }

    @Test
    public void launchCheck_claimsForAnAlreadySignedInUser_andIsNoopWhenSignedOut() {
        GuestClaimer claimer = claimer();
        currentUser = null;
        claimer.claimIfSignedIn();
        runQueued();
        assertTrue("signed out at launch: nothing to claim for", claimedFor.isEmpty());

        currentUser = "user-a"; // an install that upgraded with a session already stored
        claimer.claimIfSignedIn();
        assertTrue("off the calling thread", claimedFor.isEmpty());
        runQueued();

        assertEquals(java.util.Collections.singletonList("user-a"), claimedFor);
    }

    @Test
    public void setsFlagOnlyAfterDaoSuccess() {
        GuestClaimer claimer = claimer();

        claimer.onSessionEstablished();
        runQueued();

        assertFalse("the flag must not be set before the DAO ran", flagWasSetDuringClaim);
        assertTrue(store.isClaimed());
    }

    @Test
    public void daoFailure_keepsFlagUnsetAndRetriesNextTime() {
        claimFailuresLeft = 1;
        GuestClaimer claimer = claimer();

        claimer.onSessionEstablished();
        runQueued();

        assertFalse(store.isClaimed());
        assertTrue(claimedFor.isEmpty());
        assertEquals("fault reported once", 1, logged.size());

        claimer.onSessionEstablished();
        runQueued();

        assertTrue(store.isClaimed());
        assertEquals(java.util.Collections.singletonList("user-a"), claimedFor);
    }

    @Test
    public void flagWriteFailure_retriesNextTime() {
        store = new PrefsGuestClaimStore(new RefusingStorage());
        GuestClaimer claimer = claimer();

        claimer.onSessionEstablished();
        runQueued();
        claimer.onSessionEstablished();
        runQueued();

        assertFalse(store.isClaimed());
        assertEquals("the (idempotent) claim is simply attempted again", 2, claimedFor.size());
        assertEquals(2, logged.size());
    }

    @Test
    public void sameUserSignsInAgain_isNoop() {
        GuestClaimer claimer = claimer();
        claimer.onSessionEstablished();
        runQueued();

        claimer.onSessionEstablished();
        runQueued();

        assertEquals(1, claimedFor.size());
    }

    @Test
    public void secondAccount_inheritsNothing() {
        GuestClaimer claimer = claimer();
        claimer.onSessionEstablished();
        runQueued();

        currentUser = "user-b";
        claimer.onSessionEstablished();
        runQueued();

        assertEquals(java.util.Collections.singletonList("user-a"), claimedFor);
        assertEquals("user-a", store.claimedBy());
    }

    @Test
    public void noSession_claimsNothingAndKeepsFlagUnset() {
        currentUser = null;
        GuestClaimer claimer = claimer();

        claimer.onSessionEstablished();
        runQueued();

        assertTrue(claimedFor.isEmpty());
        assertFalse(store.isClaimed());
    }

    @Test
    public void faultReport_neverCarriesTheMessage() {
        claimFailuresLeft = 1;
        claimer().onSessionEstablished();
        runQueued();

        // BackupLog.describe is the only safe rendering: class name, never the message
        assertEquals("IllegalStateException", com.itismob.s01.group01.tripfit.backup.BackupLog
                .describe(logged.get(0)));
    }

    // ---- the persisted flag ----

    @Test
    public void store_survivesANewInstanceOverTheSameStorage() {
        store.markClaimed("user-a");

        PrefsGuestClaimStore reopened = new PrefsGuestClaimStore(storage);

        assertTrue(reopened.isClaimed());
        assertEquals("user-a", reopened.claimedBy());
    }

    @Test
    public void store_startsUnclaimed() {
        assertFalse(store.isClaimed());
        assertNull(store.claimedBy());
    }

    @Test
    public void store_markClaimed_throwsWhenTheWriteWasNotPersisted() {
        PrefsGuestClaimStore refusing = new PrefsGuestClaimStore(new RefusingStorage());

        assertThrows(IllegalStateException.class, () -> refusing.markClaimed("user-a"));
        assertFalse(refusing.isClaimed());
    }
}
