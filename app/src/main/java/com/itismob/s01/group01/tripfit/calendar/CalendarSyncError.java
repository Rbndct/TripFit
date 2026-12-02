package com.itismob.s01.group01.tripfit.calendar;

/** Why a calendar sync did not finish. Each kind maps to one user-facing message. */
public enum CalendarSyncError {
    NOT_SIGNED_IN,
    OFFLINE,
    PLAY_SERVICES_OUTDATED,
    /** The user closed the consent screen: the UI shows nothing. */
    CONSENT_CANCELLED,
    /** The account or its school admin did not allow Calendar access. */
    ACCESS_BLOCKED,
    /** The Calendar API is switched off for the app's Google project. */
    API_NOT_ENABLED,
    TOKEN_EXPIRED,
    RATE_LIMITED,
    SERVER,
    INVALID_TRIP_DATE,
    SAMPLE_TRIP,
    UNKNOWN
}
