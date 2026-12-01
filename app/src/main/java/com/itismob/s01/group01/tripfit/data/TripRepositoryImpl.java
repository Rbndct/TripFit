package com.itismob.s01.group01.tripfit.data;

import android.util.Log;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;

import com.itismob.s01.group01.tripfit.backup.BackupLog;
import com.itismob.s01.group01.tripfit.backup.TripChangeListener;
import com.itismob.s01.group01.tripfit.data.local.ItineraryItemWithPlace;
import com.itismob.s01.group01.tripfit.data.local.TripFitDatabase;
import com.itismob.s01.group01.tripfit.data.local.TripItemCount;
import com.itismob.s01.group01.tripfit.data.local.dao.ItineraryItemDao;
import com.itismob.s01.group01.tripfit.data.local.entity.CityEntity;
import com.itismob.s01.group01.tripfit.data.local.entity.ItineraryItemEntity;
import com.itismob.s01.group01.tripfit.data.local.entity.PlaceEntity;
import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;
import com.itismob.s01.group01.tripfit.data.remote.dto.CityDto;
import com.itismob.s01.group01.tripfit.data.remote.dto.PlaceDto;
import com.itismob.s01.group01.tripfit.prototype.CatalogSuggestions;
import com.itismob.s01.group01.tripfit.prototype.DemoCatalog;
import com.itismob.s01.group01.tripfit.prototype.ItemDetails;
import com.itismob.s01.group01.tripfit.prototype.PrototypeStore;
import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;
import com.itismob.s01.group01.tripfit.prototype.StopFormRules;
import com.itismob.s01.group01.tripfit.prototype.TripSnapshots;
import com.itismob.s01.group01.tripfit.prototype.WeatherPlanning;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

public class TripRepositoryImpl implements TripRepository {

    private static final String TAG = "TripRepository";
    static final String PIN_PREFIX = "pin-";
    private static final int PLACE_SEARCH_LIMIT = 25;

    private final TripFitDatabase database;
    private final AppExecutors executors;
    private final RemoteDataSource remoteDataSource;
    private final TripChangeListener changeListener;
    private final BackupLog backupLog;
    private final Supplier<String> currentUserId;

    /**
     * @param changeListener told the affected trip id after each successful write; may be null
     * @param backupLog      receives listener faults (class name only, never trip data); may be null
     * @param currentUserId  the signed-in user's id, or null when signed out. The repository only
     *                       calls it on its disk executor, never on the main thread. In the app it
     *                       is the in-memory {@code CurrentUser}, so it does not block
     */
    public TripRepositoryImpl(TripFitDatabase database, AppExecutors executors,
                               RemoteDataSource remoteDataSource,
                               TripChangeListener changeListener, BackupLog backupLog,
                               Supplier<String> currentUserId) {
        this.currentUserId = currentUserId;
        this.database = database;
        this.executors = executors;
        this.remoteDataSource = remoteDataSource;
        this.changeListener = changeListener;
        this.backupLog = backupLog == null ? BackupLog.NONE : backupLog;
    }

    /** Tells the listener a trip changed. Call on the write thread, only after the write succeeded. */
    private void notifyChanged(String tripId) {
        if (changeListener == null || tripId == null) {
            return;
        }
        try {
            changeListener.onTripChanged(tripId);
        } catch (RuntimeException e) {
            // the write is committed; a listener fault must not turn it into a reported failure
            backupLog.warn(TAG, e);
        }
    }

    /**
     * Resolves the affected trips and tells the listener, all inside the guard: the write already
     * landed, so a failing lookup here must never be reported as a failed save.
     */
    private void notifyChanged(Supplier<? extends Collection<String>> affectedTrips) {
        if (changeListener == null) {
            return;
        }
        try {
            for (String tripId : affectedTrips.get()) {
                notifyChanged(tripId);
            }
        } catch (RuntimeException e) {
            backupLog.warn(TAG, e);
        }
    }

    /** Distinct trips that own the given items; unknown items are skipped. */
    private Set<String> tripsOf(Collection<String> itemIds) {
        Set<String> trips = new LinkedHashSet<>();
        for (String itemId : itemIds) {
            String tripId = database.itineraryItemDao().tripIdForItem(itemId);
            if (tripId != null) {
                trips.add(tripId);
            }
        }
        return trips;
    }

    /**
     * The signed-in user's id, or null when signed out or when the lookup failed (a failed lookup
     * must never widen what is visible). Disk-executor thread only.
     */
    private String userIdOrNull() {
        try {
            return currentUserId.get();
        } catch (RuntimeException e) {
            backupLog.warn(TAG, e);
            return null;
        }
    }

    /**
     * A LiveData for the current user. The user lookup runs on the disk executor, then the Room
     * query is attached on the main thread; nothing is emitted until then, so a screen never flashes
     * an empty or wrong list while it resolves. In the app the lookup is an in-memory read that, in
     * the first moments after process start only, waits (bounded) for the launch fill, so a screen
     * restored right at launch queries with the real user. The user is resolved once per call: a
     * screen opened after a sign-in or sign-out asks again.
     */
    private <T> LiveData<T> forCurrentUser(Function<String, LiveData<T>> query) {
        MediatorLiveData<T> result = new MediatorLiveData<>();
        executors.diskIO().execute(() -> {
            String userId = userIdOrNull();
            executors.mainThread().execute(() -> result.addSource(query.apply(userId), result::setValue));
        });
        return result;
    }

    @Override
    public LiveData<List<TripEntity>> observeTrips() {
        return forCurrentUser(userId ->
                database.tripDao().observeTripsForOwner(userId, SampleTripSeed.SEED_TRIP_ID));
    }

    @Override
    public LiveData<TripEntity> observeTrip(String tripId) {
        return forCurrentUser(userId ->
                database.tripDao().observeByIdForOwner(tripId, userId, SampleTripSeed.SEED_TRIP_ID));
    }

    @Override
    public LiveData<List<TripItemCount>> observeTripItemCounts() {
        return forCurrentUser(userId -> database.itineraryItemDao()
                .observeItemCountsForOwner(userId, SampleTripSeed.SEED_TRIP_ID));
    }

    @Override
    public LiveData<List<ItineraryItemEntity>> observeItineraryItems(String tripId) {
        return database.itineraryItemDao().observeByTripId(tripId);
    }

    @Override
    public LiveData<List<ItineraryItemWithPlace>> observeItineraryItemsWithPlaceNames(String tripId) {
        return database.itineraryItemDao().observeByTripIdWithPlace(tripId);
    }

    @Override
    public LiveData<ItineraryItemWithPlace> observeItemWithPlace(String itemId) {
        return database.itineraryItemDao().observeByIdWithPlace(itemId);
    }

    @Override
    public void addItineraryItem(String itemId, String tripId, String customName, int day,
                                 String time, Integer durationMin, boolean booked,
                                 Result.Callback<Void> callback) {
        executors.diskIO().execute(() -> {
            try {
                int position = database.itineraryItemDao().nextPositionSync(tripId, day);
                ItineraryItemEntity item = new ItineraryItemEntity(
                        itemId, tripId, null, customName, day, time,
                        durationMin, booked, null, null, position
                );
                database.itineraryItemDao().insert(item);
                notifyChanged(tripId);
                deliver(callback, Result.success(null));
            } catch (RuntimeException e) {
                deliver(callback, Result.error("Could not save destination: " + e.getMessage()));
            }
        });
    }

    @Override
    public void addItineraryItemFromPlace(String itemId, String tripId, PlaceDto place, int day,
                                          String time, Integer durationMin, boolean booked,
                                          Result.Callback<Void> callback) {
        executors.diskIO().execute(() -> {
            try {
                cachePlace(place);
                int position = database.itineraryItemDao().nextPositionSync(tripId, day);
                ItineraryItemEntity item = new ItineraryItemEntity(
                        itemId, tripId, place.getId(), null, day, time,
                        durationMin, booked, null, null, position
                );
                database.itineraryItemDao().insert(item);
                notifyChanged(tripId);
                deliver(callback, Result.success(null));
            } catch (RuntimeException e) {
                deliver(callback, Result.error("Could not save destination: " + e.getMessage()));
            }
        });
    }

    @Override
    public void addCatalogPlaces(String tripId, List<DemoCatalog.Place> places, int targetDay,
                                 boolean spread, Result.Callback<Void> callback) {
        List<DemoCatalog.Place> picks = new ArrayList<>(places);
        writeCatalog(tripId, callback, previous -> {
            int tripDays = validatedTripDays(tripId, targetDay);
            Set<String> names = catalogNames(tripId);
            for (int i = 0; i < picks.size(); i++) {
                DemoCatalog.Place place = picks.get(i);
                requireUnplanned(names, place);
                int day = CatalogSuggestions.dayForPick(targetDay, tripDays, i, spread);
                insertCatalogStop(UUID.randomUUID().toString(), tripId, place, day, null,
                        place.minutes, false, place.itemDetails(), previous);
            }
        });
    }

    @Override
    public void addCatalogPlace(String itemId, String tripId, DemoCatalog.Place place, int day,
                                String time, int durationMin, boolean booked, ItemDetails details,
                                Result.Callback<Void> callback) {
        writeCatalog(tripId, callback, previous -> {
            validatedTripDays(tripId, day);
            requireUnplanned(catalogNames(tripId), place);
            insertCatalogStop(itemId, tripId, place, day, time, durationMin, booked,
                    details, previous);
        });
    }

    @Override
    public void replaceWithCatalogPlace(String tripId, String itemId, DemoCatalog.Place place,
                                        Result.Callback<Void> callback) {
        writeCatalog(tripId, callback, previous -> {
            requireUnplanned(catalogNames(tripId), place);
            cacheCatalogPlace(place);
            if (database.itineraryItemDao().replaceFlexiblePlace(tripId, itemId,
                    place.id, place.minutes) != 1) {
                throw new IllegalStateException(CATALOG_STOP_UNAVAILABLE);
            }
            saveCatalogDetails(itemId, place.itemDetails(), previous);
        });
    }

    @Override
    public void swapWeatherStops(String tripId, String outdoorId, String indoorId,
                                 Result.Callback<Void> callback) {
        runVoid("", callback, () -> database.runInTransaction(() -> {
            ItineraryItemDao dao = database.itineraryItemDao();
            ItineraryItemWithPlace outdoor = null;
            ItineraryItemWithPlace indoor = null;
            for (ItineraryItemWithPlace stop : dao.listWithPlaceSync(tripId)) {
                if (stop.item.getId().equals(outdoorId)) {
                    outdoor = stop;
                } else if (stop.item.getId().equals(indoorId)) {
                    indoor = stop;
                }
            }
            if (outdoor == null || indoor == null
                    || !WeatherPlanning.canTradeDays(outdoor, indoor, PrototypeStore.get())) {
                throw new IllegalStateException(CATALOG_STOP_UNAVAILABLE);
            }
            dao.updateDayAndPosition(outdoorId, indoor.item.getDay(), indoor.item.getPosition());
            dao.updateDayAndPosition(indoorId, outdoor.item.getDay(), outdoor.item.getPosition());
        }), () -> Collections.singleton(tripId));
    }

    private int validatedTripDays(String tripId, int day) {
        int days = PrototypeStore.get().meta(tripId).getDays();
        if (day < 1 || day > days) {
            throw new IllegalArgumentException("Day out of range");
        }
        return days;
    }

    private Set<String> catalogNames(String tripId) {
        return CatalogSuggestions.plannedNames(database.itineraryItemDao().listWithPlaceSync(tripId));
    }

    private static void requireUnplanned(Set<String> names, DemoCatalog.Place place) {
        if (!names.add(DemoCatalog.nameKey(place.name))) {
            throw new IllegalStateException(CATALOG_ALREADY_PLANNED);
        }
    }

    private void insertCatalogStop(String id, String tripId, DemoCatalog.Place place, int day,
                                   String time, int minutes, boolean booked, ItemDetails details,
                                   Map<String, ItemDetails> previous) {
        cacheCatalogPlace(place);
        ItineraryItemDao dao = database.itineraryItemDao();
        dao.insertNew(new ItineraryItemEntity(id, tripId, place.id, null, day, time, minutes,
                booked, null, null, dao.nextPositionSync(tripId, day)));
        saveCatalogDetails(id, details, previous);
    }

    private void cacheCatalogPlace(DemoCatalog.Place place) {
        cacheCatalogPlace(database, place);
    }

    static void cacheCatalogPlace(TripFitDatabase database, DemoCatalog.Place place) {
        cacheCity(database, OfflineData.toDto(place.catalogCity));
        cachePlace(database, OfflineData.toDto(place));
    }

    private void cachePlace(PlaceDto place) {
        cachePlace(database, place);
    }

    private static void cachePlace(TripFitDatabase database, PlaceDto place) {
        database.placeDao().upsert(new PlaceEntity(
                place.getId(), place.getCityId(), place.getName(), place.getCategory(),
                place.getLat(), place.getLng(), place.getAddress(), place.getPriceTier(),
                place.getRating(), place.isHiddenGem(), place.getDescription(),
                place.getImageUrl(), null, null, null, null
        ));
    }

    private void cacheCity(CityDto city) {
        cacheCity(database, city);
    }

    private static void cacheCity(TripFitDatabase database, CityDto city) {
        database.cityDao().upsert(new CityEntity(
                city.getId(), city.getName(), city.getCountry(), city.getLat(), city.getLng(),
                null, null, System.currentTimeMillis()));
    }

    private void writeCatalog(String tripId, Result.Callback<Void> callback,
                              Consumer<Map<String, ItemDetails>> work) {
        executors.diskIO().execute(() -> {
            try {
                catalogTransaction(work);
                notifyChanged(tripId); // once per call, however many stops it added
                deliver(callback, Result.success(null));
            } catch (RuntimeException e) {
                deliver(callback, Result.error(e.getMessage()));
            }
        });
    }

    private void catalogTransaction(Consumer<Map<String, ItemDetails>> work) {
        Map<String, ItemDetails> previous = new HashMap<>();
        try {
            database.runInTransaction(() -> work.accept(previous));
        } catch (RuntimeException e) {
            PrototypeStore store = PrototypeStore.get();
            previous.forEach((id, details) -> {
                if (details == null) {
                    store.removeItemDetails(id);
                } else {
                    store.setItemDetails(id, details);
                }
            });
            throw e;
        }
    }

    private static void saveCatalogDetails(String id, ItemDetails details,
                                           Map<String, ItemDetails> previous) {
        PrototypeStore store = PrototypeStore.get();
        previous.put(id, store.itemDetails(id));
        store.setItemDetails(id, details);
    }

    @Override
    public void createTrip(String name, Result.Callback<String> callback) {
        executors.diskIO().execute(() -> {
            try {
                String owner = userIdOrNull();
                if (owner == null) {
                    deliver(callback, Result.error("Sign in to create a trip"));
                    return;
                }
                String tripId = UUID.randomUUID().toString();
                database.tripDao().insert(new TripEntity(tripId, owner, name, null, null, null, null));
                notifyChanged(tripId);
                deliver(callback, Result.success(tripId));
            } catch (RuntimeException e) {
                deliver(callback, Result.error("Could not create trip: " + e.getMessage()));
            }
        });
    }

    @Override
    public void renameTrip(String tripId, String name, Result.Callback<Void> callback) {
        executors.diskIO().execute(() -> {
            try {
                database.tripDao().updateName(tripId, name);
                notifyChanged(tripId);
                deliver(callback, Result.success(null));
            } catch (RuntimeException e) {
                deliver(callback, Result.error("Could not rename trip: " + e.getMessage()));
            }
        });
    }

    @Override
    public void maxStopDay(String tripId, Result.Callback<Integer> callback) {
        executors.diskIO().execute(() -> {
            try {
                deliver(callback, Result.success(database.itineraryItemDao().maxDaySync(tripId)));
            } catch (RuntimeException e) {
                deliver(callback, Result.error("Could not read stops: " + e.getMessage()));
            }
        });
    }

    /**
     * The sample trip is shared: it is seeded with no owner and stays that way, so every account
     * sees it (see {@code TripDao.tripsForOwner}) and the guest claim never takes it.
     */
    @Override
    public void ensureSeedData(Result.Callback<Void> callback) {
        executors.diskIO().execute(() -> {
            try {
                Map<String, ItemDetails> seededDetails = new HashMap<>();
                database.runInTransaction(() -> {
                    if (database.tripDao().countSync() != 0) {
                        return;
                    }
                    database.tripDao().insert(new TripEntity(
                            SampleTripSeed.SEED_TRIP_ID, null, SampleTripSeed.NAME, null, null, null, null));
                    seededDetails.putAll(SampleTripRows.insertSeedStops(database));
                });
                PrototypeStore store = PrototypeStore.get();
                store.putItemDetailsQuietly(seededDetails); // after the commit: nothing to roll back
                if (database.tripDao().countByIdSync(SampleTripSeed.SEED_TRIP_ID) > 0) {
                    SampleTripSeed.seedStoreState(store);
                }
                deliver(callback, Result.success(null));
            } catch (RuntimeException e) {
                deliver(callback, Result.error("Could not seed trip data: " + e.getMessage()));
            }
        });
    }

    @Override
    public void fetchCities(Result.Callback<List<CityDto>> callback) {
        executors.diskIO().execute(() -> {
            List<CityDto> cities = new ArrayList<>();
            try {
                cities.addAll(remoteDataSource.fetchCitiesSync());
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Supabase cities unavailable, using offline demo data: " + e.getMessage());
            }
            for (CityDto sample : OfflineData.cities()) {
                if (cities.stream().noneMatch(city -> sample.getName().equalsIgnoreCase(city.getName()))) {
                    cities.add(sample);
                }
            }
            try {
                cities.forEach(this::cacheCity);
                deliver(callback, Result.success(cities));
            } catch (RuntimeException e) {
                deliver(callback, Result.error(e.getMessage()));
            }
        });
    }

    @Override
    public void searchPlaces(String cityId, String query, Result.Callback<List<PlaceDto>> callback) {
        executors.diskIO().execute(() -> {
            String catalogCity = DemoCatalog.city(cityId) == null
                    ? database.cityDao().nameByIdSync(cityId) : cityId;
            List<PlaceDto> places = OfflineData.search(catalogCity, query);
            if (!query.isEmpty() && DemoCatalog.city(cityId) == null) {
                try {
                    List<PlaceDto> remote = remoteDataSource.searchPlacesSync(
                            cityId, query, PLACE_SEARCH_LIMIT);
                    for (PlaceDto place : remote) {
                        String name = DemoCatalog.nameKey(place.getName());
                        if (places.stream().noneMatch(sample ->
                                DemoCatalog.nameKey(sample.getName()).equals(name))) {
                            places.add(place);
                        }
                    }
                } catch (IOException | RuntimeException e) {
                    Log.w(TAG, "Supabase search unavailable, using sample places: " + e.getMessage());
                }
            }
            deliver(callback, Result.success(places));
        });
    }

    @Override
    public void updateItineraryItem(String tripId, String itemId, int oldDay, int oldPosition,
                                    int newDay, String time, Integer durationMin, boolean booked,
                                    Integer bufferMin, String transportMode,
                                    Result.Callback<Void> callback) {
        executors.diskIO().execute(() -> {
            try {
                int position = newDay == oldDay
                        ? oldPosition
                        : database.itineraryItemDao().nextPositionSync(tripId, newDay);
                database.itineraryItemDao().updateDetailsWithRouting(itemId, newDay, time,
                        durationMin, booked, position, bufferMin, transportMode);
                notifyChanged(tripId);
                deliver(callback, Result.success(null));
            } catch (RuntimeException e) {
                deliver(callback, Result.error("Could not update stop: " + e.getMessage()));
            }
        });
    }

    @Override
    public void updateLegSettings(String itemId, Integer bufferMin, String modeOrNull,
                                  Result.Callback<Void> callback) {
        runVoid("Could not save leg: ", callback, () -> {
            database.itineraryItemDao().updateLegSettings(itemId, bufferMin, modeOrNull);
        }, () -> tripsOf(Collections.singleton(itemId)));
    }

    @Override
    public void updateBuffer(String itemId, Integer bufferMin, Result.Callback<Void> callback) {
        runVoid("Could not save buffer: ", callback, () -> {
            database.itineraryItemDao().updateBuffer(itemId, bufferMin);
        }, () -> tripsOf(Collections.singleton(itemId)));
    }

    @Override
    public void updateTransportMode(String itemId, String modeOrNull,
                                    Result.Callback<Void> callback) {
        runVoid("Could not save travel mode: ", callback, () -> {
            database.itineraryItemDao().updateTransportMode(itemId, modeOrNull);
        }, () -> tripsOf(Collections.singleton(itemId)));
    }

    @Override
    public void adjustPin(String itemId, String cityId, String name, double lat, double lng,
                          Result.Callback<Void> callback) {
        if (!StopFormRules.isPinValid(lat, lng)) {
            deliver(callback, Result.error("Latitude must be -90 to 90 and longitude -180 to 180"));
            return;
        }
        runVoid("Could not save pin: ", callback, () -> {
            database.placeDao().pinItem(itemId, PIN_PREFIX + itemId, cityId, name, lat, lng);
        }, () -> tripsOf(Collections.singleton(itemId)));
    }

    @Override
    public void updateItineraryItemWithPin(String tripId, String itemId, int oldDay,
                                           int oldPosition, int newDay, String time,
                                           Integer durationMin, boolean booked, Integer bufferMin,
                                           String transportMode, String pinName, double pinLat,
                                           double pinLng, Result.Callback<Void> callback) {
        if (!StopFormRules.isPinValid(pinLat, pinLng)) {
            deliver(callback, Result.error("Latitude must be -90 to 90 and longitude -180 to 180"));
            return;
        }
        runVoid("Could not update stop: ", callback, () -> database.runInTransaction(() -> {
            database.placeDao().pinItem(itemId, PIN_PREFIX + itemId, null, pinName, pinLat, pinLng);
            int position = newDay == oldDay
                    ? oldPosition
                    : database.itineraryItemDao().nextPositionSync(tripId, newDay);
            database.itineraryItemDao().updateDetailsWithRouting(itemId, newDay, time,
                    durationMin, booked, position, bufferMin, transportMode);
        }), () -> Collections.singleton(tripId));
    }

    @Override
    public void applyMoves(List<TripSnapshots.ItemMove> moves, Result.Callback<Void> callback) {
        runVoid("Could not move stops: ", callback, () -> {
            database.itineraryItemDao().applyMoves(moves);
        }, () -> {
            List<String> ids = new ArrayList<>();
            for (TripSnapshots.ItemMove move : moves) {
                ids.add(move.id);
            }
            return tripsOf(ids);
        });
    }

    @Override
    public void applyItemOrders(List<List<String>> orderedItemIdsPerDay,
                                Result.Callback<Void> callback) {
        runVoid("Could not reorder stops: ", callback, () -> {
            database.itineraryItemDao().applyOrders(orderedItemIdsPerDay);
        }, () -> {
            List<String> ids = new ArrayList<>();
            for (List<String> day : orderedItemIdsPerDay) {
                ids.addAll(day);
            }
            return tripsOf(ids);
        });
    }

    /**
     * Runs a disk write off the main thread and reports success or a short error. Only the
     * {@code write} decides that: once it returned, the trips it changed are resolved and announced
     * inside a guard, so a failing lookup or listener cannot turn a landed write into an error.
     */
    private void runVoid(String errorPrefix, Result.Callback<Void> callback, Runnable write,
                         Supplier<? extends Collection<String>> affectedTrips) {
        executors.diskIO().execute(() -> {
            try {
                write.run();
            } catch (RuntimeException e) {
                deliver(callback, Result.error(errorPrefix + e.getMessage()));
                return;
            }
            notifyChanged(affectedTrips);
            deliver(callback, Result.success(null));
        });
    }

    @Override
    public void deleteItineraryItem(String itemId, Result.Callback<Void> callback) {
        executors.diskIO().execute(() -> {
            try {
                String tripId = database.itineraryItemDao().tripIdForItem(itemId);
                database.itineraryItemDao().deleteById(itemId);
                notifyChanged(tripId);
                deliver(callback, Result.success(null));
            } catch (RuntimeException e) {
                deliver(callback, Result.error("Could not delete stop: " + e.getMessage()));
            }
        });
    }

    private <T> void deliver(Result.Callback<T> callback, Result<T> result) {
        executors.mainThread().execute(() -> callback.onResult(result));
    }
}
