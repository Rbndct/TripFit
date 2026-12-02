package com.itismob.s01.group01.tripfit.calendar;

import androidx.annotation.Nullable;

/**
 * Keeps a paged listing finite even if the server misbehaves: at most {@link #MAX_PAGES} requests,
 * and a page token that repeats the one just asked for ends the listing as an error. One per listing.
 */
final class PageGuard {

    static final int MAX_PAGES = 40;

    @Nullable
    private String previous;
    private int pages;

    /**
     * Call after each page arrives. Returns the token to ask for next, or null when that was the
     * last page. @throws CalendarSyncException (UNKNOWN) when the paging will not end
     */
    @Nullable
    String advance(@Nullable String nextToken) throws CalendarSyncException {
        pages++;
        if (nextToken == null || nextToken.isEmpty()) {
            return null;
        }
        if (nextToken.equals(previous) || pages >= MAX_PAGES) {
            throw new CalendarSyncException(CalendarSyncError.UNKNOWN);
        }
        previous = nextToken;
        return nextToken;
    }
}
