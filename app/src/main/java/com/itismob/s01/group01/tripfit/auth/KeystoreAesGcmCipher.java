package com.itismob.s01.group01.tripfit.auth;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.KeyProperties;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.InvalidAlgorithmParameterException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.util.Arrays;

import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * AES-256-GCM with a non-exportable Android Keystore key. Output layout is iv || ciphertext+tag.
 * Decrypt failures that can never succeed (bad tag via AEADBadTagException/BadPaddingException, missing or invalidated key, truncated data)
 * are marked {@link SessionCipherException#isPermanent() permanent}; provider errors are not.
 */
public final class KeystoreAesGcmCipher implements SessionCipher {

    public static final String DEFAULT_ALIAS = "tripfit_session_key";

    private static final String PROVIDER = "AndroidKeyStore";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int KEY_BITS = 256;
    private static final int TAG_BITS = 128;
    private static final int IV_BYTES = 12;

    /** Serialises key creation and deletion across all instances. */
    private static final Object KEY_LOCK = new Object();

    private final String alias;

    public KeystoreAesGcmCipher() {
        this(DEFAULT_ALIAS);
    }

    public KeystoreAesGcmCipher(String alias) {
        this.alias = alias;
    }

    @Override
    public byte[] encrypt(byte[] plain) {
        try {
            Cipher cipher = initEncryptCipher();
            byte[] iv = cipher.getIV();
            if (iv == null || iv.length != IV_BYTES) {
                throw new InvalidAlgorithmParameterException("unexpected IV length");
            }
            byte[] body = cipher.doFinal(plain);
            byte[] out = Arrays.copyOf(iv, iv.length + body.length);
            System.arraycopy(body, 0, out, iv.length, body.length);
            return out;
        } catch (GeneralSecurityException | RuntimeException e) {
            throw new SessionCipherException("encrypt failed", e);
        }
    }

    /** Initialises for encryption; an unusable existing key is deleted and regenerated once. */
    private Cipher initEncryptCipher() throws GeneralSecurityException {
        try {
            return newEncryptCipher();
        } catch (GeneralSecurityException firstFailure) {
            deleteKey();
            return newEncryptCipher();
        }
    }

    private Cipher newEncryptCipher() throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
        return cipher;
    }

    @Override
    public byte[] decrypt(byte[] data) {
        if (data == null || data.length <= IV_BYTES) {
            throw SessionCipherException.permanent("ciphertext too short", null);
        }
        try {
            SecretKey key = existingKey();
            if (key == null) {
                throw SessionCipherException.permanent("key missing", null);
            }
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key,
                    new GCMParameterSpec(TAG_BITS, data, 0, IV_BYTES));
            return cipher.doFinal(data, IV_BYTES, data.length - IV_BYTES);
        } catch (BadPaddingException | KeyPermanentlyInvalidatedException e) {
            throw SessionCipherException.permanent("decrypt failed", e);
        } catch (SessionCipherException e) {
            throw e;
        } catch (GeneralSecurityException | RuntimeException e) {
            throw new SessionCipherException("decrypt failed", e);
        }
    }

    /** Removes the key; anything encrypted before can no longer be read. */
    public void deleteKey() {
        synchronized (KEY_LOCK) {
            try {
                KeyStore store = keyStore();
                if (store.containsAlias(alias)) store.deleteEntry(alias);
            } catch (GeneralSecurityException | IOException e) {
                throw new SessionCipherException("delete key failed", e);
            }
        }
    }

    private KeyStore keyStore() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance(PROVIDER);
        store.load(null);
        return store;
    }

    private SecretKey existingKey() throws GeneralSecurityException {
        try {
            return (SecretKey) keyStore().getKey(alias, null);
        } catch (IOException e) {
            throw new KeyStoreException(e);
        }
    }

    private SecretKey getOrCreateKey() throws GeneralSecurityException {
        synchronized (KEY_LOCK) {
            SecretKey key = existingKey();
            if (key != null) return key;
            KeyGenerator generator =
                    KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
            generator.init(new KeyGenParameterSpec.Builder(alias,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(KEY_BITS)
                    .setRandomizedEncryptionRequired(true)
                    .build());
            return generator.generateKey();
        }
    }
}
