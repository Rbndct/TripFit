package com.itismob.s01.group01.tripfit.calendar;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Stable Google event ids and content hashes. Pure. */
public final class EventIds {

    /** Google event ids may only use a-v and 0-9 (base32hex, lowercase), 5 to 1024 characters. */
    private static final String BASE32_HEX = "0123456789abcdefghijklmnopqrstuv";
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private EventIds() {
    }

    /** base32hex (lowercase, unpadded) of SHA-256 of {@code tripId + ":" + stopId}: 52 characters. */
    public static String forStop(String tripId, String stopId) {
        byte[] digest = sha256((tripId + ":" + stopId).getBytes(StandardCharsets.UTF_8));
        StringBuilder id = new StringBuilder();
        int buffer = 0;
        int bits = 0;
        for (byte b : digest) {
            buffer = (buffer << 8) | (b & 0xFF);
            bits += 8;
            while (bits >= 5) {
                id.append(BASE32_HEX.charAt((buffer >> (bits - 5)) & 31));
                bits -= 5;
            }
            buffer &= (1 << bits) - 1;
        }
        if (bits > 0) {
            id.append(BASE32_HEX.charAt((buffer << (5 - bits)) & 31));
        }
        return id.toString();
    }

    /** Lowercase hex SHA-256 of the UTF-8 text. */
    public static String sha256Hex(String text) {
        byte[] digest = sha256(text.getBytes(StandardCharsets.UTF_8));
        char[] out = new char[digest.length * 2];
        for (int i = 0; i < digest.length; i++) {
            out[2 * i] = HEX[(digest[i] >> 4) & 0xF];
            out[2 * i + 1] = HEX[digest[i] & 0xF];
        }
        return new String(out);
    }

    private static byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
