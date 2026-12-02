package com.itismob.s01.group01.tripfit.calendar;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Works out what to insert, update and delete so a re-sync creates no duplicates. Pure. */
public final class SyncPlanner {

    /** The outcome. Lists are unmodifiable. */
    public static final class Plan {
        public final List<EventDraft> inserts;
        public final List<EventDraft> updates;
        public final List<String> deleteIds;
        public final int unchanged;

        Plan(List<EventDraft> inserts, List<EventDraft> updates, List<String> deleteIds,
             int unchanged) {
            this.inserts = Collections.unmodifiableList(inserts);
            this.updates = Collections.unmodifiableList(updates);
            this.deleteIds = Collections.unmodifiableList(deleteIds);
            this.unchanged = unchanged;
        }
    }

    private SyncPlanner() {
    }

    /**
     * Only events labelled with {@code tripId} are considered: anything else on the calendar (other
     * trips, events the user added) is never touched.
     */
    public static Plan plan(String tripId, List<EventDraft> desired, List<RemoteEvent> remote) {
        Map<String, RemoteEvent> existing = new HashMap<>();
        for (RemoteEvent event : remote) {
            if (tripId.equals(event.tripId)) {
                existing.put(event.id, event);
            }
        }
        List<EventDraft> inserts = new ArrayList<>();
        List<EventDraft> updates = new ArrayList<>();
        Set<String> wanted = new HashSet<>();
        int unchanged = 0;
        for (EventDraft draft : desired) {
            wanted.add(draft.eventId);
            RemoteEvent found = existing.get(draft.eventId);
            if (found == null) {
                inserts.add(draft);
            } else if (draft.hash.equals(found.hash)) {
                unchanged++;
            } else {
                updates.add(draft);
            }
        }
        List<String> deletes = new ArrayList<>();
        for (String id : existing.keySet()) {
            if (!wanted.contains(id)) {
                deletes.add(id);
            }
        }
        Collections.sort(deletes);
        return new Plan(inserts, updates, deletes, unchanged);
    }
}
