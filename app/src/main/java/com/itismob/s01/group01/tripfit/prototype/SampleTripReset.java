package com.itismob.s01.group01.tripfit.prototype;

import com.itismob.s01.group01.tripfit.auth.SignOutHook;
import com.itismob.s01.group01.tripfit.backup.BackupLog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Puts the shared sample trip back to its seed state, so one user's edits to it (stops, expenses,
 * journal, votes, members, weather, budget) never reach the next user who signs in on this device.
 * It is a sign-out hook, and {@link SampleTripUserSwitch} also runs it when a session is
 * established for a different user than the last one (a session that died without a sign-out runs
 * no hooks). Only the sample trip is touched; every other trip, and the trips of a user who signed
 * out, stay on disk untouched and hidden by owner scoping (ADR-001, "Account scoping").
 *
 * <p>Runs on the auth executor and calls the Room rows and the store directly, never through
 * {@code TripRepository} callbacks (those complete on diskIO and would deadlock or starve it). It is
 * quiet by construction: the store's quiet paths never tell the backup listener, and the sample
 * trip is never eligible for backup anyway.
 *
 * <p>Order: the in-memory store document first, then the Room transaction (all or nothing), then
 * the store's per-stop details, which need the fresh stops' ids. Every step is safe to repeat, so a
 * failure anywhere leaves a state the next attempt converges from; the failure is reported by class
 * name only. {@link #reset()} throws so a caller can leave its "done" marker unset;
 * {@link #run()} (the hook) never throws.
 */
public final class SampleTripReset implements SignOutHook {

    private static final String TAG = "SampleTripReset";

    /** What the Room part reports back: the replaced stops and the fresh stops' details. */
    public static final class Restored {
        public final List<String> removedItemIds;
        public final Map<String, ItemDetails> newDetails;

        public Restored(List<String> removedItemIds, Map<String, ItemDetails> newDetails) {
            this.removedItemIds = Collections.unmodifiableList(new ArrayList<>(removedItemIds));
            this.newDetails = Collections.unmodifiableMap(new HashMap<>(newDetails));
        }
    }

    /** The sample trip's Room rows. Blocking disk work: call off the main thread. */
    public interface SampleRows {
        /**
         * Replaces the sample trip's stops with the seed stops in one transaction and returns what
         * changed. Throws, having changed nothing, when it could not.
         */
        Restored restoreSeedStops();
    }

    private final PrototypeStore store;
    private final SampleRows rows;
    private final BackupLog log;

    public SampleTripReset(PrototypeStore store, SampleRows rows, BackupLog log) {
        this.store = store;
        this.rows = rows;
        this.log = log == null ? BackupLog.NONE : log;
    }

    /** Sign-out hook: a failure is reported, never thrown. */
    @Override
    public void run() {
        tryReset();
    }

    /** @return true when the sample is back to its seed state; false (reported) when it is not */
    public boolean tryReset() {
        try {
            reset();
            return true;
        } catch (RuntimeException e) {
            log.warn(TAG, e);
            return false;
        }
    }

    /** @throws RuntimeException when any step failed; calling again is safe */
    public void reset() {
        store.resetSampleDocQuietly(SampleTripSeed.SEED_TRIP_ID, SampleTripSeed.meta());
        Restored restored = rows.restoreSeedStops();
        store.replaceItemDetailsQuietly(restored.removedItemIds, restored.newDetails);
    }
}
