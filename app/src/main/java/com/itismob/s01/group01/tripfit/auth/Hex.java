package com.itismob.s01.group01.tripfit.auth;

/** Lowercase hex text codec (java.util.Base64 needs API 26; minSdk is 24). */
final class Hex {

    private static final char[] DIGITS = "0123456789abcdef".toCharArray();

    private Hex() {
    }

    static String encode(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            out[i * 2] = DIGITS[(bytes[i] >> 4) & 0xF];
            out[i * 2 + 1] = DIGITS[bytes[i] & 0xF];
        }
        return new String(out);
    }

    /** @throws IllegalArgumentException on odd length or non-hex characters */
    static byte[] decode(String text) {
        if (text.length() % 2 != 0) throw new IllegalArgumentException("odd length");
        byte[] out = new byte[text.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = digit(text.charAt(i * 2));
            int lo = digit(text.charAt(i * 2 + 1));
            if (hi < 0 || lo < 0) throw new IllegalArgumentException("not hex");
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    /** Strict lowercase ASCII only; Character.digit would also accept uppercase and Unicode digits. */
    private static int digit(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        return -1;
    }
}
