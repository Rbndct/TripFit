package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * The signed-in user's id, cached in memory, so reading it never touches the Keystore, the prefs
 * file or the Application monitor. Local trip reads and {@code createTrip} run on the shared disk
 * executor and ask here; the encrypted session store stays on the dedicated auth executor.
 *
 * <p><b>Life cycle.</b> Unknown at process start; filled once from the session store on the auth
 * executor ({@link #fillIfUnknown}); then kept current by the same code that changes the session:
 * set on "session established", cleared at the start of a sign-out and on a dead session.
 * "Signed out" and "unknown" are different states, but both read as {@code null}: an unknown user
 * must never widen what is visible (fail closed).
 *
 * <p><b>Launch ordering.</b> {@link #get()} on an unknown state waits, bounded, for the launch fill
 * (a Keystore read, usually well under a second) so a screen restored straight after a process
 * start does not query as "signed out" and flash only the sample trip. If the fill is still missing
 * when the wait ends (or failed), it answers null and asks the {@code resolver} to try again, so a
 * later read finds the user. The wait only ever happens in that unknown window, on a background
 * thread, never on the main thread.
 */
public final class CurrentUser {

    /** Longer than any realistic first Keystore read, short enough to never look hung. */
    public static final long DEFAULT_WAIT_MS = 3_000;

    private final Runnable resolver;
    private final long waitMs;
    private final CountDownLatch known = new CountDownLatch(1);
    private volatile String userId;

    /**
     * @param resolver asked (any thread, must not block) to fill the holder again; normally
     *                 schedules {@link #fillIfUnknown} on the auth executor
     */
    public CurrentUser(Runnable resolver, long waitMs) {
        this.resolver = resolver;
        this.waitMs = waitMs;
    }

    /** The user id, or null when signed out or not yet known. Background threads only. */
    @Nullable
    public String get() {
        if (known.getCount() != 0) {
            awaitKnown();
        }
        return known.getCount() == 0 ? userId : null;
    }

    public boolean isKnown() {
        return known.getCount() == 0;
    }

    /** Records the user (null: signed out). Any thread. */
    public void set(@Nullable String userIdOrNull) {
        userId = userIdOrNull;
        known.countDown();
    }

    /**
     * Fills from {@code source} (a blocking session lookup, so auth executor only) unless an event
     * already set the user, which is newer than this read. A failing lookup propagates and leaves
     * it unknown (the caller reports it); reads then fail closed.
     */
    public synchronized void fillIfUnknown(Supplier<String> source) {
        if (isKnown()) {
            return;
        }
        String fresh = source.get();
        if (!isKnown()) {
            set(fresh);
        }
    }

    private void awaitKnown() {
        try {
            if (known.await(waitMs, TimeUnit.MILLISECONDS)) {
                return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        resolver.run();
    }
}
