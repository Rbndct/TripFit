package com.itismob.s01.group01.tripfit.calendar;

/** What a finished sync did, as counts only. Immutable. */
public final class SyncReport {

    public final boolean calendarCreated;
    public final int inserted;
    public final int updated;
    public final int deleted;
    public final int unchanged;

    public SyncReport(boolean calendarCreated, int inserted, int updated, int deleted,
                      int unchanged) {
        this.calendarCreated = calendarCreated;
        this.inserted = inserted;
        this.updated = updated;
        this.deleted = deleted;
        this.unchanged = unchanged;
    }

    @Override
    public String toString() {
        return "SyncReport{calendarCreated=" + calendarCreated + ", inserted=" + inserted
                + ", updated=" + updated + ", deleted=" + deleted + ", unchanged=" + unchanged + "}";
    }
}
