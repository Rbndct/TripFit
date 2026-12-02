package com.itismob.s01.group01.tripfit.calendar;

import androidx.annotation.Nullable;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The Google access token for the current sync, in memory only: never written to disk, never
 * printed. Also the sync's {@link CalendarTokenSource}: on a 401 it silently asks the
 * {@link CalendarAuthorizer} for a new token (that only works if consent was already given).
 * Cleared on sign-out. Thread-safe.
 */
public final class CalendarTokenHolder implements CalendarTokenSource {

    /** Token and the account it belongs to, swapped as one immutable pair. */
    private static final class Held {
        final String email;
        final String token;

        Held(String email, String token) {
            this.email = email;
            this.token = token;
        }
    }

    private final CalendarAuthorizer authorizer;
    private final long reauthorizeTimeoutMs;
    private volatile Held held;

    public CalendarTokenHolder(CalendarAuthorizer authorizer, long reauthorizeTimeoutMs) {
        this.authorizer = authorizer;
        this.reauthorizeTimeoutMs = reauthorizeTimeoutMs;
    }

    public synchronized void set(String email, String token) {
        held = new Held(email, token);
    }

    /** Forgets the token; a sync still running stops at its next request. */
    public synchronized void clear() {
        held = null;
    }

    /** Sign-out: {@link #clear}, then ask Google to drop the cached token. Best effort. */
    public void signOut() {
        Held old = takeHeld();
        if (old == null) {
            return;
        }
        try {
            authorizer.revoke(old.token);
        } catch (RuntimeException e) {
            // best effort: the token is already forgotten here and expires within the hour
        }
    }

    private synchronized Held takeHeld() {
        Held old = held;
        held = null;
        return old;
    }

    private synchronized boolean replaceIfHeld(String email, String token) {
        if (held == null) {
            return false; // signed out while the new token was on its way
        }
        held = new Held(email, token);
        return true;
    }

    @Override
    public void ensureActive() throws CalendarSyncException {
        if (held == null) {
            throw new CalendarSyncException(CalendarSyncError.NOT_SIGNED_IN);
        }
    }

    @Override
    public String current() throws CalendarSyncException {
        Held now = held;
        if (now == null) {
            throw new CalendarSyncException(CalendarSyncError.TOKEN_EXPIRED);
        }
        return now.token;
    }

    @Override
    public String reauthorize(String staleToken) throws CalendarSyncException {
        Held now = held;
        if (now == null) {
            throw new CalendarSyncException(CalendarSyncError.NOT_SIGNED_IN);
        }
        Outcome outcome = askAuthorizer(now.email, staleToken);
        if (outcome.token == null) {
            throw new CalendarSyncException(outcome.error);
        }
        if (!replaceIfHeld(now.email, outcome.token)) {
            throw new CalendarSyncException(CalendarSyncError.NOT_SIGNED_IN);
        }
        return outcome.token;
    }

    /** What the authorizer answered: a token or an error kind. */
    private static final class Outcome {
        @Nullable
        final String token;
        final CalendarSyncError error;

        Outcome(@Nullable String token, CalendarSyncError error) {
            this.token = token;
            this.error = error;
        }
    }

    private Outcome askAuthorizer(String email, String staleToken) throws CalendarSyncException {
        AtomicReference<Outcome> answer = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        authorizer.authorize(email, staleToken, new CalendarAuthorizer.Listener() {
            @Override
            public void onToken(String accessToken) {
                answer.set(new Outcome(accessToken, CalendarSyncError.UNKNOWN));
                done.countDown();
            }

            @Override
            public void onNeedsConsent(ConsentRequest request) {
                // No UI from a background thread: the user has to tap sync again.
                answer.set(new Outcome(null, CalendarSyncError.TOKEN_EXPIRED));
                done.countDown();
            }

            @Override
            public void onFailure(CalendarSyncError kind) {
                answer.set(new Outcome(null, kind));
                done.countDown();
            }
        });
        try {
            if (!done.await(reauthorizeTimeoutMs, TimeUnit.MILLISECONDS)) {
                return new Outcome(null, CalendarSyncError.TOKEN_EXPIRED);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CalendarSyncException(CalendarSyncError.UNKNOWN);
        }
        return answer.get();
    }

    @Override
    public String toString() {
        return "CalendarTokenHolder{<redacted>}";
    }
}
