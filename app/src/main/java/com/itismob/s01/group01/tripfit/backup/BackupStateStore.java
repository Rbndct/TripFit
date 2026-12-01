package com.itismob.s01.group01.tripfit.backup;

import java.util.Collection;
import java.util.Map;
import java.util.Set;

/**
 * Durable, per-user record of which trips changed since their last upload. Each trip has a
 * revision that only ever grows, so an upload can clear its own change without erasing a newer
 * edit made while it was in flight. Implementations are thread-safe and do blocking disk work.
 *
 * <p>Every mutating method throws {@link BackupStorageException} when the change did not reach
 * disk; nothing is then recorded, and callers must not schedule an upload for it.
 *
 * <p><b>Contract for the upload worker (S8d).</b> Read {@link #pending(String)} BEFORE building the
 * snapshot to upload, and clear with {@link #compareAndClear} using the revision read then. Reading
 * the revision after building the snapshot would let an edit made in between carry a higher
 * revision than the uploaded content, and the upload would wrongly clear it.
 */
public interface BackupStateStore {

    /** Marks the trip changed and returns its new revision (greater than every earlier one). */
    long markDirty(String userId, String tripId);

    /**
     * Marks every given trip changed in one atomic write (all or nothing) and returns each trip's
     * new revision. Null ids are skipped; an empty input writes nothing. This is a raw state
     * operation with no consent, eligibility or ownership checks: product code goes through
     * {@link BackupTrigger#markAllEligible}.
     */
    Map<String, Long> markAllDirty(String userId, Collection<String> tripIds);

    /** Snapshot of trip id to latest revision for trips awaiting upload. Never null. */
    Map<String, Long> pending(String userId);

    /** Clears the trip only if its stored revision still equals {@code revision}. */
    boolean compareAndClear(String userId, String tripId, long revision);

    /**
     * Forgets the user's queue. Revisions are kept, so they never repeat after the user signs in
     * again and a stale in-flight upload can never clear a newer edit.
     */
    void clearUser(String userId);

    /**
     * Drops a trip's queue entry and its revision. Only for a trip that is known to be gone for
     * good (deleted); the revision then no longer needs to outlive it.
     */
    void forgetTrip(String userId, String tripId);

    /**
     * Forgets everything (queue and revisions) of everyone except the given user: another account
     * must not keep trip ids on this device. Their in-flight uploads must have been cancelled.
     */
    void discardOtherUsers(String currentUserId);

    /** Ids of users that currently have trips awaiting upload. */
    Set<String> users();
}
