package com.itismob.s01.group01.tripfit.calendar;

import android.content.Intent;

import androidx.annotation.Nullable;

/**
 * Gets a Google Calendar access token for the signed-in account. Asynchronous: exactly one
 * {@link Listener} method is called, usually on the main thread. Tokens are never persisted.
 */
public interface CalendarAuthorizer {

    interface Listener {
        void onToken(String accessToken);

        /** The user has to approve Calendar access: launch the request, then call {@link #resultFromIntent}. */
        void onNeedsConsent(ConsentRequest request);

        void onFailure(CalendarSyncError kind);
    }

    /**
     * @param staleToken a token Google just rejected, cleared before asking again; null the first time
     */
    void authorize(String email, @Nullable String staleToken, Listener listener);

    /** Continues after the consent screen returned {@code data}. */
    void resultFromIntent(@Nullable Intent data, Listener listener);

    /** Best effort: forget a cached token (sign-out). Never needs UI; failures are ignored. */
    default void revoke(String token) {
    }
}
