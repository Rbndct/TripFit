package com.itismob.s01.group01.tripfit;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isPlatformPopup;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.espresso.ViewInteraction;
import androidx.test.espresso.matcher.ViewMatchers.Visibility;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.itismob.s01.group01.tripfit.backup.BackupLog;
import com.itismob.s01.group01.tripfit.data.SampleTripRows;
import com.itismob.s01.group01.tripfit.data.local.TripFitDatabase;
import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;
import com.itismob.s01.group01.tripfit.prototype.PrototypeStore;
import com.itismob.s01.group01.tripfit.prototype.SampleTripReset;
import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Archive from Home, Undo, the Archived trips screen and Restore, against the real Room and store. */
@RunWith(AndroidJUnit4.class)
public class ArchiveTripFlowTest {

    private static final long WAIT_MS = 8_000L;

    private final List<String> trips = new ArrayList<>();
    private TripFitDatabase database;
    private String user;
    private boolean insertedSample;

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
        PrototypeStore store = PrototypeStore.get();
        for (String id : trips) {
            store.setArchived(id, false);
            database.getOpenHelper().getWritableDatabase()
                    .execSQL("DELETE FROM trips WHERE id = ?", new Object[]{id});
        }
        if (insertedSample) {
            database.getOpenHelper().getWritableDatabase().execSQL("DELETE FROM trips WHERE id = ?",
                    new Object[]{SampleTripSeed.SEED_TRIP_ID});
        }
        app().resetForTest();
    }

    private String insertTrip(String name) {
        String id = UUID.randomUUID().toString();
        database.tripDao().insert(new TripEntity(id, user, name, null, null, null, null));
        trips.add(id);
        return id;
    }

    private static String uniqueName() {
        return "Archive test " + UUID.randomUUID().toString().substring(0, 8);
    }

    /** The shared sample trip is only seeded into an empty database, so make sure it is there. */
    private void ensureSampleTrip() {
        if (database.tripDao().countByIdSync(SampleTripSeed.SEED_TRIP_ID) == 0) {
            database.tripDao().insert(new TripEntity(SampleTripSeed.SEED_TRIP_ID, null,
                    SampleTripSeed.NAME, null, null, null, null));
            insertedSample = true;
        }
        SampleTripSeed.seedStoreState(PrototypeStore.get());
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

    /** Retries a view check until Room has answered and the screen has rendered, or fails. */
    private static void eventually(ViewInteraction interaction, androidx.test.espresso.ViewAssertion check)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + WAIT_MS;
        while (true) {
            try {
                interaction.check(check);
                return;
            } catch (AssertionError | RuntimeException e) {
                if (System.currentTimeMillis() > deadline) {
                    throw e;
                }
                Thread.sleep(50);
            }
        }
    }

    private static void eventuallyShown(String text) throws InterruptedException {
        eventually(onView(withText(text)), matches(isDisplayed()));
    }

    private static void eventuallyGone(String text) throws InterruptedException {
        eventually(onView(withText(text)), doesNotExist());
    }

    private static String menuLabel(String name) {
        return app().getString(R.string.cd_trip_menu, name);
    }

    private static void archiveFromCard(String name) throws InterruptedException {
        eventually(onView(withContentDescription(menuLabel(name))), matches(isDisplayed()));
        onView(withContentDescription(menuLabel(name))).perform(click());
        onView(withText(R.string.action_archive)).inRoot(isPlatformPopup()).perform(click());
    }

    private static void snackbarShows(String message) throws InterruptedException {
        eventually(onView(withId(com.google.android.material.R.id.snackbar_text)),
                matches(withText(message)));
    }

    @Test
    public void archiveFromHome_hidesTripAndShowsUndo() throws Exception {
        String name = uniqueName();
        String id = insertTrip(name);
        try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
            eventuallyShown(name);

            archiveFromCard(name);

            eventuallyGone(name);
            snackbarShows(app().getString(R.string.trip_archived_message, name));
            onView(withId(com.google.android.material.R.id.snackbar_action))
                    .check(matches(withText(R.string.action_undo)));
            assertTrue(PrototypeStore.get().isArchived(id));
            TripEntity row = database.tripDao().byIdSync(id);
            assertNotNull("archiving must never delete the trip row", row);
            assertEquals(name, row.getName());
        }
    }

    @Test
    public void undo_restoresTrip() throws Exception {
        String name = uniqueName();
        String id = insertTrip(name);
        try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
            eventuallyShown(name);
            archiveFromCard(name);
            eventuallyGone(name);

            onView(withId(com.google.android.material.R.id.snackbar_action)).perform(click());

            eventuallyShown(name);
            assertFalse(PrototypeStore.get().isArchived(id));
        }
    }

    @Test
    public void archivedScreen_listsTripAndRestoreWorks() throws Exception {
        String name = uniqueName();
        String id = insertTrip(name);
        assertTrue(PrototypeStore.get().setArchived(id, true));
        try (ActivityScenario<ArchivedTripsActivity> ignored =
                     ActivityScenario.launch(ArchivedTripsActivity.class)) {
            eventuallyShown(name);
            onView(withId(R.id.text_archived_summary)).check(matches(withText(app().getResources()
                    .getQuantityString(R.plurals.archived_trips_summary, 1, 1))));
            onView(withContentDescription(app().getString(R.string.cd_restore_trip, name)))
                    .check(matches(isDisplayed()));

            onView(withText(R.string.action_restore)).perform(click());

            eventuallyGone(name);
            snackbarShows(app().getString(R.string.trip_restored_message, name));
            onView(withId(R.id.text_archived_empty)).check(matches(isDisplayed()));
            assertFalse(PrototypeStore.get().isArchived(id));
        }
        try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
            eventuallyShown(name);
        }
    }

    @Test
    public void sampleTripHasNoArchiveAction() throws Exception {
        ensureSampleTrip();
        String name = uniqueName();
        insertTrip(name);
        try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
            eventuallyShown(SampleTripSeed.NAME);
            eventually(onView(withContentDescription(menuLabel(name))), matches(isDisplayed()));

            onView(withContentDescription(menuLabel(SampleTripSeed.NAME))).check(doesNotExist());
            assertFalse(PrototypeStore.get().setArchived(SampleTripSeed.SEED_TRIP_ID, true));
            assertFalse(PrototypeStore.get().isArchived(SampleTripSeed.SEED_TRIP_ID));
        }
    }

    @Test
    public void rotation_keepsState() throws Exception {
        ensureSampleTrip();
        String name = uniqueName();
        String id = insertTrip(name);
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            eventuallyShown(name);
            archiveFromCard(name);
            eventuallyGone(name);

            home.recreate();

            eventuallyShown(SampleTripSeed.NAME);
            eventuallyGone(name);
            assertTrue(PrototypeStore.get().isArchived(id));
        }
        try (ActivityScenario<ArchivedTripsActivity> archived =
                     ActivityScenario.launch(ArchivedTripsActivity.class)) {
            eventuallyShown(name);

            archived.recreate();

            eventuallyShown(name);
            onView(withText(R.string.action_restore)).perform(click());
            eventuallyGone(name);
            archived.recreate();
            eventually(onView(withId(R.id.text_archived_empty)), matches(isDisplayed()));
        }
    }

    @Test
    public void emptyStates() throws Exception {
        try (ActivityScenario<ArchivedTripsActivity> ignored =
                     ActivityScenario.launch(ArchivedTripsActivity.class)) {
            eventually(onView(withId(R.id.text_archived_empty)), matches(isDisplayed()));
            onView(withId(R.id.text_archived_empty))
                    .check(matches(withText(R.string.archived_trips_empty)));
            onView(withId(R.id.text_archived_summary))
                    .check(matches(withEffectiveVisibility(Visibility.GONE)));
        }
    }

    @Test
    public void homeEmptyState_whenOnlyArchivedTripsRemain() throws Exception {
        // The shared sample trip can never be archived, so Home is only ever empty on a database
        // without it. Take it out for this test and put it back in its seed state afterwards.
        boolean hadSample = database.tripDao().countByIdSync(SampleTripSeed.SEED_TRIP_ID) > 0;
        String name = uniqueName();
        insertTrip(name);
        database.getOpenHelper().getWritableDatabase().execSQL("DELETE FROM trips WHERE id = ?",
                new Object[]{SampleTripSeed.SEED_TRIP_ID});
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            eventuallyShown(name);
            archiveFromCard(name);

            eventually(onView(withId(R.id.text_home_empty)),
                    matches(withText(R.string.home_empty_all_archived)));
            home.recreate();
            eventually(onView(withId(R.id.text_home_empty)),
                    matches(withText(R.string.home_empty_all_archived)));
        } finally {
            if (hadSample) {
                new SampleTripReset(PrototypeStore.get(), new SampleTripRows(database), BackupLog.NONE)
                        .reset();
            }
        }
    }

    @Test
    public void archiveReachesTheBackupQueueWhenBackupIsOn() throws Exception {
        String name = uniqueName();
        String id = insertTrip(name);
        app().backupSettingsForTest().setBackupEnabled(user, true);
        app().recordedScheduler().clear();
        try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
            eventuallyShown(name);

            archiveFromCard(name);

            await("archive queued for backup", () -> app().recordedScheduler().calls()
                    .contains("schedule:" + user + "/" + id));
        }
    }

    @Test
    public void profileRow_opensTheArchivedScreen() throws Exception {
        String name = uniqueName();
        String id = insertTrip(name);
        PrototypeStore.get().setArchived(id, true);
        try (ActivityScenario<ProfileActivity> ignored = ActivityScenario.launch(ProfileActivity.class)) {
            onView(allOf(withId(R.id.text_setting_title), withText(R.string.setting_archived_trips)))
                    .perform(scrollTo(), click());

            eventuallyShown(name);
        }
    }
}
