package com.itismob.s01.group01.tripfit;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBackUnconditionally;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.intent.Intents.intended;
import static androidx.test.espresso.intent.Intents.intending;
import static androidx.test.espresso.intent.matcher.IntentMatchers.hasComponent;
import static androidx.test.espresso.intent.matcher.IntentMatchers.hasExtra;
import static androidx.test.espresso.intent.matcher.IntentMatchers.hasFlags;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.view.View;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.espresso.intent.Intents;
import androidx.test.espresso.intent.VerificationModes;
import androidx.test.espresso.matcher.ViewMatchers;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import com.itismob.s01.group01.tripfit.auth.AuthError;
import com.itismob.s01.group01.tripfit.auth.AuthRepository;
import com.itismob.s01.group01.tripfit.auth.AuthResult;
import com.itismob.s01.group01.tripfit.auth.AuthService;
import com.itismob.s01.group01.tripfit.auth.Session;
import org.hamcrest.Matcher;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Launch routing, the Profile account card and sign-out, against an in-memory session store. */
@RunWith(AndroidJUnit4.class)
public class SignOutFlowTest {

    private static final String EMAIL = "jane.doe@example.test";
    private static final long WAIT_MS = 8_000L;

    private static TripFitTestApp app() {
        return (TripFitTestApp) ApplicationProvider.getApplicationContext();
    }

    private static Session session() {
        // Expired access token on purpose: launch must still go Home (refresh token is present).
        return new Session("access", "refresh", 1L, "user-1", EMAIL);
    }

    @Before
    public void signedOutByDefault() {
        app().resetForTest();
    }

    @After
    public void cleanUp() {
        app().resetForTest();
    }

    @Test
    public void launch_withSession_skipsLogin() throws Exception {
        app().setSession(session());
        Intents.init();
        try {
            intending(hasComponent(HomeActivity.class.getName()))
                    .respondWith(new Instrumentation.ActivityResult(Activity.RESULT_OK, null));
            try (ActivityScenario<LoginActivity> ignored =
                         ActivityScenario.launch(LoginActivity.class)) {
                awaitHomeStarts(1);
            }
        } finally {
            Intents.release();
        }
    }

    @Test
    public void launch_withoutSession_showsLogin() {
        try (ActivityScenario<LoginActivity> ignored = ActivityScenario.launch(LoginActivity.class)) {
            onView(withId(R.id.input_email)).check(matches(isDisplayed()));
            onView(withId(R.id.button_submit)).check(matches(isDisplayed()));
        }
    }

    @Test
    public void launch_withoutSession_hasNoExpiredMessage() {
        try (ActivityScenario<LoginActivity> ignored = ActivityScenario.launch(LoginActivity.class)) {
            onView(withId(R.id.text_session_expired)).check(matches(
                    withEffectiveVisibility(ViewMatchers.Visibility.GONE)));
        }
    }

    @Test
    public void profile_showsSessionEmail() {
        app().setSession(session());
        try (ActivityScenario<ProfileActivity> ignored = ActivityScenario.launch(ProfileActivity.class)) {
            onView(withText(EMAIL)).check(matches(isDisplayed()));
            onView(withText("jane.doe")).check(matches(isDisplayed()));
            onView(withId(R.id.text_profile_signed_in)).check(matches(isDisplayed()));
        }
    }

    @Test
    public void profile_withoutSession_hidesEmailAndSignedInCaption() {
        try (ActivityScenario<ProfileActivity> ignored = ActivityScenario.launch(ProfileActivity.class)) {
            onView(withText(R.string.profile_not_signed_in)).check(matches(isDisplayed()));
            onView(withId(R.id.text_profile_signed_in)).check(matches(
                    withEffectiveVisibility(ViewMatchers.Visibility.GONE)));
            onView(withId(R.id.text_profile_email)).check(matches(
                    withEffectiveVisibility(ViewMatchers.Visibility.GONE)));
        }
    }

    @Test
    public void signOut_clearsBackStack_backDoesNotReturnToHome() throws Exception {
        app().setSession(session());
        try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
            onView(withId(R.id.button_profile)).perform(click());
            onView(withId(R.id.button_sign_out)).perform(scrollTo(), click());
            onView(withText(R.string.action_sign_out)).inRoot(isDialog()).perform(click());

            waitForResumed(LoginActivity.class);
            onView(withId(R.id.input_email)).check(matches(isDisplayed()));
            assertNull("session must be cleared", app().currentTestSession());
            assertEquals(1, app().logoutCalls());

            pressBackUnconditionally();

            waitForNoResumedActivity();
            assertFalse("Home must not come back", anyActivityOfType(HomeActivity.class));
            assertFalse("Profile must not come back", anyActivityOfType(ProfileActivity.class));
        }
    }

    @Test
    public void signOut_cancelKeepsSession() {
        app().setSession(session());
        try (ActivityScenario<ProfileActivity> ignored = ActivityScenario.launch(ProfileActivity.class)) {
            onView(withId(R.id.button_sign_out)).perform(scrollTo(), click());
            onView(withText(R.string.action_cancel)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.button_sign_out)).check(matches(isDisplayed()));
            assertTrue(app().currentTestSession() != null);
            assertEquals(0, app().logoutCalls());
        }
    }

    @Test
    public void sessionInvalidated_whileOnHome_returnsToLogin() throws Exception {
        app().setSession(session());
        try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
            onView(withId(R.id.button_profile)).check(matches(isDisplayed()));
            app().setSession(null); // a dead refresh token has been cleared from the store

            // Like an OkHttp worker: a non-main thread, and more than one event for one death.
            app().sessionEvents().notifySessionInvalidated();
            app().sessionEvents().notifySessionInvalidated();

            waitForResumed(LoginActivity.class);
            onView(withId(R.id.input_email)).check(matches(isDisplayed()));
            onView(withText(R.string.auth_session_expired)).check(matches(isDisplayed()));
            assertFalse(anyActivityOfType(HomeActivity.class));
        }
    }

    @Test
    public void rotation_onLoginForm_staysOnFormAndNeverRoutesHome() {
        Intents.init();
        try {
            try (ActivityScenario<LoginActivity> scenario = ActivityScenario.launch(LoginActivity.class)) {
                onView(withId(R.id.input_email)).check(matches(isDisplayed()));
                scenario.recreate();
                onView(withId(R.id.input_email)).check(matches(isDisplayed()));
            }
            intended(hasComponent(HomeActivity.class.getName()), VerificationModes.times(0));
        } finally {
            Intents.release();
        }
    }

    @Test
    public void rotation_whileRouting_withSession_startsHomeOnceAndShowsNoForm() throws Exception {
        app().setSession(session());
        Intents.init();
        try {
            intending(hasComponent(HomeActivity.class.getName()))
                    .respondWith(new Instrumentation.ActivityResult(Activity.RESULT_OK, null));
            app().closeIoGate(); // routing cannot finish until the activity was recreated
            try (ActivityScenario<LoginActivity> scenario = ActivityScenario.launch(LoginActivity.class)) {
                scenario.recreate();
                // Neither instance has been routed yet, and neither may show the form.
                scenario.onActivity(a -> assertEquals(View.INVISIBLE,
                        a.findViewById(R.id.login_root).getVisibility()));
                app().openIoGate();
                // Deterministic, no sleeping: both routing tasks (one per instance) finish and have
                // already posted their result to the main thread; then the main thread drains it.
                assertTrue("routing tasks did not finish", app().awaitAuthIdle(WAIT_MS));
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            }
            intended(hasComponent(HomeActivity.class.getName()), VerificationModes.times(1));
        } finally {
            Intents.release();
        }
    }

    // ---- disarm on sign-out, re-arm on established session ----

    @Test
    public void signOut_thenDeadSessionEvent_doesNotNavigateOrShowExpired() throws Exception {
        app().setSession(session());
        try (ActivityScenario<ProfileActivity> ignored = ActivityScenario.launch(ProfileActivity.class)) {
            onView(withId(R.id.button_sign_out)).perform(scrollTo(), click());
            onView(withText(R.string.action_sign_out)).inRoot(isDialog()).perform(click());
            waitForResumed(LoginActivity.class);

            // An in-flight refresh dying after the deliberate sign-out.
            app().sessionEvents().notifySessionInvalidated();
            Thread.sleep(500);

            assertTrue(onMain(Stage.RESUMED).iterator().next() instanceof LoginActivity);
            assertEquals("no second Login may be started", 1, countActivitiesOfType(LoginActivity.class));
            onView(withId(R.id.text_session_expired)).check(matches(
                    withEffectiveVisibility(ViewMatchers.Visibility.GONE)));
            assertFalse(app().sessionInvalidationHandler().consumePendingSessionExpired());
        }
    }

    @Test
    public void sessionDiesSignInAgainDiesAgain_returnsToLoginBothTimes() throws Exception {
        app().setSession(session());
        app().setAuthServiceOverride(new EstablishingAuthService());
        try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
            app().setSession(null);
            app().sessionEvents().notifySessionInvalidated();
            waitForResumed(LoginActivity.class);
            onView(withText(R.string.auth_session_expired)).check(matches(isDisplayed()));

            onView(withId(R.id.input_email)).perform(replaceText(EMAIL));
            onView(withId(R.id.input_password)).perform(replaceText("correct horse battery"), closeSoftKeyboard());
            onView(withId(R.id.button_submit)).perform(scrollTo(), click());
            waitForResumed(HomeActivity.class);

            app().setSession(null);
            app().sessionEvents().notifySessionInvalidated();
            waitForResumed(LoginActivity.class);
            onView(withText(R.string.auth_session_expired)).check(matches(isDisplayed()));
        }
    }

    // ---- launch intent trust ----

    @Test
    public void expiredExtra_withValidSession_stillGoesHome() throws Exception {
        app().setSession(session());
        Intents.init();
        try {
            intending(hasComponent(HomeActivity.class.getName()))
                    .respondWith(new Instrumentation.ActivityResult(Activity.RESULT_OK, null));
            try (ActivityScenario<LoginActivity> ignored = ActivityScenario.launch(
                    LoginActivity.newClearTaskIntent(app(), true))) {
                awaitHomeStarts(1);
            }
        } finally {
            Intents.release();
        }
    }

    @Test
    public void expiredExtra_withoutSession_showsBannerAndForm() {
        try (ActivityScenario<LoginActivity> ignored = ActivityScenario.launch(
                LoginActivity.newClearTaskIntent(app(), true))) {
            onView(withText(R.string.auth_session_expired)).check(matches(isDisplayed()));
            onView(withId(R.id.input_email)).check(matches(isDisplayed()));
        }
    }

    @Test
    public void routing_whileUndecided_hidesTheFormFromAccessibility() throws Exception {
        app().closeIoGate();
        app().setIdlingEnabled(false);
        try (ActivityScenario<LoginActivity> scenario = ActivityScenario.launch(LoginActivity.class)) {
            scenario.onActivity(a -> assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,
                    a.findViewById(R.id.login_root).getImportantForAccessibility()));
            app().openIoGate();
            app().setIdlingEnabled(true); // Espresso must wait for the routing task to land
            onView(withId(R.id.input_email)).check(matches(isDisplayed()));
            scenario.onActivity(a -> assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO,
                    a.findViewById(R.id.login_root).getImportantForAccessibility()));
        }
    }

    // ---- background navigation: pending "session expired" ----

    @Test
    public void blockedLoginStart_isNotLost_nextScreenStartRoutesToLogin() throws Exception {
        Intents.init();
        try {
            // The stub swallows the start, like API 29+ does for a background Application.
            intending(hasComponent(LoginActivity.class.getName()))
                    .respondWith(new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null));
            app().sessionEvents().notifySessionInvalidated();
            awaitIntended(expiredLoginIntent(), 1);

            try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
                awaitIntended(expiredLoginIntent(), 2);
            }
            assertFalse("consumed exactly once", app().sessionInvalidationHandler().consumePendingSessionExpired());
        } finally {
            Intents.release();
        }
    }

    // ---- sign-out window ----

    @Test
    public void signingOut_showsProgress_disablesButton_survivesRotation_swallowsBack() throws Exception {
        app().setSession(session());
        try (ActivityScenario<ProfileActivity> scenario = ActivityScenario.launch(ProfileActivity.class)) {
            onView(withId(R.id.button_sign_out)).perform(scrollTo(), click());
            app().closeIoGate(); // the post-logout step parks here: the sign-out stays in flight
            app().setIdlingEnabled(false);
            onView(withText(R.string.action_sign_out)).inRoot(isDialog()).perform(click());

            awaitSigningOutUi(scenario, true);
            scenario.recreate();
            awaitSigningOutUi(scenario, true);

            pressBackUnconditionally();
            Thread.sleep(300);
            assertTrue("Back must be swallowed", anyActivityOfType(ProfileActivity.class));

            app().openIoGate();
            waitForResumed(LoginActivity.class);
            assertEquals(1, app().logoutCalls());
        }
    }

    @Test
    public void signOutHooks_cannotBeRegisteredAfterFirstUse() {
        app().signOutCoordinator();
        try {
            app().registerSignOutHook(() -> { });
            org.junit.Assert.fail("expected IllegalStateException");
        } catch (IllegalStateException expected) {
            // registration is closed once the coordinator exists
        }
    }

    // ---- helpers ----

    /** Stands in for AuthRepository: saves a session and announces it, as the real one does. */
    private static final class EstablishingAuthService implements AuthService {
        @Override
        public void signIn(String email, String password, AuthResult.Callback<Session> callback) {
            Session s = new Session("a", "r", 9_999_999_999L, "user-2", email);
            app().setSession(s);
            app().sessionEvents().notifySessionEstablished();
            callback.onResult(AuthResult.success(s));
        }

        @Override
        public void signInWithIdToken(String idToken, String rawNonce,
                                      AuthResult.Callback<Session> callback) {
            callback.onResult(AuthResult.failure(AuthError.UNKNOWN));
        }

        @Override
        public void signUp(String email, String password,
                           AuthResult.Callback<AuthRepository.SignUpOutcome> callback) {
            callback.onResult(AuthResult.failure(AuthError.UNKNOWN));
        }
    }

    private static Matcher<Intent> expiredLoginIntent() {
        return allOf(hasComponent(LoginActivity.class.getName()),
                hasExtra(LoginActivity.EXTRA_SESSION_EXPIRED, true),
                hasFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
    }

    private static void awaitIntended(Matcher<Intent> matcher, int expected) throws InterruptedException {
        long end = System.currentTimeMillis() + WAIT_MS;
        AssertionError last = null;
        while (System.currentTimeMillis() < end) {
            try {
                intended(matcher, VerificationModes.times(expected));
                return;
            } catch (AssertionError | RuntimeException e) {
                last = e instanceof AssertionError ? (AssertionError) e : new AssertionError(e);
                Thread.sleep(50);
            }
        }
        throw last;
    }

    private static void awaitSigningOutUi(ActivityScenario<ProfileActivity> scenario, boolean expected)
            throws InterruptedException {
        long end = System.currentTimeMillis() + WAIT_MS;
        boolean[] ok = new boolean[1];
        while (System.currentTimeMillis() < end) {
            scenario.onActivity(a -> ok[0] =
                    (a.findViewById(R.id.progress_sign_out).getVisibility() == View.VISIBLE) == expected
                            && a.findViewById(R.id.button_sign_out).isEnabled() == !expected);
            if (ok[0]) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("signing-out UI state never became " + expected);
    }

    private static int countActivitiesOfType(Class<? extends Activity> type) {
        int count = 0;
        for (Stage stage : new Stage[]{Stage.CREATED, Stage.STARTED, Stage.RESUMED, Stage.PAUSED,
                Stage.STOPPED, Stage.RESTARTED}) {
            for (Activity a : onMain(stage)) {
                if (type.isInstance(a) && !a.isFinishing()) {
                    count++;
                }
            }
        }
        return count;
    }

    private static void awaitHomeStarts(int expected) throws InterruptedException {
        long end = System.currentTimeMillis() + WAIT_MS;
        AssertionError last = null;
        while (System.currentTimeMillis() < end) {
            try {
                intended(hasComponent(HomeActivity.class.getName()), VerificationModes.times(expected));
                return;
            } catch (AssertionError | RuntimeException e) {
                last = e instanceof AssertionError ? (AssertionError) e : new AssertionError(e);
                Thread.sleep(50);
            }
        }
        throw last;
    }

    private static boolean anyActivityOfType(Class<? extends Activity> type) {
        for (Stage stage : new Stage[]{Stage.CREATED, Stage.STARTED, Stage.RESUMED, Stage.PAUSED,
                Stage.STOPPED, Stage.RESTARTED}) {
            for (Activity a : onMain(stage)) {
                if (type.isInstance(a) && !a.isFinishing()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The lifecycle monitor may only be queried on the main thread. */
    private static Collection<Activity> onMain(Stage stage) {
        List<Activity> result = new ArrayList<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() ->
                result.addAll(ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(stage)));
        return result;
    }

    private static void waitForResumed(Class<? extends Activity> type) throws InterruptedException {
        long end = System.currentTimeMillis() + WAIT_MS;
        while (System.currentTimeMillis() < end) {
            for (Activity a : onMain(Stage.RESUMED)) {
                if (type.isInstance(a)) {
                    return;
                }
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Timed out waiting for " + type.getSimpleName());
    }

    private static void waitForNoResumedActivity() throws InterruptedException {
        long end = System.currentTimeMillis() + WAIT_MS;
        while (System.currentTimeMillis() < end) {
            if (onMain(Stage.RESUMED).isEmpty()) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Timed out: an activity is still resumed");
    }
}
