package com.itismob.s01.group01.tripfit.viewmodel;

import static org.junit.Assert.assertEquals;

import androidx.lifecycle.MutableLiveData;

import com.itismob.s01.group01.tripfit.data.TripRepository;
import com.itismob.s01.group01.tripfit.data.local.TripItemCount;
import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;
import com.itismob.s01.group01.tripfit.prototype.PrototypeStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Home's empty message comes from one LiveData, so it can never flash a stale intermediate state. */
public class HomeViewModelEmptyStateTest {

    private static final String A = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
    private static final String B = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";

    @Rule
    public MainThreadRule mainThread = new MainThreadRule();

    private final MutableLiveData<List<TripEntity>> trips = new MutableLiveData<>();
    private final MutableLiveData<List<TripItemCount>> counts = new MutableLiveData<>();
    private final List<HomeEmptyState> emitted = new ArrayList<>();
    private HomeViewModel viewModel;

    @Before
    public void setUp() {
        PrototypeStore.resetForTesting();
        TripRepository repository = (TripRepository) Proxy.newProxyInstance(
                TripRepository.class.getClassLoader(), new Class<?>[]{TripRepository.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "observeTrips":
                            return trips;
                        case "observeTripItemCounts":
                            return counts;
                        default:
                            return null;
                    }
                });
        viewModel = new HomeViewModel(repository);
        viewModel.getEmptyState().observeForever(emitted::add);
    }

    @After
    public void tearDown() {
        PrototypeStore.resetForTesting();
    }

    private static TripEntity trip(String id) {
        return new TripEntity(id, "owner", "Trip " + id.charAt(0), null, null, null, null);
    }

    private void publish(TripEntity... entities) {
        trips.setValue(new ArrayList<>(Arrays.asList(entities)));
        counts.setValue(Collections.emptyList());
    }

    @Test
    public void archivingTheLastVisibleTrip_goesStraightToAllArchived() {
        publish(trip(A));
        emitted.clear();

        assertEquals(true, viewModel.archive(A));

        assertEquals(Collections.singletonList(HomeEmptyState.ALL_ARCHIVED), emitted);
    }

    @Test
    public void noTripsAtAll_isNoTrips() {
        publish();

        assertEquals(HomeEmptyState.NO_TRIPS, emitted.get(emitted.size() - 1));
    }

    @Test
    public void visibleTrips_isNone() {
        publish(trip(A), trip(B));

        assertEquals(HomeEmptyState.NONE, emitted.get(emitted.size() - 1));
    }

    @Test
    public void restoringFromAllArchived_returnsToNone() {
        publish(trip(A));
        viewModel.archive(A);

        viewModel.restore(A);

        assertEquals(HomeEmptyState.NONE, emitted.get(emitted.size() - 1));
    }

    @Test
    public void nothingEmittedBeforeTheFirstTripList() {
        assertEquals(Collections.emptyList(), emitted);
    }
}
