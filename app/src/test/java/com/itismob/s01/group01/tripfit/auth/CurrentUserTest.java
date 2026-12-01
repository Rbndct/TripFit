package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class CurrentUserTest {

    private final AtomicInteger resolves = new AtomicInteger();

    private CurrentUser holder(long waitMs) {
        return new CurrentUser(resolves::incrementAndGet, waitMs);
    }

    @Test
    public void filled_returnsTheUserWithoutWaitingOrResolving() {
        CurrentUser user = holder(5_000);
        user.set("user-a");

        long start = System.nanoTime();
        assertEquals("user-a", user.get());

        assertTrue(user.isKnown());
        assertTrue("a known user must not wait", System.nanoTime() - start < 1_000_000_000L);
        assertEquals(0, resolves.get());
    }

    @Test
    public void signedOut_isKnownAndNull() {
        CurrentUser user = holder(5_000);
        user.set(null);

        assertNull(user.get());
        assertTrue(user.isKnown());
        assertEquals(0, resolves.get());
    }

    @Test
    public void notYetFilled_failsClosedAfterTheBoundedWait_andAsksToResolveAgain() {
        CurrentUser user = holder(30);

        assertNull("unknown is treated as signed out", user.get());

        assertFalse(user.isKnown());
        assertEquals(1, resolves.get());
    }

    @Test
    public void aReaderBlockedBeforeTheFill_seesTheUserOnceItLands() throws Exception {
        CurrentUser user = holder(5_000);
        String[] seen = new String[1];
        CountDownLatch done = new CountDownLatch(1);
        Thread reader = new Thread(() -> {
            seen[0] = user.get();
            done.countDown();
        });
        reader.start();
        Thread.sleep(50); // the reader is parked on the unknown state

        user.set("user-a");

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("user-a", seen[0]);
        assertEquals(0, resolves.get());
    }

    @Test
    public void fillIfUnknown_readsTheSourceOnce_andNeverOverwritesAnEvent() {
        CurrentUser user = holder(30);
        user.set("user-b"); // a sign-in event landed first

        user.fillIfUnknown(() -> "stale-user-a");

        assertEquals("user-b", user.get());
    }

    @Test
    public void fillIfUnknown_fillsFromTheSource() {
        CurrentUser user = holder(30);

        user.fillIfUnknown(() -> "user-a");

        assertEquals("user-a", user.get());
    }

    @Test
    public void fillIfUnknown_whenTheSourceThrows_propagatesStaysUnknownAndFailsClosed() {
        CurrentUser user = holder(30);

        assertThrows(IllegalStateException.class, () -> user.fillIfUnknown(() -> {
            throw new IllegalStateException("keystore unavailable");
        }));

        assertFalse(user.isKnown());
        assertNull(user.get());
    }

    @Test
    public void set_replacesAndSignOutClears() {
        CurrentUser user = holder(30);
        user.set("user-a");
        user.set("user-b");
        assertEquals("user-b", user.get());

        user.set(null);

        assertNull(user.get());
    }
}
