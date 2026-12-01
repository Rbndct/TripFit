package com.itismob.s01.group01.tripfit.backup;

import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;

import java.util.UUID;

/** Decides which trips may be uploaded: real user trips only, never the bundled sample. */
public final class BackupEligibility {

    private BackupEligibility() { }

    /** True when the id is a canonical lowercase UUID string and is not the sample trip's id. */
    public static boolean isEligible(String tripId) {
        if (tripId == null || SampleTripSeed.SEED_TRIP_ID.equals(tripId)) {
            return false;
        }
        return isCanonicalUuid(tripId);
    }

    private static boolean isCanonicalUuid(String value) {
        try {
            return value.equals(UUID.fromString(value).toString());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
