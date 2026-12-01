package com.itismob.s01.group01.tripfit.auth;

/**
 * Cleanup that must happen when the user signs out (reset sample trip, cancel pending backup...).
 * Runs only after the local session was cleared, on the app's dedicated auth executor
 * ({@code TripFitApp.authIo()}), so blocking work is fine. A hook that throws never stops the others.
 *
 * <p>Do not block on {@code TripRepository} callbacks from a hook: they complete on the shared
 * diskIO executor, which Room writes use. Call the DAOs directly instead.
 */
public interface SignOutHook {
    void run();
}
