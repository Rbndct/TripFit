package com.itismob.s01.group01.tripfit;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.pressImeActionButton;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.intent.Intents.intended;
import static androidx.test.espresso.intent.Intents.intending;
import static androidx.test.espresso.intent.matcher.IntentMatchers.hasComponent;
import static androidx.test.espresso.matcher.ViewMatchers.hasFocus;
import static androidx.test.espresso.matcher.ViewMatchers.isChecked;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Build;
import android.text.InputFilter;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.espresso.intent.Intents;
import androidx.test.espresso.matcher.ViewMatchers;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.material.textfield.TextInputLayout;
import com.itismob.s01.group01.tripfit.auth.AuthError;
import com.itismob.s01.group01.tripfit.auth.AuthRepository.SignUpOutcome;
import com.itismob.s01.group01.tripfit.auth.AuthResult;
import com.itismob.s01.group01.tripfit.auth.AuthService;
import com.itismob.s01.group01.tripfit.auth.Session;

import org.hamcrest.Description;
import org.hamcrest.Matcher;
import org.hamcrest.TypeSafeMatcher;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.List;

/** Login screen against a fake {@link AuthService} installed on {@link TripFitTestApp}. */
@RunWith(AndroidJUnit4.class)
public class LoginFlowTest {

    private static final String EMAIL = "traveler@example.com";
    private static final String PASSWORD = "correct horse battery";

    /** Answers every call at once on the calling (main) thread with a preset result. */
    private static final class FakeAuthService implements AuthService {
        @Nullable AuthError failure;
        boolean signUpNeedsConfirmation;
        int signInCalls;
        int signUpCalls;

        @Override
        public void signIn(String email, String password, AuthResult.Callback<Session> callback) {
            signInCalls++;
            callback.onResult(failure != null
                    ? AuthResult.failure(failure)
                    : AuthResult.success(new Session("a", "r", 9_999_999_999L, "u", email)));
        }

        @Override
        public void signInWithIdToken(String idToken, String rawNonce,
                                      AuthResult.Callback<Session> callback) {
            callback.onResult(AuthResult.failure(AuthError.UNKNOWN));
        }

        @Override
        public void signUp(String email, String password,
                           AuthResult.Callback<SignUpOutcome> callback) {
            signUpCalls++;
            if (failure != null) {
                callback.onResult(AuthResult.failure(failure));
            } else if (signUpNeedsConfirmation) {
                callback.onResult(AuthResult.success(SignUpOutcome.checkEmail()));
            } else {
                callback.onResult(AuthResult.success(SignUpOutcome.signedIn(
                        new Session("a", "r", 9_999_999_999L, "u", email))));
            }
        }
    }

    private FakeAuthService service;

    @Before
    public void installFake() {
        service = new FakeAuthService();
        app().setAuthServiceOverride(service);
    }

    @After
    public void removeFake() {
        app().setAuthServiceOverride(null);
    }

    private static TripFitTestApp app() {
        return (TripFitTestApp) ApplicationProvider.getApplicationContext();
    }

    private static void fillAndSubmit(String email, String password) {
        onView(withId(R.id.input_email)).perform(replaceText(email));
        onView(withId(R.id.input_password)).perform(replaceText(password), closeSoftKeyboard());
        onView(withId(R.id.button_submit)).perform(scrollTo(), click());
    }

    @Test
    public void signIn_happyPath_opensHome() {
        Intents.init();
        try {
            // Home is stubbed out: this test is about Login handing over, not about Home.
            intending(hasComponent(HomeActivity.class.getName()))
                    .respondWith(new Instrumentation.ActivityResult(Activity.RESULT_OK, null));
            try (ActivityScenario<LoginActivity> ignored =
                         ActivityScenario.launch(LoginActivity.class)) {
                fillAndSubmit(EMAIL, PASSWORD);

                intended(hasComponent(HomeActivity.class.getName()));
                assertEquals(1, service.signInCalls);
            }
        } finally {
            Intents.release();
        }
    }

    @Test
    public void signIn_badCredentials_showsError() {
        service.failure = AuthError.BAD_CREDENTIALS;
        try (ActivityScenario<LoginActivity> ignored = ActivityScenario.launch(LoginActivity.class)) {
            fillAndSubmit(EMAIL, PASSWORD);

            onView(withText(R.string.auth_error_bad_credentials)).check(matches(isDisplayed()));
            onView(withId(R.id.button_submit)).check(matches(isEnabled()));
            onView(withId(R.id.progress_auth))
                    .check(matches(withEffectiveVisibility(ViewMatchers.Visibility.GONE)));
        }
    }

    @Test
    public void signUp_showsCheckEmailMessage() {
        service.signUpNeedsConfirmation = true;
        try (ActivityScenario<LoginActivity> ignored = ActivityScenario.launch(LoginActivity.class)) {
            onView(withId(R.id.button_mode_sign_up)).perform(click());
            fillAndSubmit(EMAIL, PASSWORD);

            onView(withText(R.string.auth_check_email)).check(matches(isDisplayed()));
            onView(withText(containsString("sign in instead"))).check(matches(isDisplayed()));
            assertEquals(1, service.signUpCalls);
            assertEquals(0, service.signInCalls);
        }
    }

    @Test
    public void emptyFields_showFieldErrors() {
        try (ActivityScenario<LoginActivity> ignored = ActivityScenario.launch(LoginActivity.class)) {
            onView(withId(R.id.button_submit)).perform(scrollTo(), click());

            onView(withId(R.id.layout_email))
                    .check(matches(hasError(R.string.error_email_required)));
            onView(withId(R.id.layout_password))
                    .check(matches(hasError(R.string.error_password_required)));
            assertEquals(0, service.signInCalls);
        }
    }

    @Test
    public void rotation_keepsModeAndError() {
        service.failure = AuthError.WEAK_PASSWORD;
        try (ActivityScenario<LoginActivity> scenario = ActivityScenario.launch(LoginActivity.class)) {
            onView(withId(R.id.button_mode_sign_up)).perform(click());
            fillAndSubmit(EMAIL, PASSWORD);
            onView(withText(R.string.auth_error_weak_password)).check(matches(isDisplayed()));

            scenario.recreate(); // same destroy/recreate path as a rotation

            onView(withText(R.string.auth_error_weak_password)).check(matches(isDisplayed()));
            onView(withId(R.id.button_mode_sign_up)).check(matches(isChecked()));
            onView(withId(R.id.button_submit)).check(matches(withText(R.string.action_sign_up)));
            assertEquals("recreation must not resubmit", 1, service.signUpCalls);
        }
    }

    @Test
    public void switchingMode_clearsTheError() {
        service.failure = AuthError.OFFLINE;
        try (ActivityScenario<LoginActivity> ignored = ActivityScenario.launch(LoginActivity.class)) {
            fillAndSubmit(EMAIL, PASSWORD);
            onView(withText(R.string.auth_error_offline)).check(matches(isDisplayed()));

            onView(withId(R.id.button_mode_sign_up)).perform(click());

            onView(withId(R.id.text_message))
                    .check(matches(withEffectiveVisibility(ViewMatchers.Visibility.GONE)));
            onView(allOf(withId(R.id.button_submit), withText(R.string.action_sign_up)))
                    .check(matches(isDisplayed()));
        }
    }

    @Test
    public void rotation_keepsEmptyFieldErrors() {
        try (ActivityScenario<LoginActivity> scenario = ActivityScenario.launch(LoginActivity.class)) {
            onView(withId(R.id.button_submit)).perform(scrollTo(), click());

            scenario.recreate();

            onView(withId(R.id.layout_email))
                    .check(matches(hasError(R.string.error_email_required)));
            onView(withId(R.id.layout_password))
                    .check(matches(hasError(R.string.error_password_required)));
        }
    }

    @Test
    public void rotation_keepsErrorOnNonEmptyRestoredText() {
        try (ActivityScenario<LoginActivity> scenario = ActivityScenario.launch(LoginActivity.class)) {
            fillAndSubmit("not-an-email", PASSWORD);
            onView(withId(R.id.layout_email))
                    .check(matches(hasError(R.string.error_email_invalid)));

            scenario.recreate();

            onView(withId(R.id.input_email)).check(matches(withText("not-an-email")));
            onView(withId(R.id.layout_email))
                    .check(matches(hasError(R.string.error_email_invalid)));
        }
    }

    @Test
    public void editingAField_clearsItsError() {
        try (ActivityScenario<LoginActivity> ignored = ActivityScenario.launch(LoginActivity.class)) {
            onView(withId(R.id.button_submit)).perform(scrollTo(), click());

            onView(withId(R.id.input_email)).perform(replaceText("a"));

            onView(withId(R.id.layout_email)).check(matches(hasNoError()));
            onView(withId(R.id.layout_password))
                    .check(matches(hasError(R.string.error_password_required)));
        }
    }

    @Test
    public void imeDone_submitsTheForm() {
        try (ActivityScenario<LoginActivity> ignored = ActivityScenario.launch(LoginActivity.class)) {
            Intents.init();
            try {
                intending(hasComponent(HomeActivity.class.getName())).respondWith(
                        new Instrumentation.ActivityResult(Activity.RESULT_OK, null));
                onView(withId(R.id.input_email)).perform(replaceText(EMAIL));
                onView(withId(R.id.input_password))
                        .perform(replaceText(PASSWORD), pressImeActionButton());

                assertEquals(1, service.signInCalls);
                intended(hasComponent(HomeActivity.class.getName()));
            } finally {
                Intents.release();
            }
        }
    }

    @Test
    public void passwordAutofillHint_followsMode() {
        try (ActivityScenario<LoginActivity> scenario = ActivityScenario.launch(LoginActivity.class)) {
            assertPasswordHint(scenario, "password");

            onView(withId(R.id.button_mode_sign_up)).perform(click());
            assertPasswordHint(scenario, "newPassword");

            onView(withId(R.id.button_mode_sign_in)).perform(click());
            assertPasswordHint(scenario, "password");
        }
    }

    @RequiresApi(26)
    private static String[] readHints(View view) {
        return view.getAutofillHints();
    }

    private static void assertPasswordHint(ActivityScenario<LoginActivity> scenario, String hint) {
        Assume.assumeTrue("autofill hints need API 26", Build.VERSION.SDK_INT >= 26);
        String[][] holder = new String[1][];
        scenario.onActivity(activity -> holder[0] = readHints(activity.findViewById(R.id.input_password)));
        // The platform may append companion hints (e.g. "passwordAuto"), so check membership.
        List<String> hints = Arrays.asList(holder[0]);
        assertTrue(hint + " missing from " + hints, hints.contains(hint));
        String other = hint.equals("password") ? "newPassword" : "password";
        assertFalse(other + " must not be offered in " + hints, hints.contains(other));
    }

    @Test
    public void screenAndFieldHardening() {
        try (ActivityScenario<LoginActivity> scenario = ActivityScenario.launch(LoginActivity.class)) {
            scenario.onActivity(activity -> {
                // FLAG_SECURE keeps the typed password out of the recents thumbnail and screenshots.
                assertTrue((activity.getWindow().getAttributes().flags
                        & WindowManager.LayoutParams.FLAG_SECURE) != 0);
                TextView password = activity.findViewById(R.id.input_password);
                assertEquals("password must not be saved in instance state",
                        false, password.isSaveEnabled());
                assertEquals(254, maxLengthOf(activity.findViewById(R.id.input_email)));
                int passwordCap = maxLengthOf(password);
                assertTrue("the password field must not be capped near the sign-up limit (cap="
                        + passwordCap + ")", passwordCap == -1 || passwordCap >= 1000);
            });
        }
    }

    private static int maxLengthOf(TextView view) {
        for (InputFilter filter : view.getFilters()) {
            if (filter instanceof InputFilter.LengthFilter) {
                return ((InputFilter.LengthFilter) filter).getMax();
            }
        }
        return -1;
    }

    @Test
    public void accessibility_progressIsNeutralLiveRegion_andLabelsAreDistinct() {
        try (ActivityScenario<LoginActivity> scenario = ActivityScenario.launch(LoginActivity.class)) {
            scenario.onActivity(activity -> {
                View progress = activity.findViewById(R.id.progress_auth);
                assertEquals("Please wait", progress.getContentDescription().toString());
                assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE,
                        progress.getAccessibilityLiveRegion());
                assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE,
                        activity.findViewById(R.id.text_message).getAccessibilityLiveRegion());

                CharSequence signInTab = activity.findViewById(R.id.button_mode_sign_in)
                        .getContentDescription();
                CharSequence signUpTab = activity.findViewById(R.id.button_mode_sign_up)
                        .getContentDescription();
                CharSequence submit = ((TextView) activity.findViewById(R.id.button_submit)).getText();
                assertTrue(signInTab != null && signUpTab != null);
                assertNotEquals(signInTab.toString(), submit.toString());
                assertNotEquals(signUpTab.toString(), submit.toString());
                assertTrue("keeps the visible label in the spoken one",
                        signInTab.toString().startsWith(
                                activity.getString(R.string.auth_mode_sign_in)));
            });
        }
    }

    @Test
    public void afterAFailedAttempt_keyboardFocusReturnsToSubmit() {
        service.failure = AuthError.OFFLINE;
        try (ActivityScenario<LoginActivity> ignored = ActivityScenario.launch(LoginActivity.class)) {
            // Input focus only exists outside touch mode, so leave it with a key press and then
            // submit from the keyboard (IME Done) rather than with a tap.
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_TAB);
            onView(withId(R.id.input_email)).perform(replaceText(EMAIL));
            onView(withId(R.id.input_password))
                    .perform(replaceText(PASSWORD), pressImeActionButton());

            onView(withText(R.string.auth_error_offline)).check(matches(isDisplayed()));
            onView(withId(R.id.button_submit)).check(matches(hasFocus()));
        }
    }

    private static Matcher<View> hasError(int stringRes) {
        return new TypeSafeMatcher<View>() {
            @Override
            protected boolean matchesSafely(View view) {
                if (!(view instanceof TextInputLayout)) {
                    return false;
                }
                CharSequence error = ((TextInputLayout) view).getError();
                return error != null && error.toString().equals(
                        view.getContext().getString(stringRes));
            }

            @Override
            public void describeTo(Description description) {
                description.appendText("TextInputLayout with error string resource " + stringRes);
            }
        };
    }

    private static Matcher<View> hasNoError() {
        return new TypeSafeMatcher<View>() {
            @Override
            protected boolean matchesSafely(View view) {
                return view instanceof TextInputLayout && ((TextInputLayout) view).getError() == null;
            }

            @Override
            public void describeTo(Description description) {
                description.appendText("TextInputLayout without an error");
            }
        };
    }
}
