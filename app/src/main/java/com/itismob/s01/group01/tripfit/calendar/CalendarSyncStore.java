package com.itismob.s01.group01.tripfit.calendar;

import androidx.annotation.Nullable;

/** Remembers which Google calendar belongs to which signed-in user. Blocking: not for the main thread. */
public interface CalendarSyncStore {

    /** The user's calendar id, or null when none is known. */
    @Nullable
    String calendarId(@Nullable String userId);

    /** @throws IllegalStateException when the id was not persisted */
    void saveCalendarId(String userId, String calendarId);

    void clearCalendarId(String userId);
}
