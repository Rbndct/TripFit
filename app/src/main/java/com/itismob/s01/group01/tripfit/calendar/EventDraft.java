package com.itismob.s01.group01.tripfit.calendar;

import java.util.Objects;

/**
 * One calendar event built from a stop. Immutable. Times are local {@code yyyy-MM-ddTHH:mm:ss}
 * with a separate IANA zone, so Google applies daylight saving itself. {@link #hash} covers every
 * field Google shows, so an unchanged event can be skipped on the next sync.
 */
public final class EventDraft {

    public final String tripId;
    public final String stopId;
    public final String eventId;
    public final String summary;
    public final String location;
    public final String description;
    public final String start;
    public final String end;
    public final String timeZone;
    public final String hash;

    public EventDraft(String tripId, String stopId, String summary, String location,
                      String description, String start, String end, String timeZone) {
        this.tripId = Objects.requireNonNull(tripId, "tripId");
        this.stopId = Objects.requireNonNull(stopId, "stopId");
        this.summary = Objects.requireNonNull(summary, "summary");
        this.location = Objects.requireNonNull(location, "location");
        this.description = Objects.requireNonNull(description, "description");
        this.start = Objects.requireNonNull(start, "start");
        this.end = Objects.requireNonNull(end, "end");
        this.timeZone = Objects.requireNonNull(timeZone, "timeZone");
        this.eventId = EventIds.forStop(tripId, stopId);
        this.hash = EventIds.sha256Hex(canonical());
    }

    /** Length-prefixed fields, so no value can run into the next one. */
    private String canonical() {
        StringBuilder text = new StringBuilder();
        for (String field : new String[]{summary, location, description, start, end, timeZone}) {
            text.append(field.length()).append(':').append(field).append(';');
        }
        return text.toString();
    }

    @Override
    public String toString() {
        return "EventDraft{eventId=" + eventId + "}"; // no trip content in logs
    }
}
