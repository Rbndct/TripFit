package com.itismob.s01.group01.tripfit.auth;

import android.content.Context;

import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.PrefsKeyValueStorage;

import java.nio.charset.StandardCharsets;

/**
 * Keeps the session as hex(encrypt(json)) in its own preferences file. All operations share one
 * lock; writes are synchronous (commit), so never call them from the main thread.
 *
 * <p>The session is also cached in memory (it is immutable), so every HTTP request does not pay
 * for a Keystore decrypt. The cache has three states: not loaded, a value, or known-absent. It is
 * only ever set from a write that returned normally, and dropped back to "not loaded" whenever a
 * write fails (the disk may hold either version) or a read could not reach a verdict (a transient
 * cipher failure is never cached as signed out). The cache assumes this is the only instance
 * writing the file; the app keeps exactly one.
 */
public final class EncryptedPrefsSessionStore implements SessionStore {

    /** Must match the entries excluded in backup_rules.xml and data_extraction_rules.xml. */
    public static final String PREFS_FILE = "tripfit_session";
    static final String KEY_SESSION = "session";

    private final KeyValueStorage storage;
    private final SessionCipher cipher;
    private final Gson gson = new Gson();
    private final Object lock = new Object();

    private enum CacheState { UNLOADED, VALUE, ABSENT }

    /** Guarded by {@link #lock}. */
    private CacheState cacheState = CacheState.UNLOADED;
    /** Guarded by {@link #lock}; meaningful only while {@link #cacheState} is VALUE. */
    private Session cached;

    public EncryptedPrefsSessionStore(KeyValueStorage storage, SessionCipher cipher) {
        this.storage = storage;
        this.cipher = cipher;
    }

    public static EncryptedPrefsSessionStore create(Context context) {
        return new EncryptedPrefsSessionStore(
                new PrefsKeyValueStorage(context, PREFS_FILE), new KeystoreAesGcmCipher());
    }

    /**
     * Unreadable stored data (bad hex/JSON, missing fields, permanent cipher failure) means
     * signed out: returns null and removes it, but only if it is still the value that was read.
     * A transient cipher failure returns null and keeps the data for a later retry.
     * The first call does Keystore work (call off the main thread at launch); later calls are served
     * from memory.
     */
    @Nullable
    @Override
    public Session get() {
        synchronized (lock) {
            if (cacheState == CacheState.VALUE) return cached;
            if (cacheState == CacheState.ABSENT) return null;
            String raw = storage.getString(KEY_SESSION);
            if (raw == null || raw.isEmpty()) {
                remember(CacheState.ABSENT, null);
                return null;
            }
            try {
                byte[] json = cipher.decrypt(Hex.decode(raw));
                Fields f = gson.fromJson(new String(json, StandardCharsets.UTF_8), Fields.class);
                if (f != null && f.isComplete()) {
                    Session loaded = new Session(f.accessToken, f.refreshToken, f.expiresAtEpochSec,
                            f.userId, f.email);
                    remember(CacheState.VALUE, loaded);
                    return loaded;
                }
            } catch (SessionCipherException e) {
                if (!e.isPermanent()) return null; // no verdict: do not cache "signed out"
            } catch (RuntimeException e) {
                // Bad hex or JSON: unrecoverable, handled below.
            }
            if (clearIfUnchanged(raw)) remember(CacheState.ABSENT, null);
            return null;
        }
    }

    @Override
    public void save(Session session) {
        byte[] json = gson.toJson(new Fields(session)).getBytes(StandardCharsets.UTF_8);
        String encoded = Hex.encode(cipher.encrypt(json));
        synchronized (lock) {
            remember(CacheState.UNLOADED, null); // if the write throws, the disk may hold either version
            if (!storage.putStringSync(KEY_SESSION, encoded)) {
                throw new IllegalStateException("Could not persist the session");
            }
            remember(CacheState.VALUE, session);
        }
    }

    @Override
    public void clear() {
        synchronized (lock) {
            remember(CacheState.UNLOADED, null);
            if (!storage.removeSync(KEY_SESSION)) {
                throw new IllegalStateException("Could not clear the session");
            }
            remember(CacheState.ABSENT, null);
        }
    }

    /** Must hold {@link #lock}. */
    private void remember(CacheState state, Session value) {
        cacheState = state;
        cached = value;
    }

    /** Removes the value only if it is still {@code raw}; returns whether it was removed. */
    private boolean clearIfUnchanged(String raw) {
        if (!raw.equals(storage.getString(KEY_SESSION))) return false;
        return storage.removeSync(KEY_SESSION);
    }

    /**
     * Wire format; fields stay nullable so a partial value can be detected. Gson maps by field
     * name: if minification is ever enabled, keep this class's fields (R8 must not rename them
     * or stored sessions become unreadable).
     */
    private static final class Fields {
        String accessToken;
        String refreshToken;
        Long expiresAtEpochSec;
        String userId;
        String email;

        Fields(Session s) {
            accessToken = s.accessToken;
            refreshToken = s.refreshToken;
            expiresAtEpochSec = s.expiresAtEpochSec;
            userId = s.userId;
            email = s.email;
        }

        boolean isComplete() {
            return accessToken != null && refreshToken != null && expiresAtEpochSec != null
                    && userId != null && email != null;
        }
    }
}
