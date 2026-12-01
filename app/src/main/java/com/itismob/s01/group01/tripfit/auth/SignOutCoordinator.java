package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * Sign-out as one operation. Order of events:
 * <ol>
 *   <li>{@link Observer#onSignOutStarted()} (the app disarms dead-session navigation, so an
 *       in-flight refresh dying after a deliberate sign-out cannot show "session expired");</li>
 *   <li>the injected {@link Logout} (best-effort server revoke, local clear: {@link AuthRepository#signOut});</li>
 *   <li>on the worker: if the logout path reported a failure or threw, the {@link SessionStore} is
 *       cleared directly (retry once), so "the local session is always cleared" holds even when the
 *       repository could not be built;</li>
 *   <li>on the worker: every {@link SignOutHook}, in registration order, ONLY if the local session
 *       is cleared. When it is not, the failure is delivered and no hook runs;</li>
 *   <li>the callback exactly once on the callback executor (main thread in the app).</li>
 * </ol>
 *
 * <p><b>Threading:</b> steps 3 and 4 run on {@code worker}, the app's dedicated auth executor
 * ({@code TripFitApp.authIo()}), not the shared database executor. Hooks must therefore call DAOs
 * directly and never block waiting on a {@code TripRepository} callback: those are delivered through
 * the shared diskIO executor and blocking here on them can deadlock or starve it.
 */
public final class SignOutCoordinator {

    /** The part of {@link AuthRepository} this needs: {@code authRepository::signOut}. */
    public interface Logout {
        void signOut(AuthResult.Callback<Void> callback);
    }

    /** Lets the app react to the sign-out lifecycle. A throwing observer never stops the sign-out. */
    public interface Observer {
        /** Called on the caller's thread before anything else happens. */
        void onSignOutStarted();

        /** The local session could not be cleared: the user is still signed in. */
        void onSignOutFailed();
    }

    /** For callers and tests that need no observation. */
    public static final Observer NO_OBSERVER = new Observer() {
        @Override
        public void onSignOutStarted() {
        }

        @Override
        public void onSignOutFailed() {
        }
    };

    private final Logout logout;
    private final List<SignOutHook> hooks;
    private final Executor worker;
    private final Executor callbackExecutor;
    private final Supplier<SessionStore> store;
    private final Observer observer;

    /**
     * @param store the session store, resolved lazily and only on the worker; it may throw
     *              (Keystore unavailable), which is treated as "could not clear"
     */
    public SignOutCoordinator(Logout logout, List<SignOutHook> hooks, Executor worker,
                              Executor callbackExecutor, Supplier<SessionStore> store,
                              Observer observer) {
        this.logout = logout;
        this.hooks = new ArrayList<>(hooks);
        this.worker = worker;
        this.callbackExecutor = callbackExecutor;
        this.store = store;
        this.observer = observer;
    }

    public void signOut(@Nullable AuthResult.Callback<Void> callback) {
        try {
            observer.onSignOutStarted();
        } catch (RuntimeException ignored) {
            // observation must never block a sign-out
        }
        AtomicBoolean logoutReported = new AtomicBoolean();
        try {
            logout.signOut(result -> {
                if (logoutReported.compareAndSet(false, true)) {
                    finish(result, callback);
                }
            });
        } catch (RuntimeException e) {
            if (logoutReported.compareAndSet(false, true)) {
                finish(AuthResult.<Void>failure(AuthError.UNKNOWN), callback);
            }
        }
    }

    private void finish(AuthResult<Void> logoutResult, @Nullable AuthResult.Callback<Void> callback) {
        worker.execute(() -> {
            boolean cleared = logoutResult.isSuccess() || clearDirectly();
            if (cleared) {
                runHooks();
            } else {
                notifyFailed();
            }
            if (callback != null) {
                AuthResult<Void> result = cleared ? AuthResult.<Void>success(null)
                        : AuthResult.<Void>failure(AuthError.UNKNOWN);
                callbackExecutor.execute(() -> callback.onResult(result));
            }
        });
    }

    /** One retry; true when the store ended up cleared. Never throws. */
    private boolean clearDirectly() {
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                store.get().clear();
                return true;
            } catch (RuntimeException ignored) {
                // retry once, then report
            }
        }
        return false;
    }

    private void notifyFailed() {
        try {
            observer.onSignOutFailed();
        } catch (RuntimeException ignored) {
            // nothing more to do
        }
    }

    private void runHooks() {
        for (SignOutHook hook : hooks) {
            try {
                hook.run();
            } catch (RuntimeException ignored) {
                // one broken hook must not skip the rest; the session is already cleared
            }
        }
    }
}
