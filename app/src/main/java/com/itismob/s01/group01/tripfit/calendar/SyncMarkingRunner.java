package com.itismob.s01.group01.tripfit.calendar;

import com.itismob.s01.group01.tripfit.prototype.TripSnapshot;

import java.util.function.Consumer;

/** Marks a trip as synced when its sync succeeds, whether or not any screen is still open. */
public final class SyncMarkingRunner implements CalendarSyncRunner {

    private final CalendarSyncRunner delegate;
    private final Consumer<String> markSynced;

    public SyncMarkingRunner(CalendarSyncRunner delegate, Consumer<String> markSynced) {
        this.delegate = delegate;
        this.markSynced = markSynced;
    }

    @Override
    public SyncReport sync(TripSnapshot trip, String userId, String email)
            throws CalendarSyncException {
        SyncReport report = delegate.sync(trip, userId, email);
        markSynced.accept(trip.id);
        return report;
    }
}
