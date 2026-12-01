package com.itismob.s01.group01.tripfit;

import android.app.Activity;

/**
 * Backstop for a dead session whose immediate Login start was blocked (API 29+ forbids starting
 * activities from the Application while the app is in the background). Every signed-in screen
 * calls {@link #routeIfExpired(Activity)} from {@code onStart}; the first one that runs after the
 * user returns sends them to Login with a cleared task and the "session expired" banner.
 * Home and Main extend AppCompatActivity directly, so this is a helper rather than base-class code.
 */
final class ExpiredSessionRouting {

    private ExpiredSessionRouting() {
    }

    /** Consumes the pending flag once. Returns true when it routed to Login. */
    static boolean routeIfExpired(Activity activity) {
        TripFitApp app = (TripFitApp) activity.getApplication();
        if (!app.sessionInvalidationHandler().consumePendingSessionExpired()) {
            return false;
        }
        activity.startActivity(LoginActivity.newClearTaskIntent(activity, true));
        return true;
    }
}
