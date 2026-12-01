package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class SignOutCoordinatorTest {

    private final List<String> log = new ArrayList<>();
    private HookedSessionStore store;
    private int logoutCalls;
    private boolean logoutFails;
    private final List<AuthResult<Void>> delivered = new ArrayList<>();
    private int signOutFailedCalls;
    private final SignOutCoordinator.Observer observer = new SignOutCoordinator.Observer() {
        @Override
        public void onSignOutStarted() {
            log.add("started");
        }

        @Override
        public void onSignOutFailed() {
            signOutFailedCalls++;
        }
    };

    @Before
    public void setUp() {
        store = HookedSessionStore.plain();
        store.seed(new Session("a", "r", 1L, "u", "e@x.y"));
    }

    /**
     * Stand-in for AuthRepository.signOut. Normally clears locally and reports success. When
     * {@code logoutFails} it reports failure WITHOUT clearing (the logout path broke), so the
     * coordinator must clear the store itself.
     */
    private void fakeLogout(AuthResult.Callback<Void> cb) {
        logoutCalls++;
        log.add("logout");
        if (logoutFails) {
            cb.onResult(AuthResult.<Void>failure(AuthError.UNKNOWN));
            return;
        }
        store.clear();
        cb.onResult(AuthResult.<Void>success(null));
    }

    private SignOutCoordinator coordinator(SignOutHook... hooks) {
        return coordinatorFor(this::fakeLogout, hooks);
    }

    private SignOutCoordinator coordinatorFor(SignOutCoordinator.Logout logout, SignOutHook... hooks) {
        return new SignOutCoordinator(logout, Arrays.asList(hooks), Runnable::run, Runnable::run,
                () -> store, observer);
    }

    private SignOutHook hook(String name) {
        return () -> log.add(name);
    }

    @Test
    public void clearsSessionEvenWhenLogoutFails() {
        logoutFails = true;
        coordinator(hook("h1")).signOut(delivered::add);
        assertNull(store.get());
        assertEquals(1, delivered.size());
        assertTrue(delivered.get(0).isSuccess());
        assertTrue("hooks run once the local clear succeeded", log.contains("h1"));
        assertEquals(0, signOutFailedCalls);
    }

    @Test
    public void hooksNotRunWhenClearFails() {
        logoutFails = true;
        store.failNextClears(2); // the direct clear and its single retry both fail
        coordinator(hook("h1")).signOut(delivered::add);
        assertEquals(1, delivered.size());
        assertFalse(delivered.get(0).isSuccess());
        assertFalse(log.contains("h1"));
        assertNotNull("the session is still there, and the UI is told so", store.get());
        assertEquals(1, signOutFailedCalls);
    }

    @Test
    public void directClearRetriesOnce() {
        logoutFails = true;
        store.failNextClears(1);
        coordinator().signOut(delivered::add);
        assertNull(store.get());
        assertTrue(delivered.get(0).isSuccess());
        assertEquals(2, store.clearCalls());
    }

    @Test
    public void successfulLogout_doesNotClearTheStoreAgain() {
        coordinator().signOut(delivered::add);
        assertEquals(1, store.clearCalls());
    }

    @Test
    public void logoutThrows_storeCleared_directly_deliversSuccessOnceAndRunsHooks() {
        coordinatorFor(cb -> {
            throw new IllegalStateException("repository could not be built");
        }, hook("h1")).signOut(delivered::add);
        assertNull(store.get());
        assertEquals(1, delivered.size());
        assertTrue(delivered.get(0).isSuccess());
        assertTrue(log.contains("h1"));
    }

    @Test
    public void logoutThrows_andStoreThrows_deliversFailureOnceAndRunsNoHooks() {
        store.failNextClears(2);
        coordinatorFor(cb -> {
            throw new IllegalStateException("repository could not be built");
        }, hook("h1")).signOut(delivered::add);
        assertEquals(1, delivered.size());
        assertFalse(delivered.get(0).isSuccess());
        assertFalse(log.contains("h1"));
        assertEquals(1, signOutFailedCalls);
    }

    @Test
    public void storeSupplierThrows_deliversFailureOnceAndRunsNoHooks() {
        SignOutCoordinator c = new SignOutCoordinator(cb -> {
            throw new IllegalStateException("boom");
        }, Collections.singletonList(hook("h1")), Runnable::run, Runnable::run, () -> {
            throw new IllegalStateException("keystore unavailable");
        }, observer);
        c.signOut(delivered::add);
        assertEquals(1, delivered.size());
        assertFalse(delivered.get(0).isSuccess());
        assertFalse(log.contains("h1"));
    }

    @Test
    public void observerIsToldBeforeLogoutStarts() {
        coordinator().signOut(delivered::add);
        assertEquals(Arrays.asList("started", "logout"), log);
        assertEquals(0, signOutFailedCalls);
    }

    @Test
    public void throwingObserver_doesNotStopSignOut() {
        SignOutCoordinator.Observer bad = new SignOutCoordinator.Observer() {
            @Override
            public void onSignOutStarted() {
                throw new IllegalStateException("observer boom");
            }

            @Override
            public void onSignOutFailed() {
            }
        };
        new SignOutCoordinator(this::fakeLogout, Collections.<SignOutHook>emptyList(), Runnable::run,
                Runnable::run, () -> store, bad).signOut(delivered::add);
        assertNull(store.get());
        assertTrue(delivered.get(0).isSuccess());
    }

    @Test
    public void runsAllHooksInOrder() {
        coordinator(hook("h1"), hook("h2"), hook("h3")).signOut(delivered::add);
        assertEquals(Arrays.asList("started", "logout", "h1", "h2", "h3"), log);
    }

    @Test
    public void hookThrows_stillClearsSessionAndRunsRemainingHooks() {
        SignOutHook bad = () -> {
            throw new IllegalStateException("hook boom");
        };
        coordinator(hook("h1"), bad, hook("h3")).signOut(delivered::add);
        assertNull(store.get());
        assertEquals(Arrays.asList("started", "logout", "h1", "h3"), log);
        assertEquals(1, delivered.size());
    }

    @Test
    public void callsLogoutOnce() {
        coordinator(hook("h1")).signOut(delivered::add);
        assertEquals(1, logoutCalls);
    }

    @Test
    public void callbackDeliveredExactlyOnce() {
        SignOutCoordinator c = coordinatorFor(cb -> {
            cb.onResult(AuthResult.<Void>success(null));
            cb.onResult(AuthResult.<Void>success(null)); // a misbehaving logout
        }, hook("h1"));
        c.signOut(delivered::add);
        assertEquals(1, delivered.size());
        assertEquals(Arrays.asList("started", "h1"), log);
    }

    @Test
    public void localClearFailure_isReportedAsFailure() {
        store.failNextClears(2);
        coordinatorFor(cb -> cb.onResult(AuthResult.<Void>failure(AuthError.UNKNOWN))).signOut(delivered::add);
        assertFalse(delivered.get(0).isSuccess());
    }

    @Test
    public void nullCallback_isAccepted() {
        coordinator(hook("h1")).signOut(null);
        assertEquals(Arrays.asList("started", "logout", "h1"), log);
    }

    @Test
    public void hooksRunOnTheWorkerExecutor_callbackOnTheCallbackExecutor() {
        List<Runnable> worker = new ArrayList<>();
        List<Runnable> callbackQueue = new ArrayList<>();
        SignOutCoordinator c = new SignOutCoordinator(this::fakeLogout,
                Collections.singletonList(hook("h1")), worker::add, callbackQueue::add, () -> store, observer);
        c.signOut(delivered::add);
        assertTrue(log.contains("logout"));
        assertFalse(log.contains("h1"));
        worker.get(0).run();
        assertEquals(Arrays.asList("started", "logout", "h1"), log);
        assertTrue(delivered.isEmpty());
        callbackQueue.get(0).run();
        assertEquals(1, delivered.size());
    }
}
