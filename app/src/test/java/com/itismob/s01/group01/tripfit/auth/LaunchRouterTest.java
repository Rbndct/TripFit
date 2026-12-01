package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.auth.LaunchRouter.Destination;
import com.itismob.s01.group01.tripfit.prototype.InMemoryKeyValueStorage;

import org.junit.Test;

public class LaunchRouterTest {

    private static final long NOW_SEC = 1_000_000L;

    private static Session session(long expiresAtSec) {
        return new Session("access", "refresh", expiresAtSec, "user-1", "traveler@example.test");
    }

    @Test
    public void withSession_goesHome() {
        InMemorySessionStore store = new InMemorySessionStore();
        store.save(session(NOW_SEC + 3600));
        assertEquals(Destination.HOME, LaunchRouter.route(store));
    }

    @Test
    public void noSession_goesLogin() {
        assertEquals(Destination.LOGIN, LaunchRouter.route(new InMemorySessionStore()));
    }

    @Test
    public void expiredAccessTokenButRefreshPresent_goesHome() {
        InMemorySessionStore store = new InMemorySessionStore();
        Session expired = session(NOW_SEC - 10_000);
        store.save(expired);
        assertEquals(Destination.HOME, LaunchRouter.route(store));
    }

    @Test
    public void corruptStore_goesLogin() {
        InMemoryKeyValueStorage storage = new InMemoryKeyValueStorage();
        storage.putString(EncryptedPrefsSessionStore.KEY_SESSION, "corrupt!");
        SessionStore store = new EncryptedPrefsSessionStore(storage, new SessionCipher() {
            @Override
            public byte[] encrypt(byte[] plain) {
                return plain;
            }

            @Override
            public byte[] decrypt(byte[] data) {
                throw new SessionCipherException("cannot decrypt", null);
            }
        });
        assertEquals(Destination.LOGIN, LaunchRouter.route(store));
    }

    @Test
    public void storeThrows_goesLogin() {
        HookedSessionStore store = HookedSessionStore.plain();
        store.failGet();
        assertEquals(Destination.LOGIN, LaunchRouter.route(store));
    }

    @Test
    public void storeThrowsError_goesLoginToo() {
        SessionStore store = new SessionStore() {
            @Nullable
            @Override
            public Session get() {
                throw new IllegalStateException("boom");
            }

            @Override
            public void save(Session session) {
            }

            @Override
            public void clear() {
            }
        };
        assertEquals(Destination.LOGIN, LaunchRouter.route(store));
    }

    @Test
    public void nullStore_goesLogin() {
        assertEquals(Destination.LOGIN, LaunchRouter.route(null));
    }
}
