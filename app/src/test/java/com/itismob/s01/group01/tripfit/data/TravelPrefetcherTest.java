package com.itismob.s01.group01.tripfit.data;

import static org.junit.Assert.assertEquals;

import com.itismob.s01.group01.tripfit.prototype.TripSnapshot;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class TravelPrefetcherTest {
    private final List<Result.Callback<Integer>> pending = new ArrayList<>();
    private int requests;
    private int rerenders;
    private final TravelPrefetcher prefetcher = new TravelPrefetcher((stops, cb) -> {
        requests++;
        pending.add(cb);
    });

    private static TripSnapshot.Stop stop(double lat, double lng) {
        TripSnapshot.Stop s = new TripSnapshot.Stop();
        s.hasLocation = true; s.lat = lat; s.lng = lng;
        return s;
    }

    private void prefetch(List<TripSnapshot.Stop> stops, boolean alive) {
        prefetcher.prefetch(stops, () -> alive, () -> rerenders++);
    }

    @Test
    public void requestsOnceForTheSameStopSet() {
        List<TripSnapshot.Stop> stops = Arrays.asList(stop(1, 2), stop(1.01, 2));
        prefetch(stops, true);
        prefetch(stops, true);
        assertEquals(1, requests);
    }

    @Test
    public void sameStopsInAnotherOrderAreTheSameSet() {
        TripSnapshot.Stop a = stop(1, 2), b = stop(1.01, 2);
        prefetch(Arrays.asList(a, b), true);
        prefetch(Arrays.asList(b, a), true);
        assertEquals(1, requests);
    }

    @Test
    public void changedStopSetRequestsAgain() {
        prefetch(Arrays.asList(stop(1, 2), stop(1.01, 2)), true);
        prefetch(Arrays.asList(stop(1, 2), stop(1.02, 2)), true);
        assertEquals(2, requests);
    }

    @Test
    public void changedExplicitModeRequestsAgain() {
        TripSnapshot.Stop a = stop(1, 2), b = stop(1.01, 2);
        prefetch(Arrays.asList(a, b), true);
        b.mode = "Driving";
        prefetch(Arrays.asList(a, b), true);
        assertEquals(2, requests);
    }

    @Test
    public void fewerThanTwoLocatedStopsMakesNoRequest() {
        prefetch(Arrays.asList(stop(1, 2), new TripSnapshot.Stop()), true);
        prefetch(new ArrayList<>(), true);
        assertEquals(0, requests);
    }

    @Test
    public void rerendersOnceWhenNewLegsAreStored() {
        prefetch(Arrays.asList(stop(1, 2), stop(1.01, 2)), true);
        pending.get(0).onResult(Result.success(2));
        assertEquals(1, rerenders);
    }

    @Test
    public void doesNotRerenderOnError() {
        prefetch(Arrays.asList(stop(1, 2), stop(1.01, 2)), true);
        pending.get(0).onResult(Result.error("offline"));
        assertEquals(0, rerenders);
    }

    @Test
    public void rerendersOnceWhenEverythingWasAlreadyCached() {
        prefetch(Arrays.asList(stop(1, 2), stop(1.01, 2)), true);
        pending.get(0).onResult(Result.success(0));
        assertEquals(1, rerenders);
    }

    @Test
    public void doesNotLoopWhenZeroLegRerenderPrefetchesAgain() {
        List<TripSnapshot.Stop> stops = Arrays.asList(stop(1, 2), stop(1.01, 2));
        Runnable[] render = new Runnable[1];
        render[0] = () -> {
            rerenders++;
            prefetcher.prefetch(stops, () -> true, render[0]);
        };
        prefetcher.prefetch(stops, () -> true, render[0]);
        pending.get(0).onResult(Result.success(0));
        assertEquals(1, requests);
        assertEquals(1, rerenders);
    }

    @Test
    public void ignoresCallbackWhenScreenIsGone() {
        prefetch(Arrays.asList(stop(1, 2), stop(1.01, 2)), false);
        pending.get(0).onResult(Result.success(2));
        assertEquals(0, rerenders);
    }

    @Test
    public void failureAllowsALaterRetryForTheSameSet() {
        List<TripSnapshot.Stop> stops = Arrays.asList(stop(1, 2), stop(1.01, 2));
        prefetch(stops, true);
        pending.get(0).onResult(Result.error("offline"));
        prefetch(stops, true);
        assertEquals(2, requests);
    }

    @Test
    public void rerenderThatPrefetchesAgainDoesNotLoop() {
        List<TripSnapshot.Stop> stops = Arrays.asList(stop(1, 2), stop(1.01, 2));
        Runnable[] render = new Runnable[1];
        render[0] = () -> {
            rerenders++;
            prefetcher.prefetch(stops, () -> true, render[0]);
        };
        prefetcher.prefetch(stops, () -> true, render[0]);
        pending.get(0).onResult(Result.success(2));
        assertEquals(1, requests);
        assertEquals(1, rerenders);
    }
}
