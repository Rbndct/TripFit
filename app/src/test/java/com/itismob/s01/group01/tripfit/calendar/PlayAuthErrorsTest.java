package com.itismob.s01.group01.tripfit.calendar;

import static org.junit.Assert.assertEquals;

import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.Status;

import java.io.IOException;

import org.junit.Test;

public class PlayAuthErrorsTest {

    private static CalendarSyncError map(int statusCode) {
        return PlayAuthErrors.map(new ApiException(new Status(statusCode)));
    }

    @Test
    public void networkProblemsAreOffline() {
        assertEquals(CalendarSyncError.OFFLINE, map(7));  // NETWORK_ERROR
        assertEquals(CalendarSyncError.OFFLINE, map(15)); // TIMEOUT
        assertEquals(CalendarSyncError.OFFLINE, PlayAuthErrors.map(new IOException("x")));
    }

    @Test
    public void missingOrOldPlayServicesAreOutdated() {
        for (int code : new int[]{1, 2, 3, 9, 17}) { // missing, update required, disabled, invalid, API not connected
            assertEquals("status " + code, CalendarSyncError.PLAY_SERVICES_OUTDATED, map(code));
        }
    }

    @Test
    public void aClosedConsentScreenIsCancelled() {
        assertEquals(CalendarSyncError.CONSENT_CANCELLED, map(16));    // CANCELED
        assertEquals(CalendarSyncError.CONSENT_CANCELLED, map(12501)); // SIGN_IN_CANCELLED
    }

    @Test
    public void aRefusedSignInIsAccessBlocked() {
        assertEquals(CalendarSyncError.ACCESS_BLOCKED, map(12500));
    }

    @Test
    public void everythingElseIsUnknown() {
        assertEquals(CalendarSyncError.UNKNOWN, map(10)); // DEVELOPER_ERROR
        assertEquals(CalendarSyncError.UNKNOWN, map(8));  // INTERNAL_ERROR
        assertEquals(CalendarSyncError.UNKNOWN, PlayAuthErrors.map(new IllegalStateException("x")));
        assertEquals(CalendarSyncError.UNKNOWN, PlayAuthErrors.map(null));
    }
}
