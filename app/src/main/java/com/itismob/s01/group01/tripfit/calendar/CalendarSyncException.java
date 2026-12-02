package com.itismob.s01.group01.tripfit.calendar;

import java.util.Objects;

/**
 * A sync failure. The message is only the kind's name: never a token, a response body or trip
 * content, so it is safe to log.
 */
public final class CalendarSyncException extends Exception {

    private final CalendarSyncError kind;

    public CalendarSyncException(CalendarSyncError kind) {
        super(Objects.requireNonNull(kind, "kind").name());
        this.kind = kind;
    }

    public CalendarSyncError kind() {
        return kind;
    }
}
