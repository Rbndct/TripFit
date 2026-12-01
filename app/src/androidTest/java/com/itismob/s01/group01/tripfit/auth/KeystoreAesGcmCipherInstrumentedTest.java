package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import javax.crypto.KeyGenerator;

@RunWith(AndroidJUnit4.class)
public class KeystoreAesGcmCipherInstrumentedTest {

    private static final String ALIAS = "tripfit_test_session_key";

    private KeystoreAesGcmCipher cipher;

    @Before
    public void setUp() {
        cipher = new KeystoreAesGcmCipher(ALIAS);
        cipher.deleteKey();
    }

    @After
    public void tearDown() {
        cipher.deleteKey();
    }

    @Test
    public void roundTrip() {
        byte[] plain = "hello session".getBytes(StandardCharsets.UTF_8);
        byte[] encrypted = cipher.encrypt(plain);
        assertFalse(Arrays.equals(plain, encrypted));
        assertArrayEquals(plain, cipher.decrypt(encrypted));
    }

    @Test
    public void tamperedCiphertext_throws() {
        byte[] encrypted = cipher.encrypt("hello".getBytes(StandardCharsets.UTF_8));
        encrypted[encrypted.length - 1] ^= 0x01;
        try {
            cipher.decrypt(encrypted);
            fail("expected SessionCipherException");
        } catch (SessionCipherException expected) {
            // GCM tag check failed
        }
    }

    @Test
    public void afterKeyDeleted_decryptFails() {
        byte[] encrypted = cipher.encrypt("hello".getBytes(StandardCharsets.UTF_8));
        cipher.deleteKey();
        try {
            cipher.decrypt(encrypted);
            fail("expected SessionCipherException");
        } catch (SessionCipherException expected) {
            // key is gone
        }
    }

    @Test
    public void encrypt_afterKeyInvalidated_regeneratesAndRoundTrips() throws Exception {
        // An existing key that cannot encrypt (decrypt-only) makes Cipher.init fail.
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        generator.generateKey();

        byte[] plain = "after invalidation".getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(plain, cipher.decrypt(cipher.encrypt(plain)));
    }

    @Test
    public void decrypt_tamperedAndMissingKeyAndTruncated_arePermanent() {
        byte[] encrypted = cipher.encrypt("hello".getBytes(StandardCharsets.UTF_8));
        byte[] tampered = encrypted.clone();
        tampered[tampered.length - 1] ^= 0x01;
        assertPermanent(tampered);
        assertPermanent(new byte[3]);
        cipher.deleteKey();
        assertPermanent(encrypted);
    }

    private void assertPermanent(byte[] data) {
        try {
            cipher.decrypt(data);
            fail("expected SessionCipherException");
        } catch (SessionCipherException e) {
            assertTrue(e.isPermanent());
        }
    }
}
