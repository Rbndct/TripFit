package com.itismob.s01.group01.tripfit.backup;

import androidx.annotation.Nullable;

/**
 * The real {@link BackupTrigger.OwnershipCheck}: a trip is the user's only when its recorded owner
 * (the {@code userId} column of the local trip row) equals that user's id. A guest trip (no owner),
 * the sample trip, an unknown trip and another account's trip are all "not owned".
 *
 * <p>This is a queue-time gate. The upload worker (S8d) MUST check ownership again at upload time:
 * between queueing and the upload the user can sign out and another account can sign in.
 *
 * <p>A failing lookup propagates, so {@link BackupTrigger} reports it and queues nothing (deny on
 * fault). The lookup is a Room query, so this only runs on the trigger's background executor.
 */
public final class TripOwnershipCheck implements BackupTrigger.OwnershipCheck {

    /** Reads a trip's owner id; {@code TripDao::ownerOf} in the app. */
    public interface OwnerLookup {
        @Nullable
        String ownerOf(String tripId);
    }

    private final OwnerLookup lookup;

    public TripOwnershipCheck(OwnerLookup lookup) {
        this.lookup = lookup;
    }

    @Override
    public boolean isOwnedBy(String tripId, String userId) {
        if (tripId == null || userId == null) {
            return false;
        }
        return userId.equals(lookup.ownerOf(tripId));
    }
}
