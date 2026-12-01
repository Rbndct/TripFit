package com.itismob.s01.group01.tripfit.data;

import com.itismob.s01.group01.tripfit.data.local.TripFitDatabase;
import com.itismob.s01.group01.tripfit.data.local.dao.ItineraryItemDao;
import com.itismob.s01.group01.tripfit.data.local.entity.ItineraryItemEntity;
import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;
import com.itismob.s01.group01.tripfit.prototype.DemoCatalog;
import com.itismob.s01.group01.tripfit.prototype.ItemDetails;
import com.itismob.s01.group01.tripfit.prototype.SampleTripReset;
import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The sample trip's Room rows: inserting the seed stops, and putting them back after a user edited
 * them. Talks to the DAOs directly (blocking), so it is safe from a sign-out hook but must stay off
 * the main thread.
 */
public final class SampleTripRows implements SampleTripReset.SampleRows {

    private static final String SEED = SampleTripSeed.SEED_TRIP_ID;

    private final TripFitDatabase database;

    public SampleTripRows(TripFitDatabase database) {
        this.database = database;
    }

    /**
     * One transaction: drops the sample's stops (and their own pin places), restores the trip name
     * with an UPDATE (a REPLACE would assign a new rowid and move the sample in the trip list) and
     * inserts the seed stops with fresh ids. Never touches the trip's owner (null) or any other trip.
     */
    @Override
    public SampleTripReset.Restored restoreSeedStops() {
        List<String> removed = new ArrayList<>();
        Map<String, ItemDetails> details = new HashMap<>();
        database.runInTransaction(() -> {
            ItineraryItemDao items = database.itineraryItemDao();
            removed.addAll(items.itemIdsSync(SEED));
            items.deleteByTripId(SEED);
            for (String itemId : removed) {
                database.placeDao().deleteById(TripRepositoryImpl.PIN_PREFIX + itemId);
            }
            if (database.tripDao().countByIdSync(SEED) == 0) {
                database.tripDao().insert(new TripEntity(
                        SEED, null, SampleTripSeed.NAME, null, null, null, null));
            } else {
                database.tripDao().updateName(SEED, SampleTripSeed.NAME);
            }
            details.putAll(insertSeedStops(database));
        });
        return new SampleTripReset.Restored(removed, details);
    }

    /** Inserts the seed stops (and caches their places); returns each new item id with its details. */
    static Map<String, ItemDetails> insertSeedStops(TripFitDatabase database) {
        Map<String, ItemDetails> details = new HashMap<>();
        ItineraryItemDao items = database.itineraryItemDao();
        for (SampleTripSeed.Stop stop : SampleTripSeed.STOPS) {
            DemoCatalog.Place place = DemoCatalog.findById(stop.placeId);
            TripRepositoryImpl.cacheCatalogPlace(database, place);
            String id = UUID.randomUUID().toString();
            items.insertNew(new ItineraryItemEntity(id, SEED, place.id, null, stop.day, stop.time,
                    place.minutes, stop.isBooked(), null, null,
                    items.nextPositionSync(SEED, stop.day)));
            details.put(id, place.itemDetails());
        }
        return details;
    }
}
