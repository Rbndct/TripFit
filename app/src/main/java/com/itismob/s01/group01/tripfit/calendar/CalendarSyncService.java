package com.itismob.s01.group01.tripfit.calendar;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;
import com.itismob.s01.group01.tripfit.prototype.TripExport;
import com.itismob.s01.group01.tripfit.prototype.TripSnapshot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Pushes one trip to the user's single "Trippings - name" Google calendar, idempotently: events
 * have stable ids and content hashes, so a repeat sync inserts nothing and only changes what
 * changed. Blocking: run off the main thread. One sync at a time per user is the caller's job.
 *
 * <p>Never logs. Failures are {@link CalendarSyncException}s that carry only an error kind.
 */
public final class CalendarSyncService implements CalendarSyncRunner {

    private static final String LOOKUP_ROLE = "owner";

    /** The stored calendar no longer exists on Google. */
    private static final class CalendarGone extends Exception {
        CalendarGone() {
            super("calendar gone");
        }
    }

    private static final class ResolvedCalendar {
        final String id;
        final boolean created;

        ResolvedCalendar(String id, boolean created) {
            this.id = id;
            this.created = created;
        }
    }

    private final GoogleCalendarApi api;
    private final CalendarSyncStore store;
    private final CalendarTokenSource tokens;
    private final DisplayNameSource names;
    private final Sleeper sleeper;

    public CalendarSyncService(GoogleCalendarApi api, CalendarSyncStore store,
                               CalendarTokenSource tokens, DisplayNameSource names,
                               Sleeper sleeper) {
        this.api = api;
        this.store = store;
        this.tokens = tokens;
        this.names = names;
        this.sleeper = sleeper;
    }

    @Override
    public SyncReport sync(TripSnapshot trip, String userId, String email)
            throws CalendarSyncException {
        if (trip.sample || SampleTripSeed.SEED_TRIP_ID.equals(trip.id)) {
            throw new CalendarSyncException(CalendarSyncError.SAMPLE_TRIP);
        }
        List<EventDraft> drafts = StopEventMapper.map(trip);
        CalendarCaller caller = new CalendarCaller(tokens, sleeper);
        try {
            return syncWithRetryOnGone(caller, trip, drafts, userId, email);
        } catch (RuntimeException e) {
            throw new CalendarSyncException(CalendarSyncError.UNKNOWN); // never carry the cause
        }
    }

    /** A calendar deleted on the web is recreated once; a second disappearance is an error. */
    private SyncReport syncWithRetryOnGone(CalendarCaller caller, TripSnapshot trip,
                                           List<EventDraft> drafts, String userId, String email)
            throws CalendarSyncException {
        boolean created = false;
        for (int attempt = 0; attempt < 2; attempt++) {
            ResolvedCalendar calendar = resolveCalendar(caller, trip, userId, email);
            created |= calendar.created;
            try {
                return syncEvents(caller, calendar.id, trip.id, drafts, created);
            } catch (CalendarGone gone) {
                store.clearCalendarId(userId);
            }
        }
        throw new CalendarSyncException(CalendarSyncError.UNKNOWN);
    }

    // ---- step 1: the calendar ----

    private ResolvedCalendar resolveCalendar(CalendarCaller caller, TripSnapshot trip,
                                             String userId, String email)
            throws CalendarSyncException {
        String stored = store.calendarId(userId);
        if (stored != null) {
            return new ResolvedCalendar(stored, false);
        }
        String summary = names.calendarSummary(email);
        String found = findByName(caller, summary);
        if (found != null) {
            store.saveCalendarId(userId, found);
            return new ResolvedCalendar(found, false);
        }
        String id = createCalendar(caller, summary, TripExport.calendarZoneId(trip.city));
        store.saveCalendarId(userId, id);
        return new ResolvedCalendar(id, true);
    }

    /** Best effort: a refusal (403) means "cannot look", not an error. */
    @Nullable
    private String findByName(CalendarCaller caller, String summary) throws CalendarSyncException {
        PageGuard guard = new PageGuard();
        String page = null;
        do {
            String token = page;
            CalendarCaller.Reply<CalendarDtos.CalendarList> reply = caller.send(bearer ->
                    api.calendarList(bearer, LOOKUP_ROLE, CalendarHttp.CALENDAR_LIST_FIELDS, token));
            if (reply.code == 403) {
                return null;
            }
            reply.orThrow();
            if (reply.body == null) {
                return null;
            }
            String found = matching(reply.body.items, summary);
            if (found != null) {
                return found;
            }
            page = guard.advance(reply.body.nextPageToken);
        } while (page != null);
        return null;
    }

    @Nullable
    private static String matching(@Nullable List<CalendarDtos.CalendarResource> items,
                                   String summary) {
        if (items == null) {
            return null;
        }
        for (CalendarDtos.CalendarResource item : items) {
            if (item.id != null && summary.equals(item.summary)) {
                return item.id;
            }
        }
        return null;
    }

    private String createCalendar(CalendarCaller caller, String summary, String zone)
            throws CalendarSyncException {
        CalendarDtos.CalendarBody body = new CalendarDtos.CalendarBody(summary,
                CalendarNaming.DESCRIPTION, zone);
        CalendarCaller.Reply<CalendarDtos.CalendarResource> reply =
                caller.sendOnce(bearer -> api.insertCalendar(bearer, body)).orThrow();
        if (reply.body == null || reply.body.id == null || reply.body.id.isEmpty()) {
            throw new CalendarSyncException(CalendarSyncError.UNKNOWN);
        }
        return reply.body.id;
    }

    // ---- steps 2 to 4: the events ----

    private SyncReport syncEvents(CalendarCaller caller, String calendarId, String tripId,
                                  List<EventDraft> drafts, boolean calendarCreated)
            throws CalendarSyncException, CalendarGone {
        SyncPlanner.Plan plan = SyncPlanner.plan(tripId, drafts,
                listRemote(caller, calendarId, tripId));
        for (EventDraft draft : plan.inserts) {
            insert(caller, calendarId, draft);
        }
        for (EventDraft draft : plan.updates) {
            update(caller, calendarId, draft, false);
        }
        for (String eventId : plan.deleteIds) {
            delete(caller, calendarId, eventId);
        }
        return new SyncReport(calendarCreated, plan.inserts.size(), plan.updates.size(),
                plan.deleteIds.size(), plan.unchanged);
    }

    private List<RemoteEvent> listRemote(CalendarCaller caller, String calendarId, String tripId)
            throws CalendarSyncException, CalendarGone {
        List<RemoteEvent> remote = new ArrayList<>();
        String filter = CalendarDtos.tripFilter(tripId);
        PageGuard guard = new PageGuard();
        String page = null;
        do {
            String token = page;
            CalendarCaller.Reply<CalendarDtos.EventList> reply = caller.send(bearer ->
                    api.events(bearer, calendarId, filter, CalendarHttp.EVENT_FIELDS, token));
            failIfGone(reply.code);
            reply.orThrow();
            if (reply.body == null) {
                break;
            }
            addRemote(remote, reply.body.items);
            page = guard.advance(reply.body.nextPageToken);
        } while (page != null);
        return remote;
    }

    private static void addRemote(List<RemoteEvent> out,
                                  @Nullable List<CalendarDtos.EventResource> items) {
        if (items == null) {
            return;
        }
        for (CalendarDtos.EventResource item : items) {
            if (item.id == null) {
                continue;
            }
            Map<String, String> marks = item.extendedProperties == null
                    ? null : item.extendedProperties.privateProps;
            out.add(new RemoteEvent(item.id,
                    marks == null ? null : marks.get(CalendarDtos.PROP_TRIP),
                    marks == null ? null : marks.get(CalendarDtos.PROP_STOP),
                    marks == null ? null : marks.get(CalendarDtos.PROP_HASH)));
        }
    }

    private void insert(CalendarCaller caller, String calendarId, EventDraft draft)
            throws CalendarSyncException, CalendarGone {
        CalendarDtos.EventBody body = CalendarDtos.EventBody.from(draft, false);
        CalendarCaller.Reply<CalendarDtos.EventResource> reply =
                caller.send(bearer -> api.insertEvent(bearer, calendarId, body));
        if (reply.code == 409) {
            update(caller, calendarId, draft, true); // the id exists as a deleted event: revive it
            return;
        }
        failIfGone(reply.code);
        reply.orThrow();
    }

    private void update(CalendarCaller caller, String calendarId, EventDraft draft,
                        boolean confirmed) throws CalendarSyncException, CalendarGone {
        CalendarDtos.EventBody body = CalendarDtos.EventBody.from(draft, confirmed);
        CalendarCaller.Reply<CalendarDtos.EventResource> reply = caller.send(bearer ->
                api.updateEvent(bearer, calendarId, draft.eventId,
                        CalendarHttp.SEND_UPDATES_NONE, body));
        if (!confirmed && GoogleErrorClassifier.isGone(reply.code)) {
            insert(caller, calendarId, draft); // the event vanished after the list: re-create it
            return;
        }
        failIfGone(reply.code);
        reply.orThrow();
    }

    private void delete(CalendarCaller caller, String calendarId, String eventId)
            throws CalendarSyncException {
        CalendarCaller.Reply<Void> reply = caller.send(bearer ->
                api.deleteEvent(bearer, calendarId, eventId, CalendarHttp.SEND_UPDATES_NONE));
        if (!GoogleErrorClassifier.isGone(reply.code)) {
            reply.orThrow(); // 404/410: already gone, which is what we wanted
        }
    }

    private static void failIfGone(int code) throws CalendarGone {
        if (GoogleErrorClassifier.isGone(code)) {
            throw new CalendarGone();
        }
    }
}
