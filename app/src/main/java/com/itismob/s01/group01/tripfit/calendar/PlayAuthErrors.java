package com.itismob.s01.group01.tripfit.calendar;

import androidx.annotation.Nullable;

import com.google.android.gms.common.api.ApiException;

import java.io.IOException;

/** Maps Play services authorization failures to {@link CalendarSyncError}. Pure. */
final class PlayAuthErrors {

    private static final int SERVICE_MISSING = 1;
    private static final int SERVICE_UPDATE_REQUIRED = 2;
    private static final int SERVICE_DISABLED = 3;
    private static final int NETWORK_ERROR = 7;
    private static final int SERVICE_INVALID = 9;
    private static final int TIMEOUT = 15;
    private static final int CANCELED = 16;
    private static final int API_NOT_CONNECTED = 17;
    private static final int SIGN_IN_FAILED = 12500;
    private static final int SIGN_IN_CANCELLED = 12501;

    private PlayAuthErrors() {
    }

    static CalendarSyncError map(@Nullable Throwable error) {
        if (error instanceof ApiException) {
            return fromStatus(((ApiException) error).getStatusCode());
        }
        return error instanceof IOException ? CalendarSyncError.OFFLINE : CalendarSyncError.UNKNOWN;
    }

    private static CalendarSyncError fromStatus(int code) {
        switch (code) {
            case NETWORK_ERROR:
            case TIMEOUT:
                return CalendarSyncError.OFFLINE;
            case SERVICE_MISSING:
            case SERVICE_UPDATE_REQUIRED:
            case SERVICE_DISABLED:
            case SERVICE_INVALID:
            case API_NOT_CONNECTED:
                return CalendarSyncError.PLAY_SERVICES_OUTDATED;
            case CANCELED:
            case SIGN_IN_CANCELLED:
                return CalendarSyncError.CONSENT_CANCELLED;
            case SIGN_IN_FAILED:
                return CalendarSyncError.ACCESS_BLOCKED;
            default:
                return CalendarSyncError.UNKNOWN;
        }
    }
}
