package com.itismob.s01.group01.tripfit.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;

import com.itismob.s01.group01.tripfit.data.local.ItineraryItemWithPlace;
import com.itismob.s01.group01.tripfit.data.local.TripItemCount;
import com.itismob.s01.group01.tripfit.data.local.entity.ItineraryItemEntity;
import com.itismob.s01.group01.tripfit.prototype.TripSnapshots;

import java.util.List;

@Dao
public interface ItineraryItemDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insert(ItineraryItemEntity item);

    @Query("SELECT * FROM itinerary_items WHERE tripId = :tripId ORDER BY day, position")
    LiveData<List<ItineraryItemEntity>> observeByTripId(String tripId);

    /**
     * Stop and day counts per trip, only for the trips the owner may see: their own plus the shared
     * sample ({@code sampleId}), the same rule as {@code TripDao.observeTripsForOwner}. A null
     * {@code userId} matches no owner, so a signed-out reader gets only the sample's counts.
     */
    @Query("SELECT i.tripId AS tripId, COUNT(DISTINCT i.day) AS dayCount, COUNT(*) AS stopCount "
            + "FROM itinerary_items i JOIN trips t ON t.id = i.tripId "
            + "WHERE t.userId = :userId OR t.id = :sampleId GROUP BY i.tripId")
    LiveData<List<TripItemCount>> observeItemCountsForOwner(String userId, String sampleId);

    @Query("SELECT i.*, p.name AS placeName, p.lat AS placeLat, p.lng AS placeLng, "
            + "p.address AS placeAddress "
            + "FROM itinerary_items i LEFT JOIN places p ON p.id = i.placeId "
            + "WHERE i.tripId = :tripId ORDER BY i.day, i.position")
    LiveData<List<ItineraryItemWithPlace>> observeByTripIdWithPlace(String tripId);

    @Query("SELECT i.*, p.name AS placeName, p.lat AS placeLat, p.lng AS placeLng, "
            + "p.address AS placeAddress "
            + "FROM itinerary_items i LEFT JOIN places p ON p.id = i.placeId "
            + "WHERE i.tripId = :tripId ORDER BY i.day, i.position")
    List<ItineraryItemWithPlace> listWithPlaceSync(String tripId);

    @Insert
    void insertNew(ItineraryItemEntity item);

    @Query("UPDATE itinerary_items SET placeId = :placeId, customName = NULL, "
            + "durationMin = :durationMin WHERE tripId = :tripId AND id = :id AND isBooked = 0")
    int replaceFlexiblePlace(String tripId, String id, String placeId, int durationMin);


    @Query("SELECT i.*, p.name AS placeName, p.lat AS placeLat, p.lng AS placeLng, "
            + "p.address AS placeAddress "
            + "FROM itinerary_items i LEFT JOIN places p ON p.id = i.placeId "
            + "WHERE i.id = :id")
    LiveData<ItineraryItemWithPlace> observeByIdWithPlace(String id);

    @Query("SELECT COALESCE(MAX(day), 0) FROM itinerary_items WHERE tripId = :tripId")
    int maxDaySync(String tripId);

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM itinerary_items WHERE tripId = :tripId AND day = :day")
    int nextPositionSync(String tripId, int day);

    /** Updates the stop's day, time, stay, booked flag and position with its routing fields in one UPDATE. */
    @Query("UPDATE itinerary_items SET day = :day, time = :time, durationMin = :durationMin, "
            + "isBooked = :booked, position = :position, bufferMin = :bufferMin, "
            + "transportMode = :transportMode WHERE id = :id")
    void updateDetailsWithRouting(String id, int day, String time, Integer durationMin,
                                  boolean booked, int position, Integer bufferMin,
                                  String transportMode);

    /** Writes the incoming leg's buffer and mode together (mode null = Suggested). */
    @Query("UPDATE itinerary_items SET bufferMin = :bufferMin, transportMode = :modeOrNull "
            + "WHERE id = :id")
    void updateLegSettings(String id, Integer bufferMin, String modeOrNull);

    @Query("UPDATE itinerary_items SET bufferMin = :bufferMin WHERE id = :id")
    void updateBuffer(String id, Integer bufferMin);

    /** {@code modeOrNull} is a TravelMode name; null means Suggested. */
    @Query("UPDATE itinerary_items SET transportMode = :modeOrNull WHERE id = :id")
    void updateTransportMode(String id, String modeOrNull);

    @Query("UPDATE itinerary_items SET placeId = :placeId WHERE id = :id")
    void updatePlace(String id, String placeId);

    @Query("UPDATE itinerary_items SET day = :day, position = :position WHERE id = :id")
    void updateDayAndPosition(String id, int day, int position);

    @Transaction
    default void applyMoves(List<TripSnapshots.ItemMove> moves) {
        for (TripSnapshots.ItemMove move : moves) {
            updateDayAndPosition(move.id, move.day, move.position);
        }
    }

    @Transaction
    default void applyOrders(List<List<String>> orders) {
        for (List<String> order : orders) {
            for (int i = 0; i < order.size(); i++) {
                updatePosition(order.get(i), i);
            }
        }
    }

    @Query("UPDATE itinerary_items SET position = :position WHERE id = :id")
    void updatePosition(String id, int position);

    @Query("DELETE FROM itinerary_items WHERE id = :id")
    void deleteById(String id);

    /** The trip an item belongs to, or null for an unknown item. */
    @Query("SELECT tripId FROM itinerary_items WHERE id = :itemId")
    String tripIdForItem(String itemId);

    /** The trip's stops as stored, for the backup snapshot (no place join). */
    @Query("SELECT * FROM itinerary_items WHERE tripId = :tripId ORDER BY day, position")
    List<ItineraryItemEntity> itemsForTripSync(String tripId);

    /** Ids of every stop of the trip, in no particular order. */
    @Query("SELECT id FROM itinerary_items WHERE tripId = :tripId")
    List<String> itemIdsSync(String tripId);

    /** Removes every stop of one trip; other trips are untouched. */
    @Query("DELETE FROM itinerary_items WHERE tripId = :tripId")
    int deleteByTripId(String tripId);
}
