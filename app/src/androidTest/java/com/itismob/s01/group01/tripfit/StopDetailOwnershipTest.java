package com.itismob.s01.group01.tripfit;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.content.Intent;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.itismob.s01.group01.tripfit.data.local.TripFitDatabase;
import com.itismob.s01.group01.tripfit.data.local.entity.ItineraryItemEntity;
import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;
import com.itismob.s01.group01.tripfit.prototype.PrototypeStore;
import com.itismob.s01.group01.tripfit.prototype.TripMeta;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.UUID;

/** A stop screen only shows an item that really belongs to the trip it was opened for. */
@RunWith(AndroidJUnit4.class)
public class StopDetailOwnershipTest {

    private static final long WAIT_MS = 8_000L;

    @After
    public void signOutFixtureUser() {
        ((TripFitTestApp) ApplicationProvider.getApplicationContext()).setSession(null);
    }

    private static Intent intent(Context context, String tripId, String itemId) {
        return new Intent(context, StopDetailActivity.class)
                .putExtra(HomeActivity.EXTRA_TRIP_ID, tripId)
                .putExtra(StopDetailActivity.EXTRA_ITEM_ID, itemId);
    }

    /** Two trips of the signed-in user, one stop in each; returns {tripA, itemA, tripB, itemB}. */
    private static String[] twoTripsWithOneStopEach(Context context) {
        TripFitDatabase database = TripFitDatabase.getInstance(context);
        String owner = ((TripFitTestApp) context).signInFixtureUser();
        String[] ids = {UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                UUID.randomUUID().toString(), UUID.randomUUID().toString()};
        PrototypeStore.resetForTesting();
        for (int i = 0; i < 2; i++) {
            String trip = ids[i * 2];
            database.tripDao().insert(new TripEntity(trip, owner, "Ownership " + i,
                    null, null, null, null));
            PrototypeStore.get().setMeta(trip, new TripMeta("Manila", "", 2, "PHP", null));
            database.itineraryItemDao().insert(new ItineraryItemEntity(ids[i * 2 + 1], trip, null,
                    "Stop " + i, 1, null, 30, false, null, null, 0));
        }
        return ids;
    }

    @Test
    public void itemOfAnotherTrip_closesTheScreen() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        String[] ids = twoTripsWithOneStopEach(context);

        // trip A is the user's own, but the item belongs to trip B
        try (ActivityScenario<StopDetailActivity> scenario =
                     ActivityScenario.launch(intent(context, ids[0], ids[3]))) {
            awaitState(scenario, Lifecycle.State.DESTROYED);
        }
    }

    @Test
    public void itemOfTheGivenTrip_staysOpen() {
        Context context = ApplicationProvider.getApplicationContext();
        String[] ids = twoTripsWithOneStopEach(context);

        try (ActivityScenario<StopDetailActivity> scenario =
                     ActivityScenario.launch(intent(context, ids[0], ids[1]))) {
            onView(withId(R.id.text_stop_title)).check(matches(isDisplayed()));
            assertEquals(Lifecycle.State.RESUMED, scenario.getState());
        }
    }

    private static void awaitState(ActivityScenario<?> scenario, Lifecycle.State expected)
            throws InterruptedException {
        long end = System.currentTimeMillis() + WAIT_MS;
        while (System.currentTimeMillis() < end) {
            if (scenario.getState() == expected) {
                return;
            }
            Thread.sleep(50);
        }
        assertEquals(expected, scenario.getState());
    }
}
