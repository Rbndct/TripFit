package com.itismob.s01.group01.tripfit.prototype;

import com.itismob.s01.group01.tripfit.auth.PrefsSampleUserStore;
import com.itismob.s01.group01.tripfit.auth.SessionEvents;
import com.itismob.s01.group01.tripfit.backup.BackupLog;

import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * Resets the shared sample trip whenever the signed-in user is not the one it was last reset for.
 * The sign-out hook covers a deliberate sign-out, but a session that dies (dead refresh token) runs
 * no hooks, so user A's edits to the sample would show to user B who signs in next. Register it with
 * {@code SessionEvents.registerEstablished} and call {@link #resetIfUserChanged()} once at launch.
 *
 * <p>The marker ({@link PrefsSampleUserStore}) is written only after a successful reset, so a
 * failure (store, Room, or the marker write itself) leaves it unchanged and the next established
 * event or launch retries; the reset is idempotent. Runs on the injected single-thread executor
 * (the session lookup and Room work are blocking); faults go to the {@link BackupLog} by class name.
 *
 * <p>A device with no marker yet (first sign-in, or an upgrade) is reset too: the sample is
 * disposable and "whose edits are these" is unknowable, so the safe answer is a fresh sample.
 */
public final class SampleTripUserSwitch implements SessionEvents.EstablishedListener {

    private static final String TAG = "SampleTripUserSwitch";

    private final Supplier<String> currentUserId;
    private final SampleTripReset reset;
    private final PrefsSampleUserStore store;
    private final Executor executor;
    private final BackupLog log;

    public SampleTripUserSwitch(Supplier<String> currentUserId, SampleTripReset reset,
                                PrefsSampleUserStore store, Executor executor, BackupLog log) {
        this.currentUserId = currentUserId;
        this.reset = reset;
        this.store = store;
        this.executor = executor;
        this.log = log == null ? BackupLog.NONE : log;
    }

    @Override
    public void onSessionEstablished() {
        resetIfUserChanged();
    }

    /** Also called at launch, so a failed attempt (or an upgrade) is retried without a new sign-in. */
    public void resetIfUserChanged() {
        executor.execute(this::resetOnce);
    }

    private synchronized void resetOnce() {
        try {
            String userId = currentUserId.get();
            if (userId == null || userId.equals(store.lastSampleUser())) {
                return;
            }
            reset.reset(); // throws: the marker below must not move on a failed reset
            store.markSampleUser(userId);
        } catch (RuntimeException e) {
            log.warn(TAG, e);
        }
    }
}
