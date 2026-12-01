package com.itismob.s01.group01.tripfit.backup;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.data.local.entity.ItineraryItemEntity;
import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;
import com.itismob.s01.group01.tripfit.prototype.ItemDetails;
import com.itismob.s01.group01.tripfit.prototype.TripDoc;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Production {@link BackupSnapshotSource}: the trip row and stops from Room plus the trip's document
 * and per-stop details from the prototype store. The lookups are injected as functions so the
 * assembly is testable without Room or Android ({@code TripDao::byIdSync},
 * {@code ItineraryItemDao::itemsForTripSync}, {@code PrototypeStore::tripDocCopy},
 * {@code PrototypeStore::itemDetailsFor} in the app).
 */
public final class RoomBackupSnapshotSource implements BackupSnapshotSource {

    /** Reads one trip row, or null. */
    public interface TripLookup {
        @Nullable
        TripEntity byId(String tripId);
    }

    /** Reads a trip's stops. */
    public interface ItemsLookup {
        List<ItineraryItemEntity> itemsOf(String tripId);
    }

    /** Reads a trip's persisted document copy, or null. */
    public interface DocLookup {
        @Nullable
        TripDoc docOf(String tripId);
    }

    /** Reads copies of the details of the given stops. */
    public interface DetailsLookup {
        Map<String, ItemDetails> detailsFor(Collection<String> itemIds);
    }

    private final TripLookup trips;
    private final ItemsLookup items;
    private final DocLookup docs;
    private final DetailsLookup details;

    public RoomBackupSnapshotSource(TripLookup trips, ItemsLookup items, DocLookup docs,
                                    DetailsLookup details) {
        this.trips = trips;
        this.items = items;
        this.docs = docs;
        this.details = details;
    }

    @Override
    public boolean tripExists(String tripId) {
        return trips.byId(tripId) != null;
    }

    @Nullable
    @Override
    public TripSnapshot build(String tripId) {
        TripEntity trip = trips.byId(tripId);
        if (trip == null) {
            return null;
        }
        List<ItineraryItemEntity> stops = items.itemsOf(tripId);
        List<String> ids = new ArrayList<>();
        for (ItineraryItemEntity stop : stops) {
            ids.add(stop.getId());
        }
        return TripSnapshotMapper.map(trip, stops, docs.docOf(tripId), details.detailsFor(ids));
    }
}
