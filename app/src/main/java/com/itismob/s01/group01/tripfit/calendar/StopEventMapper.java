package com.itismob.s01.group01.tripfit.calendar;

import com.itismob.s01.group01.tripfit.prototype.RoutePreview;
import com.itismob.s01.group01.tripfit.prototype.TripDates;
import com.itismob.s01.group01.tripfit.prototype.TripExport;
import com.itismob.s01.group01.tripfit.prototype.TripFormRules;
import com.itismob.s01.group01.tripfit.prototype.TripSnapshot;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Turns a trip's schedule into calendar events, using the same planning as the .ics export
 * ({@link RoutePreview}), the same zone ({@link TripExport#calendarZoneId}) and the same texts.
 * No java.time (minSdk 24 without desugaring): dates come from {@link TripDates}.
 */
public final class StopEventMapper {

    private static final int MINUTES_PER_DAY = 24 * 60;

    private StopEventMapper() {
    }

    public static List<EventDraft> map(TripSnapshot trip) throws CalendarSyncException {
        if (!TripFormRules.isValidIsoDate(trip.startDate)) {
            throw new CalendarSyncException(CalendarSyncError.INVALID_TRIP_DATE);
        }
        String zone = TripExport.calendarZoneId(trip.city);
        List<EventDraft> events = new ArrayList<>();
        for (int day = 1; day <= trip.days; day++) {
            for (RoutePreview.Slot slot : RoutePreview.day(trip, day, false)) {
                events.add(draft(trip, day, slot, zone));
            }
        }
        return events;
    }

    private static EventDraft draft(TripSnapshot trip, int day, RoutePreview.Slot slot, String zone)
            throws CalendarSyncException {
        // The .ics guard keeps the planned duration when the end would not follow the start.
        int endMinute = slot.end > slot.start ? slot.end : slot.start + 1;
        return new EventDraft(trip.id, slot.stop.id, slot.stop.name,
                TripExport.location(trip, slot.stop), TripExport.eventDescription(slot),
                localDateTime(trip.startDate, day, slot.start),
                localDateTime(trip.startDate, day, endMinute), zone);
    }

    /** {@code minute} counts from the start of {@code day} and may run past midnight. */
    private static String localDateTime(String startIso, int day, int minute)
            throws CalendarSyncException {
        String date = TripDates.isoForDay(startIso, day + Math.floorDiv(minute, MINUTES_PER_DAY));
        if (date.isEmpty()) {
            throw new CalendarSyncException(CalendarSyncError.INVALID_TRIP_DATE);
        }
        int wall = Math.floorMod(minute, MINUTES_PER_DAY);
        return String.format(Locale.US, "%sT%02d:%02d:00", date, wall / 60, wall % 60);
    }
}
