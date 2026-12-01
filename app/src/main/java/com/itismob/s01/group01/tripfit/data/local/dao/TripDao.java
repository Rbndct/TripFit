package com.itismob.s01.group01.tripfit.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;

import java.util.List;

@Dao
public interface TripDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insert(TripEntity trip);

    /**
     * Every trip the given owner may see, newest first: their own trips plus the shared sample trip
     * ({@code sampleId}), which has no owner. Guest trips (null owner, not the sample) are hidden
     * until {@link #claimGuestTrips} gives them to the first account that signs in. A null
     * {@code userId} matches no owner, so a signed-out reader sees only the sample.
     *
     * <p>Newest first: trips have no creation timestamp, so insertion order (rowid) stands in; that
     * only holds while trips are never REPLACE-inserted (a REPLACE assigns a new rowid).
     *
     * <p>Trips of a user who signed out stay on disk, hidden: they are not deleted, so signing back
     * in shows them again (ADR-001, "Account scoping").
     */
    @Query("SELECT * FROM trips WHERE userId = :userId OR id = :sampleId ORDER BY rowid DESC")
    LiveData<List<TripEntity>> observeTripsForOwner(String userId, String sampleId);

    /** Same rows as {@link #observeTripsForOwner}, read once. */
    @Query("SELECT * FROM trips WHERE userId = :userId OR id = :sampleId ORDER BY rowid DESC")
    List<TripEntity> tripsForOwner(String userId, String sampleId);

    /** One trip, only if the owner may see it (see {@link #observeTripsForOwner}); null otherwise. */
    @Query("SELECT * FROM trips WHERE id = :tripId AND (userId = :userId OR id = :sampleId)")
    LiveData<TripEntity> observeByIdForOwner(String tripId, String userId, String sampleId);

    /** The trip's owner id, or null for a guest trip, the sample trip or an unknown trip. */
    @Query("SELECT userId FROM trips WHERE id = :tripId")
    String ownerOf(String tripId);

    /** The trip row, read once; null for an unknown trip. */
    @Query("SELECT * FROM trips WHERE id = :tripId")
    TripEntity byIdSync(String tripId);

    /** Ids of the trips whose recorded owner is {@code userId} (never the sample or guest trips). */
    @Query("SELECT id FROM trips WHERE userId = :userId")
    List<String> tripIdsOwnedBy(String userId);

    /**
     * Gives every unowned trip except the sample to {@code userId}, in one statement (atomic).
     * Touches only rows still unowned, so repeating it, or running it for a later account, changes
     * nothing that was already claimed. Returns the number of trips claimed.
     */
    @Query("UPDATE trips SET userId = :userId WHERE userId IS NULL AND id != :sampleId")
    int claimGuestTrips(String userId, String sampleId);

    @Query("SELECT COUNT(*) FROM trips")
    int countSync();

    @Query("SELECT COUNT(*) FROM trips WHERE id = :tripId")
    int countByIdSync(String tripId);

    /** Renames a trip in place. Never edit a trip through {@link #insert}: REPLACE deletes its stops. */
    @Query("UPDATE trips SET name = :name WHERE id = :tripId")
    void updateName(String tripId, String name);
}
