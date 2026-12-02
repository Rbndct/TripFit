package com.itismob.s01.group01.tripfit.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class SyncPlannerTest {

    private static EventDraft draft(String stop, String name) {
        return new EventDraft("trip-1", stop, name, "", "", "2026-12-01T09:00:00",
                "2026-12-01T10:00:00", "UTC");
    }

    private static RemoteEvent remoteOf(EventDraft draft) {
        return new RemoteEvent(draft.eventId, draft.tripId, draft.stopId, draft.hash);
    }

    private static SyncPlanner.Plan plan(List<EventDraft> desired, List<RemoteEvent> remote) {
        return SyncPlanner.plan("trip-1", desired, remote);
    }

    @Test
    public void everythingIsNewOnAFirstSync() {
        SyncPlanner.Plan plan = plan(Arrays.asList(draft("a", "A"), draft("b", "B")),
                Collections.<RemoteEvent>emptyList());
        assertEquals(2, plan.inserts.size());
        assertTrue(plan.updates.isEmpty());
        assertTrue(plan.deleteIds.isEmpty());
        assertEquals(0, plan.unchanged);
    }

    @Test
    public void sameHashIsSkipped() {
        EventDraft a = draft("a", "A");
        SyncPlanner.Plan plan = plan(Collections.singletonList(a),
                Collections.singletonList(remoteOf(a)));
        assertTrue(plan.inserts.isEmpty());
        assertTrue(plan.updates.isEmpty());
        assertTrue(plan.deleteIds.isEmpty());
        assertEquals(1, plan.unchanged);
    }

    @Test
    public void differentHashIsAnUpdate() {
        EventDraft old = draft("a", "A");
        EventDraft edited = draft("a", "A renamed");
        SyncPlanner.Plan plan = plan(Collections.singletonList(edited),
                Collections.singletonList(remoteOf(old)));
        assertEquals(1, plan.updates.size());
        assertEquals(edited.eventId, plan.updates.get(0).eventId);
        assertTrue(plan.inserts.isEmpty());
    }

    @Test
    public void aRemoteEventWithoutAHashIsUpdated() {
        EventDraft a = draft("a", "A");
        RemoteEvent bare = new RemoteEvent(a.eventId, "trip-1", "a", null);
        assertEquals(1, plan(Collections.singletonList(a), Collections.singletonList(bare))
                .updates.size());
    }

    @Test
    public void aRemovedStopIsDeleted() {
        EventDraft a = draft("a", "A");
        EventDraft gone = draft("gone", "Gone");
        SyncPlanner.Plan plan = plan(Collections.singletonList(a),
                Arrays.asList(remoteOf(a), remoteOf(gone)));
        assertEquals(Collections.singletonList(gone.eventId), plan.deleteIds);
        assertEquals(1, plan.unchanged);
    }

    @Test
    public void neverDeletesAnotherTripsEvents() {
        EventDraft other = new EventDraft("trip-2", "x", "X", "", "", "2026-12-01T09:00:00",
                "2026-12-01T10:00:00", "UTC");
        RemoteEvent foreign = remoteOf(other);
        RemoteEvent unlabelled = new RemoteEvent("someid", null, null, null);
        SyncPlanner.Plan plan = plan(Collections.<EventDraft>emptyList(),
                Arrays.asList(foreign, unlabelled));
        assertTrue(plan.deleteIds.isEmpty());
    }

    @Test
    public void aForeignEventWithADesiredIdDoesNotCountAsExisting() {
        EventDraft a = draft("a", "A");
        RemoteEvent foreign = new RemoteEvent(a.eventId, "trip-2", "a", a.hash);
        SyncPlanner.Plan plan = plan(Collections.singletonList(a),
                Collections.singletonList(foreign));
        assertEquals(1, plan.inserts.size());
        assertEquals(0, plan.unchanged);
    }

    @Test
    public void mixedChangesAreSplitCorrectly() {
        EventDraft same = draft("same", "S");
        EventDraft oldEdit = draft("edit", "E");
        EventDraft newEdit = draft("edit", "E2");
        EventDraft fresh = draft("fresh", "F");
        EventDraft gone = draft("gone", "G");
        SyncPlanner.Plan plan = plan(Arrays.asList(same, newEdit, fresh),
                Arrays.asList(remoteOf(same), remoteOf(oldEdit), remoteOf(gone)));
        assertEquals(1, plan.inserts.size());
        assertEquals(1, plan.updates.size());
        assertEquals(1, plan.deleteIds.size());
        assertEquals(1, plan.unchanged);
    }
}
