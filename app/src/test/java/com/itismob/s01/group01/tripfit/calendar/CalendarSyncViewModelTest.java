package com.itismob.s01.group01.tripfit.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Intent;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.R;
import com.itismob.s01.group01.tripfit.prototype.TripSnapshot;
import com.itismob.s01.group01.tripfit.viewmodel.Event;
import com.itismob.s01.group01.tripfit.viewmodel.MainThreadRule;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

public class CalendarSyncViewModelTest {

    @Rule
    public final MainThreadRule mainThread = new MainThreadRule();

    private static final CalendarAccount ACCOUNT = new CalendarAccount("user-1", "ana@example.com");

    private static final class FakeAuthorizer implements CalendarAuthorizer {
        final List<String> requests = new ArrayList<>();
        int intentResults;
        Consumer<Listener> onAuthorize = l -> l.onToken("tok");
        Consumer<Listener> onIntent = l -> l.onToken("tok-after-consent");

        @Override
        public void authorize(String email, @Nullable String staleToken, Listener l) {
            requests.add(email + "|" + staleToken);
            onAuthorize.accept(l);
        }

        @Override
        public void resultFromIntent(@Nullable Intent data, Listener l) {
            intentResults++;
            onIntent.accept(l);
        }
    }

    private static final class FakeRunner implements CalendarSyncRunner {
        final List<String> calls = new ArrayList<>();
        CalendarSyncException failure;
        RuntimeException crash;
        Boolean busyDuringRun;
        String tokenDuringRun;
        CalendarTokenHolder tokens;
        CalendarSyncViewModel viewModel;

        @Override
        public SyncReport sync(TripSnapshot trip, String userId, String email)
                throws CalendarSyncException {
            calls.add(trip.id + "|" + userId + "|" + email);
            busyDuringRun = viewModel.isBusy();
            tokenDuringRun = tokens.current();
            if (failure != null) {
                throw failure;
            }
            if (crash != null) {
                throw crash;
            }
            return new SyncReport(true, 2, 0, 0, 0);
        }
    }

    private FakeAuthorizer authorizer;
    private FakeRunner runner;
    private CalendarTokenHolder tokens;
    private CalendarAccount account;
    private CalendarSyncViewModel viewModel;

    @Before
    public void setUp() {
        authorizer = new FakeAuthorizer();
        runner = new FakeRunner();
        tokens = new CalendarTokenHolder(authorizer, 100);
        account = ACCOUNT;
        viewModel = new CalendarSyncViewModel(() -> account, authorizer, tokens, runner,
                Runnable::run, Runnable::run);
        runner.viewModel = viewModel;
        runner.tokens = tokens;
    }

    private void assertTokenCleared() {
        assertEquals(CalendarSyncError.TOKEN_EXPIRED, org.junit.Assert.assertThrows(
                CalendarSyncException.class, tokens::current).kind());
    }

    @Test
    public void theTokenIsUsedDuringTheSyncThenForgotten() {
        viewModel.sync(trip());
        assertEquals("tok", runner.tokenDuringRun);
        assertTokenCleared();
    }

    @Test
    public void theTokenIsForgottenWhenTheSyncFails() {
        runner.failure = new CalendarSyncException(CalendarSyncError.OFFLINE);
        viewModel.sync(trip());
        assertEquals(CalendarSyncError.OFFLINE, outcome().error);
        assertTokenCleared();
    }

    @Test
    public void theTokenIsForgottenWhenAuthorizationFails() {
        authorizer.onAuthorize = l -> {
            tokens.set("ana@example.com", "left-over");
            l.onFailure(CalendarSyncError.CONSENT_CANCELLED);
        };
        viewModel.sync(trip());
        assertTokenCleared();
    }

    private static TripSnapshot trip() {
        TripSnapshot trip = new TripSnapshot();
        trip.id = "trip-1";
        trip.startDate = "2026-12-01";
        return trip;
    }

    private CalendarSyncViewModel.Outcome outcome() {
        return viewModel.outcome().getValue();
    }

    @Test
    public void syncAuthorizesThenRunsAndReportsSuccess() throws Exception {
        viewModel.sync(trip());
        assertEquals(1, authorizer.requests.size());
        assertEquals("ana@example.com|null", authorizer.requests.get(0));
        assertTokenCleared();
        assertEquals("trip-1|user-1|ana@example.com", runner.calls.get(0));
        assertTrue(runner.busyDuringRun);
        assertFalse(viewModel.isBusy());
        assertTrue(outcome().isSuccess());
        assertEquals(R.string.calendar_sync_done, outcome().message);
        assertEquals(2, outcome().report.inserted);
    }

    @Test
    public void consentIsAskedForThenTheSyncContinues() throws Exception {
        ConsentRequest consent = new ConsentRequest(null);
        authorizer.onAuthorize = l -> l.onNeedsConsent(consent);
        viewModel.sync(trip());
        Event<ConsentRequest> event = viewModel.consent().getValue();
        assertNotNull(event);
        assertSame(consent, event.consume());
        assertTrue(viewModel.isBusy());
        assertTrue(runner.calls.isEmpty());

        viewModel.onConsentResult(Activity.RESULT_OK, new Intent());
        assertEquals(1, authorizer.intentResults);
        assertEquals("tok-after-consent", runner.tokenDuringRun);
        assertTokenCleared();
        assertEquals(1, runner.calls.size());
        assertTrue(outcome().isSuccess());
        assertFalse(viewModel.isBusy());
    }

    @Test
    public void aClosedConsentScreenEndsQuietly() {
        authorizer.onAuthorize = l -> l.onNeedsConsent(new ConsentRequest(null));
        viewModel.sync(trip());
        viewModel.onConsentResult(Activity.RESULT_CANCELED, null);
        assertEquals(0, authorizer.intentResults);
        assertEquals(CalendarSyncError.CONSENT_CANCELLED, outcome().error);
        assertEquals(0, outcome().message);
        assertFalse(viewModel.isBusy());
        assertTrue(runner.calls.isEmpty());
    }

    @Test
    public void aConsentResultNobodyAskedForIsIgnored() {
        viewModel.onConsentResult(Activity.RESULT_OK, new Intent());
        assertEquals(0, authorizer.intentResults);
        assertNull(outcome());
    }

    @Test
    public void anAuthorizationFailureIsShownAndNothingRuns() {
        authorizer.onAuthorize = l -> l.onFailure(CalendarSyncError.PLAY_SERVICES_OUTDATED);
        viewModel.sync(trip());
        assertEquals(CalendarSyncError.PLAY_SERVICES_OUTDATED, outcome().error);
        assertEquals(R.string.calendar_error_play_services, outcome().message);
        assertTrue(runner.calls.isEmpty());
        assertFalse(viewModel.isBusy());
    }

    @Test
    public void signedOutIsReportedWithoutAskingGoogle() {
        account = null;
        viewModel.sync(trip());
        assertEquals(CalendarSyncError.NOT_SIGNED_IN, outcome().error);
        assertTrue(authorizer.requests.isEmpty());
        assertFalse(viewModel.isBusy());
    }

    @Test
    public void theSampleTripIsRejectedUpFront() {
        TripSnapshot sample = trip();
        sample.sample = true;
        viewModel.sync(sample);
        assertEquals(CalendarSyncError.SAMPLE_TRIP, outcome().error);
        assertTrue(authorizer.requests.isEmpty());
        assertFalse(viewModel.isBusy());
    }

    @Test
    public void anInvalidDateIsRejectedUpFront() {
        TripSnapshot bad = trip();
        bad.startDate = "";
        viewModel.sync(bad);
        assertEquals(CalendarSyncError.INVALID_TRIP_DATE, outcome().error);
        assertEquals(R.string.calendar_invalid_date, outcome().message);
        assertTrue(authorizer.requests.isEmpty());
    }

    @Test
    public void aSyncFailureIsMappedToItsMessage() {
        runner.failure = new CalendarSyncException(CalendarSyncError.RATE_LIMITED);
        viewModel.sync(trip());
        assertEquals(CalendarSyncError.RATE_LIMITED, outcome().error);
        assertEquals(R.string.calendar_error_rate_limited, outcome().message);
        assertFalse(viewModel.isBusy());
    }

    @Test
    public void anUnexpectedCrashIsUnknown() {
        runner.crash = new IllegalStateException("secret detail");
        viewModel.sync(trip());
        assertEquals(CalendarSyncError.UNKNOWN, outcome().error);
        assertFalse(viewModel.isBusy());
    }

    @Test
    public void aSecondSyncWhileBusyIsIgnored() {
        authorizer.onAuthorize = l -> l.onNeedsConsent(new ConsentRequest(null));
        viewModel.sync(trip());
        viewModel.sync(trip());
        assertEquals(1, authorizer.requests.size());
    }

    @Test
    public void consumingTheOutcomeClearsIt() {
        viewModel.sync(trip());
        viewModel.consumeOutcome();
        assertNull(outcome());
    }

    @Test
    public void aNullTripDoesNothing() {
        viewModel.sync(null);
        assertNull(outcome());
        assertFalse(viewModel.isBusy());
    }
}
