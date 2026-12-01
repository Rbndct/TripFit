package com.itismob.s01.group01.tripfit.viewmodel;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.Transformations;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.itismob.s01.group01.tripfit.data.CurrencyRates;
import com.itismob.s01.group01.tripfit.data.TripRepository;
import com.itismob.s01.group01.tripfit.data.local.TripItemCount;
import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;
import com.itismob.s01.group01.tripfit.prototype.BudgetSettings;
import com.itismob.s01.group01.tripfit.prototype.PrototypeStore;
import com.itismob.s01.group01.tripfit.prototype.TripMeta;
import com.itismob.s01.group01.tripfit.ui.HomeTripRow;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Home's trip rows. Room still lists every owned trip; the archive flag lives in the prototype
 * store, so the list is split here into the trips Home shows and the archived ones.
 */
public class HomeViewModel extends ViewModel {

    /** The owner's trips split by the archive flag, built in one pass so the two lists agree. */
    private static final class Split {
        final List<HomeTripRow> visible;
        final List<HomeTripRow> archived;

        Split(List<HomeTripRow> visible, List<HomeTripRow> archived) {
            this.visible = visible;
            this.archived = archived;
        }
    }

    private final MediatorLiveData<Split> split = new MediatorLiveData<>();
    private final LiveData<List<HomeTripRow>> tripRows =
            Transformations.map(split, value -> value.visible);
    private final LiveData<List<HomeTripRow>> archivedRows =
            Transformations.map(split, value -> value.archived);
    private final LiveData<HomeEmptyState> emptyState = Transformations.distinctUntilChanged(
            Transformations.map(split, HomeViewModel::emptyStateOf));

    private List<TripEntity> latestTrips = new ArrayList<>();
    private Map<String, TripItemCount> latestCounts = new HashMap<>();

    public HomeViewModel(TripRepository repository) {
        LiveData<List<TripEntity>> trips = repository.observeTrips();
        LiveData<List<TripItemCount>> counts = repository.observeTripItemCounts();

        split.addSource(trips, value -> {
            latestTrips = value != null ? value : new ArrayList<>();
            split.setValue(buildRows());
        });
        split.addSource(counts, value -> {
            latestCounts = indexByTripId(value);
            split.setValue(buildRows());
        });
    }

    public LiveData<List<HomeTripRow>> getTripRows() {
        return tripRows;
    }

    /** Archived trips of the owner, for the Archived trips screen. */
    public LiveData<List<HomeTripRow>> getArchivedRows() {
        return archivedRows;
    }

    /**
     * The empty message to show, derived from the same split as the lists so it never reports a
     * state the lists did not have at the same moment. Nothing is emitted before the first list.
     */
    public LiveData<HomeEmptyState> getEmptyState() {
        return emptyState;
    }

    private static HomeEmptyState emptyStateOf(Split value) {
        if (!value.visible.isEmpty()) {
            return HomeEmptyState.NONE;
        }
        return value.archived.isEmpty() ? HomeEmptyState.NO_TRIPS : HomeEmptyState.ALL_ARCHIVED;
    }

    /** Hides a trip from Home. False when it cannot be archived (the sample trip) or already is. */
    public boolean archive(String tripId) {
        return setArchived(tripId, true);
    }

    /** Returns an archived trip to Home. */
    public boolean restore(String tripId) {
        return setArchived(tripId, false);
    }

    private boolean setArchived(String tripId, boolean archived) {
        boolean changed = PrototypeStore.get().setArchived(tripId, archived);
        if (changed) {
            refresh();
        }
        return changed;
    }

    private Split buildRows() {
        PrototypeStore store = PrototypeStore.get();
        List<HomeTripRow> visible = new ArrayList<>();
        List<HomeTripRow> archived = new ArrayList<>();
        for (TripEntity trip : latestTrips) {
            TripItemCount count = latestCounts.get(trip.getId());
            int stopCount = count != null ? count.stopCount : 0;
            HomeTripRow row = buildRow(trip, stopCount);
            (store.isArchived(trip.getId()) ? archived : visible).add(row);
        }
        return new Split(visible, archived);
    }

    /** Trip length, city, start date and budget come from the persistent store's trip details. */
    private HomeTripRow buildRow(TripEntity trip, int stopCount) {
        PrototypeStore store = PrototypeStore.get();
        TripMeta meta = store.meta(trip.getId());
        BudgetSettings budget = store.budget(trip.getId());
        String total = CurrencyRates.format(budget.tripTotal(meta.getDays()), budget.getHomeCurrency());
        return new HomeTripRow(trip.getId(), trip.getName(), meta.getDays(), stopCount,
                meta.getCity(), meta.getStartDateIso(), store.isSample(trip.getId()), total);
    }

    /**
     * Rebuilds the rows after trip details or budgets changed in the store (not in Room).
     * Must run on the main thread: it calls {@code setValue}.
     */
    public void refresh() {
        split.setValue(buildRows());
    }

    private static Map<String, TripItemCount> indexByTripId(List<TripItemCount> counts) {
        Map<String, TripItemCount> byTripId = new HashMap<>();
        if (counts != null) {
            for (TripItemCount count : counts) {
                byTripId.put(count.tripId, count);
            }
        }
        return byTripId;
    }

    public static class Factory implements ViewModelProvider.Factory {
        private final TripRepository repository;

        public Factory(TripRepository repository) {
            this.repository = repository;
        }

        @NonNull
        @Override
        public <T extends ViewModel> T create(@NonNull Class<T> modelClass) {
            return (T) new HomeViewModel(repository);
        }
    }
}
