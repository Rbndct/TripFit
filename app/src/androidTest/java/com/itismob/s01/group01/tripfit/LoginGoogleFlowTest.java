package com.itismob.s01.group01.tripfit;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.intent.Intents.intended;
import static androidx.test.espresso.intent.Intents.intending;
import static androidx.test.espresso.intent.matcher.IntentMatchers.hasComponent;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static org.junit.Assert.assertNotNull;
import static androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;

import android.app.Activity;
import android.app.Instrumentation;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.espresso.intent.Intents;
import androidx.test.espresso.matcher.ViewMatchers;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.itismob.s01.group01.tripfit.auth.AuthError;
import com.itismob.s01.group01.tripfit.auth.AuthRepository.SignUpOutcome;
import com.itismob.s01.group01.tripfit.auth.AuthResult;
import com.itismob.s01.group01.tripfit.auth.AuthService;
import com.itismob.s01.group01.tripfit.auth.GoogleIdTokenProvider;
import com.itismob.s01.group01.tripfit.auth.Session;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** "Continue with Google" against fakes installed on {@link TripFitTestApp}. Needs no Google account. */
@RunWith(AndroidJUnit4.class)
public class LoginGoogleFlowTest {

    /** Answers at once, on the calling (main) thread; the account sheet is never shown. */
    private static final class FakeProvider implements GoogleIdTokenProvider {
        /** Default outcome: a token with a known raw nonce. */
        Consumer<Callback> outcome = cb -> cb.onSuccess("fake-id-token", "fake-raw-nonce");
        int requests;
        int cancels;

        @Override
        public void requestIdToken(Callback callback) {
            requests++;
            outcome.accept(callback);
        }

        @Override
        public void cancel() {
            cancels++;
        }
    }

    private static final class FakeAuthService implements AuthService {
        AuthError failure;
        int idTokenCalls;
        String lastNonce;

        @Override
        public void signIn(String email, String password, AuthResult.Callback<Session> callback) {
            callback.onResult(AuthResult.failure(AuthError.UNKNOWN));
        }

        @Override
        public void signInWithIdToken(String idToken, String rawNonce,
                                      AuthResult.Callback<Session> callback) {
            idTokenCalls++;
            lastNonce = rawNonce;
            if (failure != null) {
                callback.onResult(AuthResult.failure(failure));
            } else {
                callback.onResult(AuthResult.success(
                        new Session("a", "r", 9_999_999_999L, "u", "g@example.test")));
            }
        }

        @Override
        public void signUp(String email, String password,
                           AuthResult.Callback<SignUpOutcome> callback) {
            callback.onResult(AuthResult.failure(AuthError.UNKNOWN));
        }
    }

    private FakeProvider provider;
    private FakeAuthService service;

    @Before
    public void installFakes() {
        provider = new FakeProvider();
        service = new FakeAuthService();
        app().setAuthServiceOverride(service);
        app().setGoogleProviderOverride(provider);
    }

    @After
    public void removeFakes() {
        app().setAuthServiceOverride(null);
        app().setGoogleProviderOverride(null);
    }

    private static TripFitTestApp app() {
        return (TripFitTestApp) ApplicationProvider.getApplicationContext();
    }

    private static void tapGoogle() {
        onView(withId(R.id.button_google)).perform(scrollTo(), click());
    }

    @Test
    public void success_exchangesTokenAndOpensHome() {
        Intents.init();
        try {
            intending(hasComponent(HomeActivity.class.getName()))
                    .respondWith(new Instrumentation.ActivityResult(Activity.RESULT_OK, null));
            try (ActivityScenario<LoginActivity> ignored =
                         ActivityScenario.launch(LoginActivity.class)) {
                tapGoogle();

                intended(hasComponent(HomeActivity.class.getName()));
                assertEquals(1, service.idTokenCalls);
                assertEquals("fake-raw-nonce", service.lastNonce);
            }
        } finally {
            Intents.release();
        }
    }

    @Test
    public void cancelled_showsNoMessageAndKeepsButtonsEnabled() {
        provider.outcome = GoogleIdTokenProvider.Callback::onCancelled;
        try (ActivityScenario<LoginActivity> ignored = ActivityScenario.launch(LoginActivity.class)) {
            tapGoogle();

            onView(withId(R.id.text_message))
                    .check(matches(withEffectiveVisibility(ViewMatchers.Visibility.GONE)));
            onView(withId(R.id.button_google)).check(matches(isEnabled()));
            onView(withId(R.id.button_submit)).check(matches(isEnabled()));
            assertEquals(0, service.idTokenCalls);
            assertEquals(1, provider.requests);
        }
    }

    @Test
    public void noGoogleAccount_showsThatMessage() {
        provider.outcome = cb -> cb.onError(GoogleIdTokenProvider.ErrorKind.NO_GOOGLE_ACCOUNT);
        try (ActivityScenario<LoginActivity> ignored = ActivityScenario.launch(LoginActivity.class)) {
            tapGoogle();

            onView(withText(R.string.auth_error_no_google_account)).check(matches(isDisplayed()));
        }
    }

    @Test
    public void notConfigured_showsUnavailableMessageWithoutCrashing() {
        provider.outcome = cb -> cb.onError(GoogleIdTokenProvider.ErrorKind.NOT_CONFIGURED);
        try (ActivityScenario<LoginActivity> ignored = ActivityScenario.launch(LoginActivity.class)) {
            tapGoogle();

            onView(withText(R.string.auth_error_google_unavailable)).check(matches(isDisplayed()));
        }
    }

    @Test
    public void serverRejectsToken_showsGoogleRejectedNotPasswordMessage() {
        service.failure = AuthError.GOOGLE_REJECTED;
        try (ActivityScenario<LoginActivity> ignored = ActivityScenario.launch(LoginActivity.class)) {
            tapGoogle();

            onView(withText(R.string.auth_error_google_rejected)).check(matches(isDisplayed()));
            onView(withText(R.string.auth_error_bad_credentials)).check(doesNotExist());
        }
    }

    @Test
    public void answerArrivingAfterRotation_stillSignsIn() {
        AtomicReference<GoogleIdTokenProvider.Callback> held = new AtomicReference<>();
        provider.outcome = held::set; // the account sheet stays open
        Intents.init();
        try {
            intending(hasComponent(HomeActivity.class.getName()))
                    .respondWith(new Instrumentation.ActivityResult(Activity.RESULT_OK, null));
            try (ActivityScenario<LoginActivity> scenario =
                         ActivityScenario.launch(LoginActivity.class)) {
                tapGoogle();
                assertNotNull(held.get());
                scenario.recreate(); // rotation: must not cancel the request

                scenario.onActivity(activity -> held.get().onSuccess("fake-id-token", "fake-raw-nonce"));

                intended(hasComponent(HomeActivity.class.getName()));
                assertEquals(1, service.idTokenCalls);
                assertEquals(0, provider.cancels);
            }
        } finally {
            Intents.release();
        }
    }

    @Test
    public void errorArrivingAfterRotation_isShownOnTheNewScreen() {
        AtomicReference<GoogleIdTokenProvider.Callback> held = new AtomicReference<>();
        provider.outcome = held::set;
        try (ActivityScenario<LoginActivity> scenario = ActivityScenario.launch(LoginActivity.class)) {
            tapGoogle();
            assertNotNull(held.get());
            scenario.recreate();

            scenario.onActivity(activity ->
                    held.get().onError(GoogleIdTokenProvider.ErrorKind.NO_GOOGLE_ACCOUNT));

            onView(withText(R.string.auth_error_no_google_account)).check(matches(isDisplayed()));
            onView(withId(R.id.button_google)).check(matches(isEnabled()));
        }
    }

    @Test
    public void closingTheScreenWhileSheetIsOpen_cancelsTheRequest() {
        provider.outcome = cb -> { };
        try (ActivityScenario<LoginActivity> scenario = ActivityScenario.launch(LoginActivity.class)) {
            tapGoogle();

            scenario.onActivity(LoginActivity::finish);
            scenario.moveToState(Lifecycle.State.DESTROYED); // waits for onDestroy
            assertEquals(1, provider.cancels);
        }
    }
}
