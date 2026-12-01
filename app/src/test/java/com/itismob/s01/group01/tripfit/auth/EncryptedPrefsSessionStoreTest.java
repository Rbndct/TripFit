package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.prototype.InMemoryKeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;

import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class EncryptedPrefsSessionStoreTest {

    private static final String KEY = EncryptedPrefsSessionStore.KEY_SESSION;

    /** Reversible, non-identity "cipher" so tests prove the stored text is not plain JSON. */
    private static class FakeCipher implements SessionCipher {
        SessionCipherException failure;
        int decrypts;

        @Override
        public byte[] encrypt(byte[] plain) {
            if (failure != null) throw failure;
            return xor(plain);
        }

        @Override
        public byte[] decrypt(byte[] data) {
            decrypts++;
            if (failure != null) throw failure;
            return xor(data);
        }

        byte[] xor(byte[] in) {
            byte[] out = new byte[in.length];
            for (int i = 0; i < in.length; i++) out[i] = (byte) (in[i] ^ 0x5A);
            return out;
        }
    }

    /** Delegating storage that records write kinds and can run a hook after each read. */
    private static class SpyStorage implements KeyValueStorage {
        final InMemoryKeyValueStorage inner = new InMemoryKeyValueStorage();
        final List<String> calls = new ArrayList<>();
        Runnable afterRead;
        /** When set, the matching write applies and THEN throws (a commit that half-worked). */
        RuntimeException failPutAfterWriting;
        RuntimeException failRemoveAfterRemoving;
        RuntimeException failRemoveWithoutRemoving;
        /** When true, sync writes and removals do nothing and report failure (commit() == false). */
        boolean rejectSyncWrites;

        @Nullable
        @Override
        public String getString(String key) {
            String value = inner.getString(key);
            if (afterRead != null) {
                Runnable hook = afterRead;
                afterRead = null;
                hook.run();
            }
            return value;
        }

        @Override
        public void putString(String key, String value) {
            calls.add("put");
            inner.putString(key, value);
        }

        @Override
        public boolean putStringSync(String key, String value) {
            calls.add("putSync");
            if (rejectSyncWrites) return false;
            boolean ok = inner.putStringSync(key, value);
            if (failPutAfterWriting != null) throw failPutAfterWriting;
            return ok;
        }

        @Override
        public boolean removeSync(String key) {
            calls.add("removeSync");
            if (failRemoveWithoutRemoving != null) throw failRemoveWithoutRemoving;
            if (rejectSyncWrites) return false;
            boolean ok = inner.removeSync(key);
            if (failRemoveAfterRemoving != null) throw failRemoveAfterRemoving;
            return ok;
        }
    }

    private SpyStorage storage;
    private FakeCipher cipher;
    private EncryptedPrefsSessionStore store;

    private static Session session(String suffix) {
        return new Session("acc-" + suffix, "ref-" + suffix, 12345L, "u-" + suffix, "e@x.y");
    }

    @Before
    public void setUp() {
        storage = new SpyStorage();
        cipher = new FakeCipher();
        store = new EncryptedPrefsSessionStore(storage, cipher);
    }

    private String encryptedHex(String json) {
        return Hex.encode(cipher.encrypt(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void saveThenGet_returnsSameSession() {
        store.save(session("1"));
        Session loaded = store.get();
        assertNotNull(loaded);
        assertEquals("acc-1", loaded.accessToken);
        assertEquals("ref-1", loaded.refreshToken);
        assertEquals(12345L, loaded.expiresAtEpochSec);
        assertEquals("u-1", loaded.userId);
        assertEquals("e@x.y", loaded.email);
    }

    @Test
    public void save_overwritesPreviousSession() {
        store.save(session("1"));
        store.save(session("2"));
        assertEquals("acc-2", store.get().accessToken);
    }

    @Test
    public void save_doesNotStorePlaintext() {
        store.save(session("1"));
        String raw = storage.getString(KEY);
        assertNotNull(raw);
        assertFalse(raw.contains("acc-1"));
    }

    @Test
    public void save_persistsSynchronously() {
        store.save(session("1"));
        assertEquals(1, storage.calls.size());
        assertEquals("putSync", storage.calls.get(0));
    }

    @Test
    public void save_whenCipherFails_propagatesAndKeepsPreviousSession() {
        store.save(session("1"));
        cipher.failure = new SessionCipherException("boom");
        try {
            store.save(session("2"));
            fail("expected SessionCipherException");
        } catch (SessionCipherException expected) {
            // documented on SessionStore.save
        }
        cipher.failure = null;
        assertEquals("acc-1", store.get().accessToken);
    }

    @Test
    public void clear_removesSessionKeySynchronously() {
        store.save(session("1"));
        storage.calls.clear();
        store.clear();
        assertNull(store.get());
        assertNull(storage.getString(KEY));
        assertEquals("removeSync", storage.calls.get(0));
    }

    @Test
    public void get_whenNothingStored_returnsNull() {
        assertNull(store.get());
    }

    @Test
    public void get_withBadHex_returnsNullAndClears() {
        storage.inner.putString(KEY, "not-hex-at-all!!");
        assertNull(store.get());
        assertNull(storage.getString(KEY));
    }

    @Test
    public void get_withGarbageThatDecryptsToNonJson_returnsNullAndClears() {
        storage.inner.putString(KEY, "00ff10");
        assertNull(store.get());
        assertNull(storage.getString(KEY));
    }

    @Test
    public void get_withStoredJsonNull_returnsNullAndClears() {
        storage.inner.putString(KEY, encryptedHex("null"));
        assertNull(store.get());
        assertNull(storage.getString(KEY));
    }

    @Test
    public void get_withMissingFields_returnsNullAndClears() {
        storage.inner.putString(KEY, encryptedHex("{\"accessToken\":\"a\",\"expiresAtEpochSec\":5}"));
        assertNull(store.get());
        assertNull(storage.getString(KEY));
    }

    @Test
    public void get_whenCipherThrowsPermanent_returnsNullAndClears() {
        store.save(session("1"));
        EncryptedPrefsSessionStore fresh = new EncryptedPrefsSessionStore(storage, cipher); // nothing cached
        cipher.failure = SessionCipherException.permanent("bad tag", null);
        assertNull(fresh.get());
        assertNull(storage.getString(KEY));
        cipher.failure = null;
        assertNull(fresh.get());
    }

    @Test
    public void get_whenCipherThrowsTransient_returnsNullAndKeepsData() {
        store.save(session("1"));
        EncryptedPrefsSessionStore fresh = new EncryptedPrefsSessionStore(storage, cipher); // nothing cached
        String before = storage.getString(KEY);
        cipher.failure = new SessionCipherException("provider hiccup", new RuntimeException());
        assertNull(fresh.get());
        assertEquals(before, storage.getString(KEY));
        cipher.failure = null;
        assertEquals("acc-1", fresh.get().accessToken);
    }

    @Test
    public void get_corruptReadRacingNewerSave_doesNotWipeNewerSession() {
        storage.inner.putString(KEY, "corrupt!");
        EncryptedPrefsSessionStore other = new EncryptedPrefsSessionStore(storage.inner, cipher);
        storage.afterRead = () -> other.save(session("new"));

        assertNull(store.get());

        assertEquals("acc-new", other.get().accessToken);
    }

    @Test
    public void aSecondInstanceThatNeverLoaded_readsWhatTheFirstSaved() {
        EncryptedPrefsSessionStore second = new EncryptedPrefsSessionStore(storage, cipher);
        store.save(session("1"));
        assertEquals("acc-1", second.get().accessToken);
    }

    // ---- in-memory cache (one instance per storage file, as the app uses it) ----

    @Test
    public void secondGet_doesNotCallTheCipher() {
        store.save(session("1"));
        EncryptedPrefsSessionStore fresh = new EncryptedPrefsSessionStore(storage, cipher);
        cipher.decrypts = 0;

        Session first = fresh.get();
        Session second = fresh.get();

        assertEquals(1, cipher.decrypts);
        assertSame(first, second);
    }

    @Test
    public void get_afterSaveOnTheSameInstance_needsNoDecrypt() {
        store.save(session("1"));
        cipher.decrypts = 0;

        assertEquals("acc-1", store.get().accessToken);

        assertEquals(0, cipher.decrypts);
    }

    @Test
    public void emptyStorage_isCachedAsAbsent() {
        assertNull(store.get());
        storage.inner.putString(KEY, encryptedHex("{\"accessToken\":\"x\"}")); // written behind the cache's back
        assertNull("absent is cached for this instance", store.get());
    }

    @Test
    public void clear_cachesAbsentWithoutTouchingStorageAgain() {
        store.save(session("1"));
        store.clear();
        cipher.decrypts = 0;

        assertNull(store.get());
        assertEquals(0, cipher.decrypts);
    }

    @Test
    public void save_whenTheWriteFails_invalidatesTheCache_andGetReadsStorage() {
        store.save(session("1"));
        assertEquals("acc-1", store.get().accessToken); // cache is VALUE(1)
        storage.failPutAfterWriting = new IllegalStateException("commit failed");

        try {
            store.save(session("2"));
            fail("expected the write failure to propagate");
        } catch (IllegalStateException expected) {
            // storage may now hold session 2: the cache must not claim session 1
        }
        storage.failPutAfterWriting = null;
        cipher.decrypts = 0;

        assertEquals("acc-2", store.get().accessToken);
        assertEquals("the truth was re-read from storage", 1, cipher.decrypts);
    }

    @Test
    public void save_whenStorageReportsFailure_throws_andKeepsTheOldSessionOnDisk() {
        store.save(session("1"));
        storage.rejectSyncWrites = true;

        try {
            store.save(session("2"));
            fail("a write that did not persist must be an error, not a silent success");
        } catch (IllegalStateException expected) {
            // ok
        }
        storage.rejectSyncWrites = false;
        cipher.decrypts = 0;

        assertEquals("the cache must not claim session 2", "acc-1", store.get().accessToken);
        assertEquals("the truth was re-read from storage", 1, cipher.decrypts);
    }

    @Test
    public void clear_whenStorageReportsFailure_throws_andTheSessionIsStillThere() {
        store.save(session("1"));
        storage.rejectSyncWrites = true;

        try {
            store.clear();
            fail("a clear that did not persist must be an error");
        } catch (IllegalStateException expected) {
            // ok
        }
        storage.rejectSyncWrites = false;

        assertEquals("acc-1", store.get().accessToken);
    }

    @Test
    public void save_whenEncryptionFails_keepsTheCachedPreviousSession() {
        store.save(session("1"));
        cipher.failure = new SessionCipherException("boom");
        try {
            store.save(session("2"));
            fail("expected SessionCipherException");
        } catch (SessionCipherException expected) {
            // nothing was written
        }
        cipher.failure = null;
        cipher.decrypts = 0;

        assertEquals("acc-1", store.get().accessToken);
        assertEquals(0, cipher.decrypts);
    }

    @Test
    public void clear_whenTheRemoveThrowsAfterRemoving_neverReportsTheStaleSession() {
        store.save(session("1"));
        assertNotNull(store.get());
        storage.failRemoveAfterRemoving = new IllegalStateException("commit failed");

        try {
            store.clear();
            fail("expected the failure to propagate");
        } catch (IllegalStateException expected) {
            // storage is empty although clear() threw
        }
        storage.failRemoveAfterRemoving = null;

        assertNull(store.get());
    }

    @Test
    public void clear_whenTheRemoveFailsWithoutRemoving_getReflectsStorage() {
        store.save(session("1"));
        storage.failRemoveWithoutRemoving = new IllegalStateException("disk full");

        try {
            store.clear();
            fail("expected the failure to propagate");
        } catch (IllegalStateException expected) {
            // the session is still stored
        }
        storage.failRemoveWithoutRemoving = null;

        assertEquals("a failed clear must not look like a sign-out", "acc-1", store.get().accessToken);
    }

    @Test
    public void transientDecryptFailure_isNotCachedAsSignedOut() {
        store.save(session("1"));
        EncryptedPrefsSessionStore fresh = new EncryptedPrefsSessionStore(storage, cipher);
        cipher.failure = new SessionCipherException("provider hiccup", new RuntimeException());

        assertNull(fresh.get());
        cipher.failure = null;

        assertEquals("acc-1", fresh.get().accessToken);
    }

    @Test
    public void permanentFailure_thatClearedStorage_isCachedAsAbsent() {
        store.save(session("1"));
        EncryptedPrefsSessionStore fresh = new EncryptedPrefsSessionStore(storage, cipher);
        cipher.failure = SessionCipherException.permanent("bad tag", null);

        assertNull(fresh.get());
        cipher.failure = null;
        cipher.decrypts = 0;

        assertNull(fresh.get());
        assertEquals(0, cipher.decrypts);
    }

    @Test
    public void unreadableValueThatWasNotClearedBecauseItChanged_isNotCachedAsAbsent() {
        storage.inner.putString(KEY, "corrupt!");
        EncryptedPrefsSessionStore other = new EncryptedPrefsSessionStore(storage.inner, cipher);
        storage.afterRead = () -> other.save(session("new"));

        assertNull(store.get());

        assertEquals("acc-new", store.get().accessToken);
    }

    @Test
    public void defaultCipherFailureIsNonPermanentAndFactoryIsPermanent() {
        assertFalse(new SessionCipherException("x").isPermanent());
        assertFalse(new SessionCipherException("x", null).isPermanent());
        assertTrue(SessionCipherException.permanent("x", null).isPermanent());
    }
}
