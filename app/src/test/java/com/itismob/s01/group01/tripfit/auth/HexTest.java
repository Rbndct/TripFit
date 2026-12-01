package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.junit.Test;

public class HexTest {

    @Test
    public void roundTrip_includingBytesAbove0x80() {
        byte[] bytes = {0, 1, 0x7f, (byte) 0x80, (byte) 0xab, (byte) 0xff};
        assertEquals("00017f80abff", Hex.encode(bytes));
        assertArrayEquals(bytes, Hex.decode(Hex.encode(bytes)));
    }

    @Test
    public void roundTrip_empty() {
        assertEquals("", Hex.encode(new byte[0]));
        assertArrayEquals(new byte[0], Hex.decode(""));
    }

    @Test
    public void decode_oddLength_throws() {
        assertRejected("abc");
    }

    @Test
    public void decode_nonHex_throws() {
        assertRejected("zz");
        assertRejected("0g");
    }

    @Test
    public void decode_isStrictLowercaseAscii() {
        assertRejected("AB");
        assertRejected("+1");
        assertRejected("١٢"); // Arabic-Indic digits: Character.digit accepts them
        assertRejected("１２"); // fullwidth digits
    }

    private static void assertRejected(String text) {
        try {
            Hex.decode(text);
            fail("expected IllegalArgumentException for " + text);
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }
}
