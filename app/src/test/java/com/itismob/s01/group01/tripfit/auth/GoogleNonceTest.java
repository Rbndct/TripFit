package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

public class GoogleNonceTest {

    @Test
    public void newRaw_is64LowercaseHexChars() {
        String nonce = GoogleNonce.newRaw();

        assertEquals(64, nonce.length());
        assertTrue(nonce.matches("[0-9a-f]{64}"));
    }

    @Test
    public void newRaw_isUniqueAcrossCalls() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            assertTrue("duplicate nonce", seen.add(GoogleNonce.newRaw()));
        }
    }

    @Test
    public void sha256Hex_matchesKnownVectors() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                GoogleNonce.sha256Hex("abc"));
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                GoogleNonce.sha256Hex(""));
    }

    @Test
    public void sha256Hex_differsFromRawInput() {
        String raw = GoogleNonce.newRaw();

        assertNotEquals(raw, GoogleNonce.sha256Hex(raw));
        assertEquals(64, GoogleNonce.sha256Hex(raw).length());
    }
}
