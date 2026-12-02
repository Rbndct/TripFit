package com.itismob.s01.group01.tripfit.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.prototype.TripSnapshot;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public class SyncMarkingRunnerTest {

    private final List<String> marked = new ArrayList<>();
    private final SyncReport report = new SyncReport(false, 1, 0, 0, 0);

    private static TripSnapshot trip() {
        TripSnapshot trip = new TripSnapshot();
        trip.id = "trip-9";
        return trip;
    }

    @Test
    public void aSuccessfulSyncMarksTheTripWithNoScreenInvolved() throws Exception {
        SyncMarkingRunner runner = new SyncMarkingRunner((t, u, e) -> report, marked::add);
        assertSame(report, runner.sync(trip(), "u", "e"));
        assertEquals(java.util.Collections.singletonList("trip-9"), marked);
    }

    @Test
    public void aFailedSyncMarksNothingAndKeepsItsKind() {
        SyncMarkingRunner runner = new SyncMarkingRunner((t, u, e) -> {
            throw new CalendarSyncException(CalendarSyncError.OFFLINE);
        }, marked::add);
        assertEquals(CalendarSyncError.OFFLINE, assertThrows(CalendarSyncException.class,
                () -> runner.sync(trip(), "u", "e")).kind());
        assertTrue(marked.isEmpty());
    }

    @Test
    public void theTripIsMarkedAfterTheSyncNotBefore() throws Exception {
        List<String> order = new ArrayList<>();
        SyncMarkingRunner runner = new SyncMarkingRunner((t, u, e) -> {
            order.add("sync");
            return report;
        }, id -> order.add("mark"));
        runner.sync(trip(), "u", "e");
        assertEquals(java.util.Arrays.asList("sync", "mark"), order);
    }
}
