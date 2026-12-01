package com.itismob.s01.group01.tripfit.backup;

import androidx.annotation.Nullable;

import java.util.Map;

/**
 * Durable per-trip backup status (state and timestamps only) for the S8e settings UI. Not wired to
 * the upload path yet. Thread-safe, blocking disk work. Mutations throw
 * {@link BackupStorageException} when they did not reach disk.
 */
public interface BackupStatusStore {

    /**
     * Records a state for the trip. {@code PENDING} only queues (it keeps the earlier attempt and
     * success times); every other state is the outcome of an attempt made at {@code nowMillis};
     * {@code BACKED_UP} also sets the last success time.
     */
    void record(String userId, String tripId, TripBackupStatus.State state, long nowMillis);

    /** The trip's status, or null when nothing is recorded. */
    @Nullable
    TripBackupStatus get(String userId, String tripId);

    /** Trip id to status for the user. Never null; an unmodifiable snapshot. */
    Map<String, TripBackupStatus> forUser(String userId);

    /** Forgets one trip (it was deleted). */
    void forget(String userId, String tripId);

    /** Forgets every trip of the user. */
    void clearUser(String userId);

    /** Forgets everyone except the given user. */
    void discardOtherUsers(String currentUserId);
}
