package com.itismob.s01.group01.tripfit.backup;

import androidx.annotation.Nullable;

/** Finds the trip an itinerary item belongs to. Does disk work: call off the main thread. */
public interface ItemTripResolver {

    /** The owning trip id, or null when the item is unknown. */
    @Nullable
    String tripIdForItem(String itemId);
}
