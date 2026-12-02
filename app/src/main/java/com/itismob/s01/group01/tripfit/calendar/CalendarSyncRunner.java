package com.itismob.s01.group01.tripfit.calendar;

import com.itismob.s01.group01.tripfit.prototype.TripSnapshot;

/** What the ViewModel needs from the sync engine; {@link CalendarSyncService} is the real one. */
public interface CalendarSyncRunner {

    /** Blocking: never call from the main thread. */
    SyncReport sync(TripSnapshot trip, String userId, String email) throws CalendarSyncException;
}
