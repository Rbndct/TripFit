package com.itismob.s01.group01.tripfit.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.R;

import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

public class CalendarSyncMessagesTest {

    @Test
    public void everyFailureHasADistinctMessageExceptACancelledConsent() {
        Set<Integer> seen = new HashSet<>();
        for (CalendarSyncError kind : CalendarSyncError.values()) {
            int message = CalendarSyncMessages.forError(kind);
            if (kind == CalendarSyncError.CONSENT_CANCELLED) {
                assertEquals(0, message);
            } else {
                assertNotEquals(kind.name(), 0, message);
                if (kind != CalendarSyncError.INVALID_TRIP_DATE) {
                    assertTrue(kind.name() + " shares a message", seen.add(message));
                }
            }
        }
    }

    @Test
    public void invalidDateReusesTheExistingExportMessage() {
        assertEquals(R.string.calendar_invalid_date,
                CalendarSyncMessages.forError(CalendarSyncError.INVALID_TRIP_DATE));
    }
}
