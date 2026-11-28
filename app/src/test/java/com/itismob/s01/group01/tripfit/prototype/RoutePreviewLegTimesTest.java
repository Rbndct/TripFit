package com.itismob.s01.group01.tripfit.prototype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

public class RoutePreviewLegTimesTest {
    private static final LegTimes.Lookup EMPTY = (a, b, c, d, m) -> OptionalInt.empty();

    private static TripSnapshot.Stop stop(String id, double lat, double lng) {
        TripSnapshot.Stop s = new TripSnapshot.Stop();
        s.id = id; s.name = id; s.hasLocation = true; s.lat = lat; s.lng = lng; s.buffer = 10; s.duration = 60;
        return s;
    }

    private static TripSnapshot.Stop unlocated(String id) {
        TripSnapshot.Stop s = new TripSnapshot.Stop();
        s.id = id; s.name = id; s.buffer = 10; s.duration = 60;
        return s;
    }

    private static TripSnapshot tripOf(TripSnapshot.Stop... stops) {
        TripSnapshot trip = new TripSnapshot();
        for (TripSnapshot.Stop s : stops) trip.stops.add(s);
        return trip;
    }

    /** Lookup that returns {@code minutes} for one resolved mode and nothing otherwise. */
    private static LegTimes.Lookup only(TravelMode mode, int minutes) {
        return (a, b, c, d, m) -> m == mode ? OptionalInt.of(minutes) : OptionalInt.empty();
    }

    @Test
    public void travelUsesCachedMinutesWhenPresent() {
        TripSnapshot.Stop a = stop("a", 14.59, 120.98), b = stop("b", 14.60, 120.98);
        assertEquals(42, RoutePreview.travel(a, b, only(TravelMode.WALK, 42)));
    }

    @Test
    public void travelFallsBackToEstimateWhenCacheEmpty() {
        TripSnapshot.Stop a = stop("a", 14.59, 120.98), b = stop("b", 14.60, 120.98);
        assertEquals(RoutePreview.travel(a, b), RoutePreview.travel(a, b, EMPTY));
    }

    @Test
    public void travelIgnoresCacheWhenStopHasNoLocation() {
        TripSnapshot.Stop a = stop("a", 14.59, 120.98), b = unlocated("b");
        LegTimes.Lookup any = (p, q, r, s, m) -> OptionalInt.of(99);
        assertEquals(ScheduleMath.PLACEHOLDER_TRAVEL_MIN, RoutePreview.travel(a, b, any));
        assertEquals(ScheduleMath.PLACEHOLDER_TRAVEL_MIN, RoutePreview.travel(b, a, any));
    }

    @Test
    public void cacheKeyUsesModeResolvedFromDistance() {
        TripSnapshot.Stop a = stop("a", 14.59, 120.98);
        TripSnapshot.Stop near = stop("near", 14.60, 120.98);   // ~1.1 km -> WALK
        TripSnapshot.Stop mid = stop("mid", 14.62, 120.98);     // ~3.3 km -> CYCLE
        assertEquals(TravelMode.WALK, RoutePreview.modeBetween(a, near));
        assertEquals(TravelMode.CYCLE, RoutePreview.modeBetween(a, mid));
        assertEquals(30, RoutePreview.travel(a, near, only(TravelMode.WALK, 30)));
        assertEquals(RoutePreview.travel(a, near), RoutePreview.travel(a, near, only(TravelMode.CYCLE, 30)));
        assertEquals(20, RoutePreview.travel(a, mid, only(TravelMode.CYCLE, 20)));
        assertEquals(RoutePreview.travel(a, mid), RoutePreview.travel(a, mid, only(TravelMode.WALK, 20)));
    }

    @Test
    public void transitLegUsesEstimateEvenWhenCacheHasEntry() {
        TripSnapshot.Stop a = stop("a", 14.59, 120.98), far = stop("far", 14.70, 120.98); // ~12 km -> TRANSIT
        assertEquals(TravelMode.TRANSIT, RoutePreview.modeBetween(a, far));
        LegTimes.Lookup any = (p, q, r, s, m) -> OptionalInt.of(5);
        assertEquals(RoutePreview.travel(a, far), RoutePreview.travel(a, far, any));
    }

    @Test
    public void dayWithEmptyLookupMatchesLegacyOutputExactly() {
        TripSnapshot trip = tripOf(stop("a", 14.59, 120.98), unlocated("u"), stop("b", 14.60, 120.98), stop("c", 14.70, 120.99));
        TripSnapshot.Stop booked = stop("bk", 14.61, 120.98); booked.booked = true; booked.fixedMinute = 780;
        trip.stops.add(booked);
        for (boolean optimize : new boolean[]{false, true}) {
            List<RoutePreview.Slot> legacy = RoutePreview.day(trip, 1, optimize);
            List<RoutePreview.Slot> withEmpty = RoutePreview.day(trip, 1, optimize, EMPTY);
            assertEquals(legacy.size(), withEmpty.size());
            for (int i = 0; i < legacy.size(); i++) {
                assertSame(legacy.get(i).stop, withEmpty.get(i).stop);
                assertEquals(legacy.get(i).start, withEmpty.get(i).start);
                assertEquals(legacy.get(i).end, withEmpty.get(i).end);
                assertEquals(legacy.get(i).travel, withEmpty.get(i).travel);
                assertEquals(legacy.get(i).conflict, withEmpty.get(i).conflict);
            }
        }
    }

    @Test
    public void dayAppliesCachedMinutesToSlotTravelAndDownstreamTimes() {
        TripSnapshot trip = tripOf(stop("a", 14.59, 120.98), stop("b", 14.60, 120.98), stop("c", 14.605, 120.98));
        List<RoutePreview.Slot> slots = RoutePreview.day(trip, 1, false, only(TravelMode.WALK, 40));
        assertEquals(0, slots.get(0).travel);
        assertEquals(40, slots.get(1).travel);
        assertEquals(40, slots.get(2).travel);
        assertEquals(slots.get(0).end + 40 + 10, slots.get(1).start);
        assertEquals(slots.get(1).end + 40 + 10, slots.get(2).start);
    }

    @Test
    public void stopOrderDoesNotChangeWhenCacheIsPopulated() {
        // b is nearest to a by distance; a cache that makes b look very slow must not reorder.
        TripSnapshot trip = tripOf(stop("a", 14.59, 120.98), stop("far", 14.595, 120.98), stop("near", 14.5905, 120.98));
        LegTimes.Lookup slowEverything = (p, q, r, s, m) -> OptionalInt.of(500);
        List<RoutePreview.Slot> plain = RoutePreview.day(trip, 1, true, EMPTY);
        List<RoutePreview.Slot> cached = RoutePreview.day(trip, 1, true, slowEverything);
        assertEquals(plain.size(), cached.size());
        for (int i = 0; i < plain.size(); i++) assertSame(plain.get(i).stop, cached.get(i).stop);
    }

    @Test
    public void bookedStopFeasibilityUsesEstimatesNotLiveCursor() {
        TripSnapshot.Stop f1 = stop("f1", 14.59, 120.98), f2 = stop("f2", 14.60, 120.98), f3 = stop("f3", 14.601, 120.98);
        TripSnapshot.Stop bk = stop("bk", 14.605, 120.98); bk.booked = true;
        // Tightest booking that still fits f1, f2 before it under estimates alone.
        List<RoutePreview.Slot> base = RoutePreview.day(tripOf(f1, f2, f3), 1, false, EMPTY);
        bk.fixedMinute = base.get(2).end + RoutePreview.travel(f3, bk, EMPTY) + bk.buffer;
        TripSnapshot trip = tripOf(f1, f2, f3, bk);

        List<RoutePreview.Slot> plain = RoutePreview.day(trip, 1, false, EMPTY);
        List<RoutePreview.Slot> live = RoutePreview.day(trip, 1, false, only(TravelMode.WALK, 40));

        assertEquals(plain.size(), live.size());
        for (int i = 0; i < plain.size(); i++) assertSame(plain.get(i).stop, live.get(i).stop);
        assertSame(bk, live.get(3).stop);
        assertEquals(40, live.get(1).travel);
        assertTrue(live.get(1).travel != plain.get(1).travel);
    }

    @Test
    public void modeBetweenMatchesLegModeForSameLeg() {
        TripSnapshot.Stop a = stop("a", 14.59, 120.98);
        TripSnapshot.Stop explicit = stop("e", 14.70, 120.98); explicit.mode = "Driving";
        for (TripSnapshot.Stop to : new TripSnapshot.Stop[]{stop("n", 14.60, 120.98), stop("m", 14.62, 120.98), stop("f", 14.70, 120.98), explicit}) {
            assertEquals(RoutePreview.legMode(a, to), RoutePreview.modeBetween(a, to));
        }
    }
}
