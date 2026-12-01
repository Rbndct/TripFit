package com.itismob.s01.group01.tripfit.backup;

import androidx.annotation.Nullable;

/**
 * Builds a trip's backup snapshot from the CURRENT local state, at upload time (never when the
 * upload is queued). Blocking disk work: background threads only.
 */
public interface BackupSnapshotSource {

    /** Whether the trip still has a local row. */
    boolean tripExists(String tripId);

    /** The snapshot of the trip as it is now, or null when the trip no longer exists locally. */
    @Nullable
    TripSnapshot build(String tripId);
}
