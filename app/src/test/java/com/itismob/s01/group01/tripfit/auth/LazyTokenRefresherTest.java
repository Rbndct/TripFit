package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class LazyTokenRefresherTest {

    @Test
    public void doesNotResolveDelegateUntilUsed_thenDelegates() {
        AtomicInteger resolved = new AtomicInteger();
        Session session = new Session("a", "r", 1L, "u", "e");
        TokenRefresher delegate = new TokenRefresher() {
            @Override
            public Session currentSession() {
                return session;
            }

            @Override
            public AuthResult<Session> refreshBlocking(String stale) {
                return AuthResult.success(session);
            }
        };

        LazyTokenRefresher lazy = new LazyTokenRefresher(() -> {
            resolved.incrementAndGet();
            return delegate;
        });
        assertEquals(0, resolved.get());

        assertSame(session, lazy.currentSession());
        assertSame(session, lazy.refreshBlocking("x").getData());
        assertEquals("the delegate is resolved once and cached", 1, resolved.get());
    }

    @Test
    public void afterAFirstUseRace_theSupplierIsNeverAskedAgain() throws Exception {
        AtomicInteger resolved = new AtomicInteger();
        LazyTokenRefresher lazy = new LazyTokenRefresher(() -> {
            resolved.incrementAndGet();
            return TokenRefresher.SIGNED_OUT;
        });
        int threads = 8;
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        for (int i = 0; i < threads; i++) {
            new Thread(() -> {
                try {
                    start.await();
                    lazy.currentSession();
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            }).start();
        }
        start.countDown();
        assertTrue(done.await(10, TimeUnit.SECONDS));

        // A benign race may resolve a few times at first; once the field is set it is never asked again.
        int afterRace = resolved.get();
        lazy.currentSession();
        lazy.refreshBlocking(null);
        assertEquals(afterRace, resolved.get());
    }
}
