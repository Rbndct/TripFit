package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SessionInvalidationHandlerTest {

    private int navigations;
    private final SessionInvalidationHandler handler =
            new SessionInvalidationHandler(() -> navigations++);

    @Test
    public void singleEvent_navigatesOnce() {
        handler.onSessionInvalidated();
        assertEquals(1, navigations);
    }

    @Test
    public void twoEvents_navigateOnce() {
        handler.onSessionInvalidated();
        handler.onSessionInvalidated();
        assertEquals(1, navigations);
    }

    @Test
    public void afterNewSessionSaved_navigatesAgain() {
        handler.onSessionInvalidated();
        handler.onSessionInvalidated();
        handler.onSessionEstablished();
        handler.onSessionInvalidated();
        handler.onSessionInvalidated();
        assertEquals(2, navigations);
    }

    @Test
    public void establishedWithoutPriorEvent_doesNotNavigate() {
        handler.onSessionEstablished();
        assertEquals(0, navigations);
    }

    @Test
    public void throwingNavigation_doesNotLeakAndStaysDeduped() {
        SessionInvalidationHandler h = new SessionInvalidationHandler(() -> {
            navigations++;
            throw new IllegalStateException("boom");
        });
        h.onSessionInvalidated();
        h.onSessionInvalidated();
        assertEquals(1, navigations);
    }

    @Test
    public void concurrentEvents_navigateOnce() throws Exception {
        Thread[] threads = new Thread[16];
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        for (int i = 0; i < threads.length; i++) {
            threads[i] = new Thread(() -> {
                try {
                    go.await();
                } catch (InterruptedException ignored) {
                    return;
                }
                handler.onSessionInvalidated();
            });
            threads[i].start();
        }
        go.countDown();
        for (Thread t : threads) {
            t.join();
        }
        assertEquals(1, navigations);
    }

    // ---- disarm on sign-out ----

    @Test
    public void signOutThenDeadSessionEvent_doesNotNavigate() {
        handler.disarm();
        handler.onSessionInvalidated();
        assertEquals(0, navigations);
    }

    @Test
    public void signOutThenSignInAgain_aLaterEventNavigates() {
        handler.disarm();
        handler.onSessionInvalidated();
        handler.onSessionEstablished();
        handler.onSessionInvalidated();
        assertEquals(1, navigations);
    }

    @Test
    public void establishedSessionEvent_reArmsViaSessionEvents() {
        SessionEvents events = new SessionEvents();
        events.register(handler);
        events.registerEstablished(handler);
        handler.disarm();
        events.notifySessionInvalidated();
        assertEquals(0, navigations);
        events.notifySessionEstablished();
        events.notifySessionInvalidated();
        assertEquals(1, navigations);
    }

    // ---- pending "session expired" flag (navigation from the background can be blocked) ----

    @Test
    public void noEvent_nothingPending() {
        assertFalse(handler.consumePendingSessionExpired());
    }

    @Test
    public void event_recordsPending_consumedOnce() {
        handler.onSessionInvalidated();
        assertTrue(handler.consumePendingSessionExpired());
        assertFalse(handler.consumePendingSessionExpired());
    }

    @Test
    public void pendingIsRecordedEvenWhenTheNavigationThrows() {
        SessionInvalidationHandler h = new SessionInvalidationHandler(() -> {
            throw new IllegalStateException("start blocked");
        });
        h.onSessionInvalidated();
        assertTrue(h.consumePendingSessionExpired());
    }

    @Test
    public void pendingIsRecordedBeforeTheNavigationRuns() {
        boolean[] pendingDuringNavigation = new boolean[1];
        SessionInvalidationHandler[] self = new SessionInvalidationHandler[1];
        self[0] = new SessionInvalidationHandler(() ->
                pendingDuringNavigation[0] = self[0].peekPendingSessionExpired());
        self[0].onSessionInvalidated();
        assertTrue(pendingDuringNavigation[0]);
    }

    @Test
    public void disarmedEvent_recordsNothing() {
        handler.disarm();
        handler.onSessionInvalidated();
        assertFalse(handler.consumePendingSessionExpired());
    }

    @Test
    public void disarm_clearsAPendingFlag() {
        handler.onSessionInvalidated();
        handler.disarm();
        assertFalse(handler.consumePendingSessionExpired());
    }

    @Test
    public void sessionEstablished_clearsAPendingFlag() {
        handler.onSessionInvalidated();
        handler.onSessionEstablished();
        assertFalse(handler.consumePendingSessionExpired());
    }

    @Test
    public void clearPending_dropsTheFlagWithoutReArming() {
        handler.onSessionInvalidated();
        handler.clearPendingSessionExpired(); // Login is showing: the navigation did happen
        assertFalse(handler.consumePendingSessionExpired());
        handler.onSessionInvalidated();
        assertEquals(1, navigations);
    }
}
