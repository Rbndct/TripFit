package com.itismob.s01.group01.tripfit.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

/**
 * Nonce for the Google ID-token flow. Google gets {@link #sha256Hex} of the raw nonce (it embeds it
 * in the token); Supabase gets the RAW value and re-hashes it to compare. Hex, not Base64, so this
 * runs in plain JVM tests. Never log either value.
 */
final class GoogleNonce {

    private static final int RAW_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();

    private GoogleNonce() {
    }

    /** 32 random bytes as 64 lowercase hex characters. */
    static String newRaw() {
        byte[] bytes = new byte[RAW_BYTES];
        RANDOM.nextBytes(bytes);
        return Hex.encode(bytes);
    }

    /** SHA-256 of the UTF-8 text as lowercase hex. */
    static String sha256Hex(String text) {
        try {
            return Hex.encode(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required on every JVM and Android", e);
        }
    }
}
