package com.itismob.s01.group01.tripfit.auth;

import com.itismob.s01.group01.tripfit.backup.BackupLog;

import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * Hands the trips made before any sign-in to the first account that signs in on this device, once
 * (ADR-001: "guest or sample trips ... are claimed after the first sign-in"). Register it with
 * {@code SessionEvents.registerEstablished}.
 *
 * <ul>
 *   <li><b>Once per device.</b> After a successful claim a persisted flag records who claimed. From
 *       then on every sign-in is a no-op: the same user signing in again, and any other account,
 *       which therefore inherits nothing.</li>
 *   <li><b>Flag only after success.</b> It is written after the claim call returned. If the claim
 *       throws, or the flag write fails, nothing says "done" and the next sign-in tries again. That
 *       retry is safe because the claim only touches still-unowned trips, so repeating it changes
 *       nothing already claimed.</li>
 *   <li><b>Off the main thread.</b> The session event arrives on the auth network thread and the
 *       claim hits Room and prefs, so the work runs on the injected executor, which should be a
 *       single thread (it serialises claims; the method is also synchronized).</li>
 * </ul>
 *
 * <p>Faults are reported to the {@link BackupLog} (class name only, never a message or trip data).
 * Follow-up for S8d: claimed trips are not queued for backup here; the sign-in reconcile must pick
 * them up.
 */
public final class GuestClaimer implements SessionEvents.EstablishedListener {

    private static final String TAG = "GuestClaimer";

    /** The data operation: give every unowned trip except the sample to {@code userId}. */
    public interface TripClaims {
        void claimGuestTrips(String userId);
    }

    private final Supplier<String> currentUserId;
    private final TripClaims claims;
    private final PrefsGuestClaimStore store;
    private final Executor executor;
    private final BackupLog log;

    /**
     * @param currentUserId signed-in user id or null; may read the Keystore, so it only runs on
     *                      {@code executor}
     */
    public GuestClaimer(Supplier<String> currentUserId, TripClaims claims,
                        PrefsGuestClaimStore store, Executor executor, BackupLog log) {
        this.currentUserId = currentUserId;
        this.claims = claims;
        this.store = store;
        this.executor = executor;
        this.log = log == null ? BackupLog.NONE : log;
    }

    @Override
    public void onSessionEstablished() {
        claimIfSignedIn();
    }

    /**
     * Same work, also called once at launch: an install that upgraded with a session already stored
     * never sees a "session established" event, so without this its guest trips would stay hidden
     * until it signed out and in. A no-op when signed out or when the claim already happened.
     */
    public void claimIfSignedIn() {
        executor.execute(this::claimOnce);
    }

    private synchronized void claimOnce() {
        try {
            if (store.isClaimed()) {
                return;
            }
            String userId = currentUserId.get();
            if (userId == null) {
                return;
            }
            claims.claimGuestTrips(userId);
            store.markClaimed(userId);
        } catch (RuntimeException e) {
            log.warn(TAG, e); // flag stays unset: the next sign-in retries
        }
    }
}
