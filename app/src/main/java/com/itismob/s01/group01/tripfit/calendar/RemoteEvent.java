package com.itismob.s01.group01.tripfit.calendar;

import androidx.annotation.Nullable;

/** What the planner needs to know about an event already on Google. Immutable. */
public final class RemoteEvent {

    public final String id;
    @Nullable
    public final String tripId;
    @Nullable
    public final String stopId;
    @Nullable
    public final String hash;

    public RemoteEvent(String id, @Nullable String tripId, @Nullable String stopId,
                       @Nullable String hash) {
        this.id = id;
        this.tripId = tripId;
        this.stopId = stopId;
        this.hash = hash;
    }
}
