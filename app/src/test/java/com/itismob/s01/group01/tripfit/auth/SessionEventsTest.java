package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class SessionEventsTest {

    @Test
    public void notifiesAllRegisteredListeners() {
        SessionEvents events = new SessionEvents();
        AtomicInteger a = new AtomicInteger();
        AtomicInteger b = new AtomicInteger();
        events.register(a::incrementAndGet);
        events.register(b::incrementAndGet);

        events.notifySessionInvalidated();

        assertEquals(1, a.get());
        assertEquals(1, b.get());
    }

    @Test
    public void listenerException_doesNotBreakOthers() {
        SessionEvents events = new SessionEvents();
        AtomicInteger after = new AtomicInteger();
        events.register(() -> {
            throw new IllegalStateException("boom");
        });
        events.register(after::incrementAndGet);

        events.notifySessionInvalidated();

        assertEquals(1, after.get());
    }

    @Test
    public void unregister_stopsNotifications() {
        SessionEvents events = new SessionEvents();
        AtomicInteger count = new AtomicInteger();
        SessionEvents.Listener listener = count::incrementAndGet;
        events.register(listener);
        events.unregister(listener);

        events.notifySessionInvalidated();

        assertEquals(0, count.get());
    }

    @Test
    public void registerSameListenerTwice_notifiesOnce() {
        SessionEvents events = new SessionEvents();
        AtomicInteger count = new AtomicInteger();
        SessionEvents.Listener listener = count::incrementAndGet;
        events.register(listener);
        events.register(listener);

        events.notifySessionInvalidated();

        assertEquals(1, count.get());
    }

    @Test
    public void listenerMayUnregisterItselfWhileBeingNotified() {
        SessionEvents events = new SessionEvents();
        AtomicInteger count = new AtomicInteger();
        SessionEvents.Listener[] self = new SessionEvents.Listener[1];
        self[0] = () -> {
            count.incrementAndGet();
            events.unregister(self[0]);
        };
        events.register(self[0]);

        events.notifySessionInvalidated();
        events.notifySessionInvalidated();

        assertEquals(1, count.get());
    }

    @Test(timeout = 20_000)
    public void concurrentRegisterAndNotify_isSafe() throws Exception {
        SessionEvents events = new SessionEvents();
        AtomicInteger count = new AtomicInteger();
        CountDownLatch done = new CountDownLatch(8);
        for (int i = 0; i < 8; i++) {
            new Thread(() -> {
                for (int j = 0; j < 200; j++) {
                    SessionEvents.Listener l = count::incrementAndGet;
                    events.register(l);
                    events.notifySessionInvalidated();
                    events.unregister(l);
                }
                done.countDown();
            }).start();
        }
        done.await(15, TimeUnit.SECONDS);
        assertEquals(0, done.getCount());
    }

    @Test
    public void noListeners_isANoOp() {
        new SessionEvents().notifySessionInvalidated();
    }

    @Test
    public void establishedListeners_areNotifiedAndIndependentOfInvalidatedListeners() {
        SessionEvents events = new SessionEvents();
        AtomicInteger established = new AtomicInteger();
        AtomicInteger invalidated = new AtomicInteger();
        events.registerEstablished(established::incrementAndGet);
        events.register(invalidated::incrementAndGet);

        events.notifySessionEstablished();

        assertEquals(1, established.get());
        assertEquals(0, invalidated.get());
        events.notifySessionInvalidated();
        assertEquals(1, established.get());
        assertEquals(1, invalidated.get());
    }

    @Test
    public void establishedListenerException_doesNotBreakOthers() {
        SessionEvents events = new SessionEvents();
        AtomicInteger after = new AtomicInteger();
        events.registerEstablished(() -> {
            throw new IllegalStateException("boom");
        });
        events.registerEstablished(after::incrementAndGet);

        events.notifySessionEstablished();

        assertEquals(1, after.get());
    }

    @Test
    public void unregisterEstablished_stopsNotifications() {
        SessionEvents events = new SessionEvents();
        AtomicInteger count = new AtomicInteger();
        SessionEvents.EstablishedListener listener = count::incrementAndGet;
        events.registerEstablished(listener);
        events.registerEstablished(listener); // duplicate registration has no effect
        events.notifySessionEstablished();
        events.unregisterEstablished(listener);
        events.notifySessionEstablished();

        assertEquals(1, count.get());
    }
}
