package com.itismob.s01.group01.tripfit.calendar;

/**
 * Where a sync gets its Google access token. Blocking: called from the sync thread, never the
 * main thread. Implementations keep the token in memory only.
 */
public interface CalendarTokenSource {

    /** The current access token. @throws CalendarSyncException when there is none (NOT_SIGNED_IN) */
    String current() throws CalendarSyncException;

    /**
     * A fresh token after Google rejected {@code staleToken} (401). Only works without UI when
     * consent was already given; otherwise it fails (TOKEN_EXPIRED).
     */
    String reauthorize(String staleToken) throws CalendarSyncException;

    /** Checked before each request: throws NOT_SIGNED_IN once the user signed out mid-sync. */
    default void ensureActive() throws CalendarSyncException {
    }
}
