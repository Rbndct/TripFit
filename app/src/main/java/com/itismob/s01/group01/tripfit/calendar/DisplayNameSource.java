package com.itismob.s01.group01.tripfit.calendar;

/** Supplies the name of the calendar to create. */
public interface DisplayNameSource {

    /**
     * The full calendar summary ("Trippings - &lt;name&gt;"). Best effort: any lookup failure falls
     * back to the email's local part, so this never throws. May block on the network.
     */
    String calendarSummary(String email);
}
