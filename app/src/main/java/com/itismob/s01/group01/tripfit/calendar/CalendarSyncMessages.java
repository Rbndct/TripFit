package com.itismob.s01.group01.tripfit.calendar;

import androidx.annotation.StringRes;

import com.itismob.s01.group01.tripfit.R;

/** The user-facing text for each failure. No details: no tokens, bodies or stack traces. */
public final class CalendarSyncMessages {

    private CalendarSyncMessages() {
    }

    /** The string resource to show, or 0 when nothing should be shown (a cancelled consent). */
    @StringRes
    public static int forError(CalendarSyncError error) {
        switch (error) {
            case NOT_SIGNED_IN:
                return R.string.calendar_error_not_signed_in;
            case OFFLINE:
                return R.string.calendar_error_offline;
            case PLAY_SERVICES_OUTDATED:
                return R.string.calendar_error_play_services;
            case CONSENT_CANCELLED:
                return 0;
            case ACCESS_BLOCKED:
                return R.string.calendar_error_access_blocked;
            case API_NOT_ENABLED:
                return R.string.calendar_error_api_not_enabled;
            case TOKEN_EXPIRED:
                return R.string.calendar_error_token_expired;
            case RATE_LIMITED:
                return R.string.calendar_error_rate_limited;
            case SERVER:
                return R.string.calendar_error_server;
            case INVALID_TRIP_DATE:
                return R.string.calendar_invalid_date;
            case SAMPLE_TRIP:
                return R.string.calendar_error_sample;
            default:
                return R.string.calendar_error_unknown;
        }
    }
}
