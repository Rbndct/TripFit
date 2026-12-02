package com.itismob.s01.group01.tripfit.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.prototype.TripSnapshot;

import java.util.List;

import org.junit.Test;

public class StopEventMapperTest {

    private static TripSnapshot trip(String city, String startDate) {
        TripSnapshot trip = new TripSnapshot();
        trip.id = "trip-1";
        trip.city = city;
        trip.startDate = startDate;
        trip.days = 2;
        return trip;
    }

    private static TripSnapshot.Stop stop(TripSnapshot trip, String id, String name, int day) {
        TripSnapshot.Stop stop = new TripSnapshot.Stop();
        stop.id = id;
        stop.name = name;
        stop.day = day;
        trip.stops.add(stop);
        return stop;
    }

    private static List<EventDraft> map(TripSnapshot trip) throws CalendarSyncException {
        return StopEventMapper.map(trip);
    }

    @Test
    public void firstStopStartsAtNineLocalWithTheCityZone() throws Exception {
        TripSnapshot trip = trip("Tokyo", "2026-12-01");
        stop(trip, "s1", "Senso-ji", 1);
        EventDraft event = map(trip).get(0);
        assertEquals("2026-12-01T09:00:00", event.start);
        assertEquals("2026-12-01T10:00:00", event.end);
        assertEquals("Asia/Tokyo", event.timeZone);
        assertEquals("Senso-ji", event.summary);
        assertEquals("trip-1", event.tripId);
        assertEquals("s1", event.stopId);
        assertEquals(EventIds.forStop("trip-1", "s1"), event.eventId);
    }

    @Test
    public void laterDaysUseTheirOwnDate() throws Exception {
        TripSnapshot trip = trip("Manila", "2026-12-30");
        stop(trip, "s1", "A", 1);
        stop(trip, "s2", "B", 2);
        List<EventDraft> events = map(trip);
        assertEquals(2, events.size());
        assertEquals("2026-12-30T09:00:00", events.get(0).start);
        assertEquals("2026-12-31T09:00:00", events.get(1).start);
        assertEquals("Asia/Manila", events.get(1).timeZone);
    }

    @Test
    public void unknownCityFallsBackToUtc() throws Exception {
        TripSnapshot trip = trip("Atlantis", "2026-12-01");
        stop(trip, "s1", "A", 1);
        assertEquals("UTC", map(trip).get(0).timeZone);
    }

    @Test
    public void bookedStopKeepsItsFixedTimeAndSaysSo() throws Exception {
        TripSnapshot trip = trip("Tokyo", "2026-12-01");
        TripSnapshot.Stop booked = stop(trip, "s1", "Skytree", 1);
        booked.booked = true;
        booked.fixedMinute = 18 * 60;
        booked.duration = 90;
        EventDraft event = map(trip).get(0);
        assertEquals("2026-12-01T18:00:00", event.start);
        assertEquals("2026-12-01T19:30:00", event.end);
        assertTrue(event.description.contains("Booked time is fixed."));
    }

    @Test
    public void aBookingPastMidnightEndsOnTheNextDate() throws Exception {
        TripSnapshot trip = trip("Tokyo", "2026-12-31");
        TripSnapshot.Stop late = stop(trip, "s1", "Show", 1);
        late.booked = true;
        late.fixedMinute = 23 * 60 + 30;
        late.duration = 60;
        EventDraft event = map(trip).get(0);
        assertEquals("2026-12-31T23:30:00", event.start);
        assertEquals("2027-01-01T00:30:00", event.end);
    }

    @Test
    public void zeroDurationStopStillEndsAfterItStarts() throws Exception {
        TripSnapshot trip = trip("Tokyo", "2026-12-01");
        stop(trip, "s1", "Quick", 1).duration = 0;
        EventDraft event = map(trip).get(0);
        assertEquals("2026-12-01T09:00:00", event.start);
        assertEquals("2026-12-01T09:01:00", event.end);
    }

    @Test
    public void locationAndDescriptionMatchTheIcsExport() throws Exception {
        TripSnapshot trip = trip("Tokyo", "2026-12-01");
        stop(trip, "s1", "A", 1).address = " 1 Main St ";
        EventDraft event = map(trip).get(0);
        assertEquals("1 Main St", event.location);
        assertEquals("Trippings prototype. Sample travel estimates; verify this plan before travel.",
                event.description);
    }

    @Test
    public void rejectsMissingOrMalformedDates() {
        for (String date : new String[]{null, "", "2026-02-30", "2026-12-01extra"}) {
            TripSnapshot trip = trip("Tokyo", date);
            stop(trip, "s1", "A", 1);
            CalendarSyncException error = assertThrows(CalendarSyncException.class, () -> map(trip));
            assertEquals(CalendarSyncError.INVALID_TRIP_DATE, error.kind());
        }
    }

    @Test
    public void tripWithoutStopsMapsToNothing() throws Exception {
        assertTrue(map(trip("Tokyo", "2026-12-01")).isEmpty());
    }

    @Test
    public void hashIsStableAndChangesWithAnyContentField() throws Exception {
        TripSnapshot trip = trip("Tokyo", "2026-12-01");
        TripSnapshot.Stop stop = stop(trip, "s1", "A", 1);
        String first = map(trip).get(0).hash;
        assertEquals(first, map(trip).get(0).hash);
        stop.name = "B";
        String renamed = map(trip).get(0).hash;
        assertNotEquals(first, renamed);
        stop.duration = 90;
        assertNotEquals(renamed, map(trip).get(0).hash);
        trip.startDate = "2026-12-02";
        trip.city = "Seoul";
        assertEquals(64, map(trip).get(0).hash.length());
    }
}
