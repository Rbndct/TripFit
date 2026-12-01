package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.prototype.InMemoryKeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;

import org.junit.After;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Threaded checks of the compare-before-clear rule. Ordering is forced with latches (no sleeps);
 * every wait has a timeout so a regression fails instead of hanging.
 */
public class EncryptedPrefsSessionStoreConcurrencyTest {

    private static final long TIMEOUT_SEC = 10;
    private static final String KEY = EncryptedPrefsSessionStore.KEY_SESSION;

    /** XOR cipher; ciphertext is only ever produced by it, so "corrupt!" is undecodable hex. */
    private static final class XorCipher implements SessionCipher {
        @Override
        public byte[] encrypt(byte[] plain) {
            return xor(plain);
        }

        @Override
        public byte[] decrypt(byte[] data) {
            return xor(data);
        }

        private static byte[] xor(byte[] in) {
            byte[] out = new byte[in.length];
            for (int i = 0; i < in.length; i++) out[i] = (byte) (in[i] ^ 0x5A);
            return out;
        }
    }

    /** After the first read it announces itself, then parks until released. */
    private static final class GatedStorage implements KeyValueStorage {
        final InMemoryKeyValueStorage inner = new InMemoryKeyValueStorage();
        final CountDownLatch readDone = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        private boolean gated = true;

        @Nullable
        @Override
        public String getString(String key) {
            String value = inner.getString(key);
            boolean gate;
            synchronized (this) {
                gate = gated;
                gated = false;
            }
            if (gate) {
                readDone.countDown();
                await(release);
            }
            return value;
        }

        @Override
        public void putString(String key, String value) {
            inner.putString(key, value);
        }

        @Override
        public boolean putStringSync(String key, String value) {
            return inner.putStringSync(key, value);
        }

        @Override
        public boolean removeSync(String key) {
            return inner.removeSync(key);
        }
    }

    private final ExecutorService pool = Executors.newFixedThreadPool(2);

    @After
    public void tearDown() {
        pool.shutdownNow();
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue("latch timed out", latch.await(TIMEOUT_SEC, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    private static Session session(String suffix) {
        return new Session("acc-" + suffix, "ref-" + suffix, 12345L, "u-" + suffix, "e@x.y");
    }

    @Test
    public void corruptReadOnOneThread_saveFromAnotherStoreInstance_newerSessionSurvives()
            throws Exception {
        GatedStorage storage = new GatedStorage();
        storage.inner.putString(KEY, "corrupt!");
        SessionCipher cipher = new XorCipher();
        EncryptedPrefsSessionStore reader = new EncryptedPrefsSessionStore(storage, cipher);
        EncryptedPrefsSessionStore writer = new EncryptedPrefsSessionStore(storage, cipher);

        Future<Session> read = pool.submit(reader::get);
        await(storage.readDone);                       // reader holds the stale corrupt value
        pool.submit(() -> writer.save(session("new"))).get(TIMEOUT_SEC, TimeUnit.SECONDS);
        storage.release.countDown();                   // reader now decides whether to clear

        assertNull(read.get(TIMEOUT_SEC, TimeUnit.SECONDS));
        // Assert on STORAGE, not on writer.get(): the writer caches its own save, so it would
        // keep answering "acc-new" even after an unconditional clear wiped the disk.
        assertNotNull("newer session was wiped from storage by a stale corrupt read",
                storage.inner.getString(KEY));
        Session survivor = new EncryptedPrefsSessionStore(storage.inner, cipher).get();
        assertNotNull("a fresh store instance finds no session on disk", survivor);
        assertEquals("acc-new", survivor.accessToken);
    }

    @Test
    public void corruptReadOnOneThread_saveOnSameStore_endsWithNewSession() throws Exception {
        GatedStorage storage = new GatedStorage();
        storage.inner.putString(KEY, "corrupt!");
        EncryptedPrefsSessionStore store = new EncryptedPrefsSessionStore(storage, new XorCipher());
        CountDownLatch writerStarted = new CountDownLatch(1);

        Future<Session> read = pool.submit(store::get);
        await(storage.readDone);
        Future<?> write = pool.submit(() -> {
            writerStarted.countDown();
            store.save(session("new"));                // serialised behind get() by the store lock
        });
        await(writerStarted);
        storage.release.countDown();

        assertNull(read.get(TIMEOUT_SEC, TimeUnit.SECONDS));
        write.get(TIMEOUT_SEC, TimeUnit.SECONDS);
        // Storage truth, not the store's own cache.
        assertNotNull("the saved session is missing from storage", storage.inner.getString(KEY));
        Session survivor = new EncryptedPrefsSessionStore(storage.inner, new XorCipher()).get();
        assertNotNull("a fresh store instance finds no session on disk", survivor);
        assertEquals("acc-new", survivor.accessToken);
    }
}
