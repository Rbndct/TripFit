package com.itismob.s01.group01.tripfit;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isChecked;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static androidx.test.espresso.matcher.ViewMatchers.isNotChecked;
import static androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.espresso.ViewAssertion;
import androidx.test.espresso.matcher.ViewMatchers.Visibility;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.itismob.s01.group01.tripfit.backup.TripBackupStatus;
import com.itismob.s01.group01.tripfit.data.local.TripFitDatabase;
import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** The "Back up my trips" row on Profile, against the real module with in-memory prefs and a recording scheduler. */
@RunWith(AndroidJUnit4.class)
public class ProfileBackupSwitchTest {

    private static final long WAIT_MS = 8_000L;

    private final List<String> trips = new ArrayList<>();
    private TripFitDatabase database;
    private String user;

    private static TripFitTestApp app() {
        return (TripFitTestApp) ApplicationProvider.getApplicationContext();
    }

    @Before
    public void setUp() {
        app().resetForTest();
        database = TripFitDatabase.getInstance(app());
        user = app().signInFixtureUser();
    }

    @After
    public void tearDown() {
        for (String id : trips) {
            database.getOpenHelper().getWritableDatabase()
                    .execSQL("DELETE FROM trips WHERE id = ?", new Object[]{id});
        }
        app().resetForTest();
    }

    private String insertTrip() {
        String id = UUID.randomUUID().toString();
        database.tripDao().insert(new TripEntity(id, user, "Backup trip", null, null, null, null));
        trips.add(id);
        return id;
    }

    private static void await(String what, BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + WAIT_MS;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) {
                throw new AssertionError("timed out waiting for " + what);
            }
            Thread.sleep(25);
        }
    }

    /** Retries a view check until the off-thread load has rendered, or fails after the wait. */
    private static void eventually(int viewId, ViewAssertion assertion) throws InterruptedException {
        long deadline = System.currentTimeMillis() + WAIT_MS;
        while (true) {
            try {
                onView(withId(viewId)).perform(scrollTo()).check(assertion);
                return;
            } catch (AssertionError | RuntimeException e) {
                if (System.currentTimeMillis() > deadline) {
                    throw e;
                }
                Thread.sleep(50);
            }
        }
    }

    private static void eventuallyText(int viewId, int stringRes) throws InterruptedException {
        eventually(viewId, matches(withText(stringRes)));
    }

    private static void eventuallyText(int viewId, String text) throws InterruptedException {
        eventually(viewId, matches(withText(text)));
    }

    private static String plural(int id, int count) {
        return app().getResources().getQuantityString(id, count, count);
    }

    private static void clickSwitch() {
        onView(withId(R.id.switch_backup)).perform(scrollTo(), click());
    }

    @Test
    public void defaultsOffAndShowsOffStatus() throws Exception {
        try (ActivityScenario<ProfileActivity> ignored = ActivityScenario.launch(ProfileActivity.class)) {
            eventuallyText(R.id.text_backup_status, R.string.backup_status_off);
            onView(withId(R.id.switch_backup)).check(matches(isNotChecked()));
            onView(withId(R.id.switch_backup)).check(matches(isEnabled()));
            assertFalse(app().backupSettingsForTest().isBackupEnabled(user));
        }
    }

    @Test
    public void turnOn_showsDisclosureDialog() throws Exception {
        try (ActivityScenario<ProfileActivity> ignored = ActivityScenario.launch(ProfileActivity.class)) {
            eventuallyText(R.id.text_backup_status, R.string.backup_status_off);
            clickSwitch();
            onView(withText(R.string.backup_disclosure_title)).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withText(R.string.backup_disclosure_message)).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withText(R.string.backup_disclosure_confirm)).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withText(R.string.action_cancel)).inRoot(isDialog()).check(matches(isDisplayed()));
            assertFalse("nothing is stored before the user accepts", app().backupSettingsForTest().isBackupEnabled(user));
        }
    }

    @Test
    public void cancelDisclosure_leavesSwitchOff() throws Exception {
        try (ActivityScenario<ProfileActivity> ignored = ActivityScenario.launch(ProfileActivity.class)) {
            eventuallyText(R.id.text_backup_status, R.string.backup_status_off);
            clickSwitch();
            onView(withText(R.string.action_cancel)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.switch_backup)).check(matches(isNotChecked()));
            onView(withId(R.id.text_backup_status)).check(matches(withText(R.string.backup_status_off)));
            assertFalse(app().backupSettingsForTest().isBackupEnabled(user));
            for (String call : app().recordedScheduler().calls()) {
                assertFalse("nothing may be scheduled: " + call, call.startsWith("schedule:"));
            }
        }
    }

    @Test
    public void confirmDisclosure_persistsAndTriggersReconcileAll() throws Exception {
        String t1 = insertTrip();
        String t2 = insertTrip();
        // Already backed up: only a "mark all" pass queues it again (launch/sign-in would not).
        app().backupStatusForTest().record(user, t1, TripBackupStatus.State.BACKED_UP, 5L);
        try (ActivityScenario<ProfileActivity> ignored = ActivityScenario.launch(ProfileActivity.class)) {
            eventuallyText(R.id.text_backup_status, R.string.backup_status_off);
            clickSwitch();
            onView(withText(R.string.backup_disclosure_confirm)).inRoot(isDialog()).perform(click());

            await("consent stored", () -> app().backupSettingsForTest().isBackupEnabled(user));
            await("both trips scheduled", () -> app().recordedScheduler().calls()
                    .containsAll(java.util.Arrays.asList("schedule:" + user + "/" + t1,
                            "schedule:" + user + "/" + t2)));
            assertTrue(app().backupStateForTest().pending(user).keySet().containsAll(
                    java.util.Arrays.asList(t1, t2)));
            eventually(R.id.switch_backup, matches(isChecked()));
            eventuallyText(R.id.text_backup_status, plural(R.plurals.backup_status_waiting,
                    app().backupStateForTest().pending(user).size()));
        }
    }

    @Test
    public void turnOff_cancelsAndClears() throws Exception {
        String t1 = insertTrip();
        app().backupSettingsForTest().setBackupEnabled(user, true);
        app().backupStateForTest().markDirty(user, t1);
        app().backupStatusForTest().record(user, t1, TripBackupStatus.State.PENDING, 1L);
        try (ActivityScenario<ProfileActivity> ignored = ActivityScenario.launch(ProfileActivity.class)) {
            eventually(R.id.switch_backup, matches(isChecked()));
            clickSwitch(); // turning off needs no dialog

            await("consent withdrawn", () -> !app().backupSettingsForTest().isBackupEnabled(user));
            await("queue cleared", () -> app().backupStateForTest().pending(user).isEmpty());
            assertTrue(app().backupStatusForTest().forUser(user).isEmpty());
            assertTrue(app().recordedScheduler().calls().contains("cancelAll:" + user));
            eventually(R.id.switch_backup, matches(isNotChecked()));
            eventuallyText(R.id.text_backup_status, R.string.backup_status_off);
        }
    }

    @Test
    public void signedOut_switchDisabled() throws Exception {
        app().setSession(null);
        try (ActivityScenario<ProfileActivity> ignored = ActivityScenario.launch(ProfileActivity.class)) {
            eventuallyText(R.id.text_backup_status, R.string.backup_status_signed_out);
            onView(withId(R.id.switch_backup)).check(matches(not(isEnabled())));
            onView(withId(R.id.switch_backup)).check(matches(isNotChecked()));
        }
    }

    @Test
    public void rotation_keepsSwitchAndDialogState() throws Exception {
        try (ActivityScenario<ProfileActivity> scenario = ActivityScenario.launch(ProfileActivity.class)) {
            eventuallyText(R.id.text_backup_status, R.string.backup_status_off);
            clickSwitch();
            scenario.recreate();
            onView(withText(R.string.backup_disclosure_title)).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withText(R.string.backup_disclosure_confirm)).inRoot(isDialog()).perform(click());
            await("consent stored", () -> app().backupSettingsForTest().isBackupEnabled(user));
            scenario.recreate();
            eventually(R.id.switch_backup, matches(isChecked()));
            onView(withId(R.id.switch_backup)).check(matches(isEnabled()));
        }
    }

    @Test
    public void statusLine_reflectsPendingAndFailed() throws Exception {
        String t1 = insertTrip();
        String t2 = insertTrip();
        app().backupSettingsForTest().setBackupEnabled(user, true);
        app().backupStateForTest().markDirty(user, t1);
        app().backupStatusForTest().record(user, t1, TripBackupStatus.State.PENDING, 1L);
        try (ActivityScenario<ProfileActivity> scenario = ActivityScenario.launch(ProfileActivity.class)) {
            eventuallyText(R.id.text_backup_status, plural(R.plurals.backup_status_waiting, 1));
            app().backupStatusForTest().record(user, t2, TripBackupStatus.State.FAILED, 2L);
            scenario.recreate(); // resume reads the stores again
            eventuallyText(R.id.text_backup_status, plural(R.plurals.backup_status_failed, 1));
        }
    }

    @Test
    public void statusLine_isPoliteLiveRegion_andSwitchTargetIs48dp() throws Exception {
        try (ActivityScenario<ProfileActivity> scenario = ActivityScenario.launch(ProfileActivity.class)) {
            eventuallyText(R.id.text_backup_status, R.string.backup_status_off);
            int[] live = new int[1];
            int[] height = new int[1];
            scenario.onActivity(activity -> {
                live[0] = activity.findViewById(R.id.text_backup_status).getAccessibilityLiveRegion();
                View s = activity.findViewById(R.id.switch_backup);
                height[0] = s.getHeight();
            });
            assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, live[0]);
            float dp = InstrumentationRegistry.getInstrumentation().getTargetContext()
                    .getResources().getDisplayMetrics().density;
            assertTrue("touch target >= 48dp", height[0] >= 48 * dp);
        }
    }

    @Test
    public void switchAndDisclosureButton_ignoreTouchesWhenObscured() throws Exception {
        try (ActivityScenario<ProfileActivity> scenario = ActivityScenario.launch(ProfileActivity.class)) {
            eventuallyText(R.id.text_backup_status, R.string.backup_status_off);
            boolean[] switchFiltered = new boolean[1];
            scenario.onActivity(activity -> switchFiltered[0] =
                    activity.findViewById(R.id.switch_backup).getFilterTouchesWhenObscured());
            assertTrue("the switch must filter obscured touches", switchFiltered[0]);
            clickSwitch();
            onView(withText(R.string.backup_disclosure_confirm)).inRoot(isDialog()).check((view, e) -> {
                assertTrue("the consent button must filter obscured touches",
                        view.getFilterTouchesWhenObscured());
            });
        }
    }

    @Test
    public void persistFailure_isShownAndSurvivesRotation_thenClearsOnTheNextSuccess() throws Exception {
        app().backupSettingsStorageForTest().setRefuseWrites(true);
        try (ActivityScenario<ProfileActivity> scenario = ActivityScenario.launch(ProfileActivity.class)) {
            eventuallyText(R.id.text_backup_status, R.string.backup_status_off);
            clickSwitch();
            onView(withText(R.string.backup_disclosure_confirm)).inRoot(isDialog()).perform(click());
            eventuallyText(R.id.text_backup_error, R.string.backup_turn_on_failed);
            eventually(R.id.switch_backup, matches(isNotChecked()));
            assertFalse(app().backupSettingsForTest().isBackupEnabled(user));

            scenario.recreate();
            eventuallyText(R.id.text_backup_error, R.string.backup_turn_on_failed);

            app().backupSettingsStorageForTest().setRefuseWrites(false);
            clickSwitch();
            onView(withText(R.string.backup_disclosure_confirm)).inRoot(isDialog()).perform(click());
            await("consent stored", () -> app().backupSettingsForTest().isBackupEnabled(user));
            long deadline = System.currentTimeMillis() + WAIT_MS;
            while (true) { // a GONE view cannot be scrolled to, so check it directly
                try {
                    onView(withId(R.id.text_backup_error))
                            .check(matches(withEffectiveVisibility(Visibility.GONE)));
                    break;
                } catch (AssertionError e) {
                    if (System.currentTimeMillis() > deadline) {
                        throw e;
                    }
                    Thread.sleep(50);
                }
            }
        }
    }

    @Test
    public void statusLine_isHiddenFromTalkBackWhenOff_soOffIsNotReadTwice() throws Exception {
        try (ActivityScenario<ProfileActivity> scenario = ActivityScenario.launch(ProfileActivity.class)) {
            eventuallyText(R.id.text_backup_status, R.string.backup_status_off);
            int[] important = new int[1];
            scenario.onActivity(activity -> important[0] =
                    activity.findViewById(R.id.text_backup_status).getImportantForAccessibility());
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, important[0]);

            app().backupSettingsForTest().setBackupEnabled(user, true);
            app().backupStateForTest().markDirty(user, insertTrip());
            scenario.recreate();
            eventuallyText(R.id.text_backup_status, plural(R.plurals.backup_status_waiting, 1));
            scenario.onActivity(activity -> important[0] =
                    activity.findViewById(R.id.text_backup_status).getImportantForAccessibility());
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, important[0]);
        }
    }
}
