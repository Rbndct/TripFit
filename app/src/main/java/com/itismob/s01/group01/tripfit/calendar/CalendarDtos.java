package com.itismob.s01.group01.tripfit.calendar;

import androidx.annotation.Nullable;

import com.google.gson.annotations.SerializedName;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * JSON shapes of the Google Calendar v3 calls, with the wire names pinned so minification cannot
 * change them. Request bodies are built, never mutated; response fields are read-only.
 */
public final class CalendarDtos {

    public static final String PROP_TRIP = "tripfitTripId";
    public static final String PROP_STOP = "tripfitStopId";
    public static final String PROP_HASH = "tripfitHash";

    private CalendarDtos() {
    }

    /**
     * The {@code privateExtendedProperty} filter that selects one trip's events, already
     * percent-encoded ({@code tripfitTripId%3D<id>}) for an {@code encoded} query parameter.
     */
    public static String tripFilter(String tripId) {
        try {
            return PROP_TRIP + "%3D" + URLEncoder.encode(tripId, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 is always available", e);
        }
    }

    public static final class CalendarBody {
        @SerializedName("summary")
        final String summary;
        @SerializedName("description")
        final String description;
        @SerializedName("timeZone")
        final String timeZone;

        public CalendarBody(String summary, String description, String timeZone) {
            this.summary = summary;
            this.description = description;
            this.timeZone = timeZone;
        }
    }

    public static final class CalendarResource {
        @SerializedName("id")
        @Nullable
        public String id;
        @SerializedName("summary")
        @Nullable
        public String summary;
    }

    public static final class CalendarList {
        @SerializedName("items")
        @Nullable
        public List<CalendarResource> items;
        @SerializedName("nextPageToken")
        @Nullable
        public String nextPageToken;
    }

    static final class When {
        @SerializedName("dateTime")
        final String dateTime;
        @SerializedName("timeZone")
        final String timeZone;

        When(String dateTime, String timeZone) {
            this.dateTime = dateTime;
            this.timeZone = timeZone;
        }
    }

    static final class Reminders {
        @SerializedName("useDefault")
        final boolean useDefault = false;
    }

    public static final class ExtendedProperties {
        @SerializedName("private")
        @Nullable
        public Map<String, String> privateProps;
    }

    public static final class EventBody {
        @SerializedName("id")
        final String id;
        @SerializedName("status")
        @Nullable
        final String status;
        @SerializedName("summary")
        final String summary;
        @SerializedName("location")
        final String location;
        @SerializedName("description")
        final String description;
        @SerializedName("start")
        final When start;
        @SerializedName("end")
        final When end;
        @SerializedName("reminders")
        final Reminders reminders = new Reminders();
        @SerializedName("extendedProperties")
        final ExtendedProperties extendedProperties = new ExtendedProperties();

        private EventBody(EventDraft draft, boolean confirmed) {
            id = draft.eventId;
            status = confirmed ? "confirmed" : null;
            summary = draft.summary;
            location = draft.location;
            description = draft.description;
            start = new When(draft.start, draft.timeZone);
            end = new When(draft.end, draft.timeZone);
            Map<String, String> marks = new HashMap<>();
            marks.put(PROP_TRIP, draft.tripId);
            marks.put(PROP_STOP, draft.stopId);
            marks.put(PROP_HASH, draft.hash);
            extendedProperties.privateProps = Collections.unmodifiableMap(marks);
        }

        /** {@code confirmed} adds {@code "status":"confirmed"} to revive an event that was deleted. */
        public static EventBody from(EventDraft draft, boolean confirmed) {
            return new EventBody(draft, confirmed);
        }
    }

    public static final class EventResource {
        @SerializedName("id")
        @Nullable
        public String id;
        @SerializedName("extendedProperties")
        @Nullable
        public ExtendedProperties extendedProperties;
    }

    public static final class EventList {
        @SerializedName("nextPageToken")
        @Nullable
        public String nextPageToken;
        @SerializedName("items")
        @Nullable
        public List<EventResource> items;
    }
}
