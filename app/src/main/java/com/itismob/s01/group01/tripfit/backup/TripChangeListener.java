package com.itismob.s01.group01.tripfit.backup;

/**
 * Told when something a trip backup would contain was changed locally. Called on whatever thread
 * made the change (the main thread for the prototype store, diskIO for Room writes), sometimes
 * while the store's lock is held, so implementations must return quickly and never block on disk.
 * Arguments are ids only: never trip contents.
 */
public interface TripChangeListener {

    /** A trip's own data changed (Room itinerary row or a per-trip document field). */
    void onTripChanged(String tripId);

    /** Per-item details changed. They are keyed by item id, so the owner trip must be resolved. */
    void onItemDetailsChanged(String itemId);
}
