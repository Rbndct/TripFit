package com.itismob.s01.group01.tripfit.prototype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

public class LegTimesTest {

    @Test
    public void emptyCacheHasNoMinutes() {
        LegTimes times = new LegTimes();
        assertFalse(times.minutes(1, 2, 3, 4, TravelMode.WALK).isPresent());
        assertEquals(0, times.size());
    }

    @Test
    public void putThenGetReturnsMinutes() {
        LegTimes times = new LegTimes();
        times.put(1, 2, 3, 4, TravelMode.WALK, 17);
        assertEquals(17, times.minutes(1, 2, 3, 4, TravelMode.WALK).getAsInt());
    }

    @Test
    public void coordinatesAreRoundedToFiveDecimals() {
        LegTimes times = new LegTimes();
        times.put(35.676200001, 139.650300002, 35.6895, 139.6917, TravelMode.WALK, 9);
        assertEquals(9, times.minutes(35.6762, 139.6503, 35.6895, 139.6917, TravelMode.WALK).getAsInt());
        assertFalse(times.minutes(35.6763, 139.6503, 35.6895, 139.6917, TravelMode.WALK).isPresent());
    }

    @Test
    public void reverseDirectionIsSeparateEntry() {
        LegTimes times = new LegTimes();
        times.put(1, 2, 3, 4, TravelMode.WALK, 10);
        assertFalse(times.minutes(3, 4, 1, 2, TravelMode.WALK).isPresent());
        times.put(3, 4, 1, 2, TravelMode.WALK, 12);
        assertEquals(10, times.minutes(1, 2, 3, 4, TravelMode.WALK).getAsInt());
        assertEquals(12, times.minutes(3, 4, 1, 2, TravelMode.WALK).getAsInt());
    }

    @Test
    public void differentModeIsSeparateEntry() {
        LegTimes times = new LegTimes();
        times.put(1, 2, 3, 4, TravelMode.WALK, 10);
        assertFalse(times.minutes(1, 2, 3, 4, TravelMode.CYCLE).isPresent());
    }

    @Test
    public void putIgnoresZeroAndNegativeMinutes() {
        LegTimes times = new LegTimes();
        times.put(1, 2, 3, 4, TravelMode.WALK, 0);
        times.put(1, 2, 3, 4, TravelMode.CYCLE, -5);
        assertEquals(0, times.size());
        assertFalse(times.minutes(1, 2, 3, 4, TravelMode.WALK).isPresent());
    }

    @Test
    public void clearRemovesEverything() {
        LegTimes times = new LegTimes();
        times.put(1, 2, 3, 4, TravelMode.WALK, 10);
        times.clear();
        assertEquals(0, times.size());
        assertFalse(times.minutes(1, 2, 3, 4, TravelMode.WALK).isPresent());
    }

    @Test
    public void sharedReturnsSameInstance() {
        assertSame(LegTimes.shared(), LegTimes.shared());
        assertTrue(LegTimes.shared().asLookup().minutes(9, 9, 8, 8, TravelMode.WALK) != null);
    }

    @Test
    public void concurrentWritersDoNotLoseEntries() throws Exception {
        LegTimes times = new LegTimes();
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread a = new Thread(() -> write(times, start, 0, failure));
        Thread b = new Thread(() -> write(times, start, 1000, failure));
        a.start();
        b.start();
        start.countDown();
        a.join();
        b.join();
        assertEquals(null, failure.get());
        assertEquals(2000, times.size());
        assertEquals(1500, times.minutes(1500, 0, 0, 1, TravelMode.DRIVE).getAsInt());
    }

    private static void write(LegTimes times, CountDownLatch start, int offset, AtomicReference<Throwable> failure) {
        try {
            start.await();
            for (int i = offset; i < offset + 1000; i++) {
                times.put(i, 0, 0, 1, TravelMode.DRIVE, i == 0 ? 1 : i);
                times.minutes(i, 0, 0, 1, TravelMode.DRIVE);
            }
        } catch (Throwable t) {
            failure.set(t);
        }
    }
}
