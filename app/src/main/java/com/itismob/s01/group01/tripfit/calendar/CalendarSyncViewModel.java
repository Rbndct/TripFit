package com.itismob.s01.group01.tripfit.calendar;

import android.app.Activity;
import android.content.Intent;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.itismob.s01.group01.tripfit.R;
import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;
import com.itismob.s01.group01.tripfit.prototype.TripFormRules;
import com.itismob.s01.group01.tripfit.prototype.TripSnapshot;
import com.itismob.s01.group01.tripfit.viewmodel.Event;

import java.util.concurrent.Executor;

/**
 * Drives one Google Calendar sync: checks the trip, gets a token (possibly via a consent screen
 * the Activity launches), runs the sync off the main thread and reports a single outcome.
 * Survives rotation; holds no tokens itself (they live in {@link CalendarTokenHolder}).
 */
public final class CalendarSyncViewModel extends ViewModel {

    /** Who is signed in; blocking, called off the main thread. Null when signed out. */
    public interface AccountSource {
        @Nullable
        CalendarAccount current();
    }

    /** The result of a sync attempt. {@code message} is 0 when nothing should be shown. */
    public static final class Outcome {
        @Nullable
        public final CalendarSyncError error;
        public final int message;
        @Nullable
        public final SyncReport report;

        private Outcome(@Nullable CalendarSyncError error, int message, @Nullable SyncReport report) {
            this.error = error;
            this.message = message;
            this.report = report;
        }

        public boolean isSuccess() {
            return error == null;
        }
    }

    private final AccountSource accounts;
    private final CalendarAuthorizer authorizer;
    private final CalendarTokenHolder tokens;
    private final CalendarSyncRunner runner;
    private final Executor io;
    private final Executor main;
    private final MutableLiveData<Boolean> busy = new MutableLiveData<>(false);
    private final MutableLiveData<Outcome> outcome = new MutableLiveData<>();
    private final MutableLiveData<Event<ConsentRequest>> consent = new MutableLiveData<>();
    private volatile TripSnapshot pendingTrip;
    private volatile CalendarAccount pendingAccount;

    private final CalendarAuthorizer.Listener authorized = new CalendarAuthorizer.Listener() {
        @Override
        public void onToken(String accessToken) {
            CalendarAccount account = pendingAccount;
            if (account == null) {
                return;
            }
            tokens.set(account.email, accessToken);
            io.execute(CalendarSyncViewModel.this::runSync);
        }

        @Override
        public void onNeedsConsent(ConsentRequest request) {
            main.execute(() -> consent.setValue(new Event<>(request)));
        }

        @Override
        public void onFailure(CalendarSyncError kind) {
            finish(kind, null);
        }
    };

    public CalendarSyncViewModel(AccountSource accounts, CalendarAuthorizer authorizer,
                                 CalendarTokenHolder tokens, CalendarSyncRunner runner,
                                 Executor io, Executor main) {
        this.accounts = accounts;
        this.authorizer = authorizer;
        this.tokens = tokens;
        this.runner = runner;
        this.io = io;
        this.main = main;
    }

    public LiveData<Boolean> busy() {
        return busy;
    }

    public boolean isBusy() {
        return Boolean.TRUE.equals(busy.getValue());
    }

    public LiveData<Outcome> outcome() {
        return outcome;
    }

    public void consumeOutcome() {
        outcome.setValue(null);
    }

    /** A consent screen to launch; deliver its result with {@link #onConsentResult}. */
    public LiveData<Event<ConsentRequest>> consent() {
        return consent;
    }

    /** Main thread. Ignored while a sync is already running. */
    public void sync(@Nullable TripSnapshot trip) {
        if (trip == null || isBusy()) {
            return;
        }
        CalendarSyncError rejected = reject(trip);
        if (rejected != null) {
            outcome.setValue(failure(rejected));
            return;
        }
        busy.setValue(true);
        pendingTrip = trip;
        io.execute(this::lookUpAccountThenAuthorize);
    }

    @Nullable
    private static CalendarSyncError reject(TripSnapshot trip) {
        if (trip.sample || SampleTripSeed.SEED_TRIP_ID.equals(trip.id)) {
            return CalendarSyncError.SAMPLE_TRIP;
        }
        return TripFormRules.isValidIsoDate(trip.startDate) ? null : CalendarSyncError.INVALID_TRIP_DATE;
    }

    private void lookUpAccountThenAuthorize() {
        CalendarAccount account;
        try {
            account = accounts.current();
        } catch (RuntimeException e) {
            account = null;
        }
        if (account == null) {
            finish(CalendarSyncError.NOT_SIGNED_IN, null);
            return;
        }
        pendingAccount = account;
        String email = account.email;
        main.execute(() -> authorizer.authorize(email, null, authorized));
    }

    /** Main thread: the consent screen returned. */
    public void onConsentResult(int resultCode, @Nullable Intent data) {
        if (pendingAccount == null || !isBusy()) {
            return;
        }
        if (resultCode != Activity.RESULT_OK) {
            finish(CalendarSyncError.CONSENT_CANCELLED, null);
            return;
        }
        authorizer.resultFromIntent(data, authorized);
    }

    private void runSync() {
        TripSnapshot trip = pendingTrip;
        CalendarAccount account = pendingAccount;
        if (trip == null || account == null) {
            return;
        }
        try {
            finish(null, runner.sync(trip, account.userId, account.email));
        } catch (CalendarSyncException e) {
            finish(e.kind(), null);
        } catch (RuntimeException e) {
            finish(CalendarSyncError.UNKNOWN, null);
        }
    }

    private void finish(@Nullable CalendarSyncError error, @Nullable SyncReport report) {
        main.execute(() -> {
            tokens.clear(); // the next sync re-authorizes silently
            pendingTrip = null;
            pendingAccount = null;
            busy.setValue(false);
            outcome.setValue(error == null
                    ? new Outcome(null, R.string.calendar_sync_done, report) : failure(error));
        });
    }

    private static Outcome failure(CalendarSyncError error) {
        return new Outcome(error, CalendarSyncMessages.forError(error), null);
    }
}
