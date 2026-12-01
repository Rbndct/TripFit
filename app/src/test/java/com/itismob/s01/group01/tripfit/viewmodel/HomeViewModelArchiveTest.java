package com.itismob.s01.group01.tripfit.viewmodel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.lifecycle.MutableLiveData;

import com.itismob.s01.group01.tripfit.data.TripRepository;
import com.itismob.s01.group01.tripfit.data.local.TripItemCount;
import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;
import com.itismob.s01.group01.tripfit.prototype.PrototypeStore;
import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;
import com.itismob.s01.group01.tripfit.ui.HomeTripRow;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Home hides archived trips (a filter over the unchanged Room list) and the Archived screen lists them. */
public class HomeViewModelArchiveTest {

    private static final String A = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
    private static final String B = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";

    @Rule
    public MainThreadRule mainThread = new MainThreadRule();

    private final MutableLiveData<List<TripEntity>> trips = new MutableLiveData<>();
    private final MutableLiveData<List<TripItemCount>> counts = new MutableLiveData<>();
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
        viewModel.getTripRows().observeForever(rows -> { });
        viewModel.getArchivedRows().observeForever(rows -> { });
    }

    @After
    public void tearDown() {
        PrototypeStore.resetForTesting();
    }

    private static TripEntity trip(String id, String name) {
        return new TripEntity(id, "owner", name, null, null, null, null);
    }

    private void publish(TripEntity... entities) {
        trips.setValue(new ArrayList<>(Arrays.asList(entities)));
        counts.setValue(Collections.emptyList());
    }

    private static List<String> ids(List<HomeTripRow> rows) {
        List<String> ids = new ArrayList<>();
        for (HomeTripRow row : rows) {
            ids.add(row.getTripId());
        }
        return ids;
    }

    @Test
    public void archivedHiddenFromMainList() {
        publish(trip(A, "Alpha"), trip(B, "Beta"));

        assertTrue(viewModel.archive(A));

        assertEquals(Collections.singletonList(B), ids(viewModel.getTripRows().getValue()));
        assertEquals(Collections.singletonList(A), ids(viewModel.getArchivedRows().getValue()));
    }

    @Test
    public void restoredReturns() {
        publish(trip(A, "Alpha"), trip(B, "Beta"));
        viewModel.archive(A);

        assertTrue(viewModel.restore(A));

        assertEquals(Arrays.asList(A, B), ids(viewModel.getTripRows().getValue()));
        assertTrue(viewModel.getArchivedRows().getValue().isEmpty());
    }

    @Test
    public void allArchived_showsEmptyState() {
        publish(trip(A, "Alpha"), trip(B, "Beta"));

        viewModel.archive(A);
        viewModel.archive(B);

        assertNotNull(viewModel.getTripRows().getValue());
        assertTrue(viewModel.getTripRows().getValue().isEmpty());
        assertEquals(2, viewModel.getArchivedRows().getValue().size());
    }

    @Test
    public void sampleNeverHidden() {
        SampleTripSeed.seedStoreState(PrototypeStore.get());
        publish(trip(SampleTripSeed.SEED_TRIP_ID, "Tokyo Trip"), trip(A, "Alpha"));

        assertFalse(viewModel.archive(SampleTripSeed.SEED_TRIP_ID));

        assertEquals(Arrays.asList(SampleTripSeed.SEED_TRIP_ID, A),
                ids(viewModel.getTripRows().getValue()));
        assertTrue(viewModel.getArchivedRows().getValue().isEmpty());
    }

    @Test
    public void archivedFlagInStoreHidesTripEvenWithoutTheViewModelCall() {
        publish(trip(A, "Alpha"));
        PrototypeStore.get().setArchived(A, true);

        viewModel.refresh();

        assertTrue(viewModel.getTripRows().getValue().isEmpty());
        assertEquals(Collections.singletonList(A), ids(viewModel.getArchivedRows().getValue()));
    }

    @Test
    public void archivingATripThatIsNotInTheOwnersList_showsNothing() {
        publish(trip(A, "Alpha"));
        PrototypeStore.get().setArchived(B, true); // some other owner's trip id

        viewModel.refresh();

        assertEquals(Collections.singletonList(A), ids(viewModel.getTripRows().getValue()));
        assertTrue(viewModel.getArchivedRows().getValue().isEmpty());
    }

    @Test
    public void newTripAppearsInMainListWhileOthersStayArchived() {
        publish(trip(A, "Alpha"));
        viewModel.archive(A);

        publish(trip(A, "Alpha"), trip(B, "Beta"));

        assertEquals(Collections.singletonList(B), ids(viewModel.getTripRows().getValue()));
        assertEquals(Collections.singletonList(A), ids(viewModel.getArchivedRows().getValue()));
    }
}
