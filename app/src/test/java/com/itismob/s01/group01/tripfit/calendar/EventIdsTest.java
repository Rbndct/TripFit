package com.itismob.s01.group01.tripfit.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class EventIdsTest {

    @Test
    public void knownVectorIsBase32HexLowercaseOfSha256() {
        assertEquals("qn446bt1epparasrn86pmqdcgs28jlcfbpi1jofeg4bnee043sn0",
                EventIds.forStop("trip-1", "stop-1"));
    }

    @Test
    public void isStableAndDependsOnBothIds() {
        assertEquals(EventIds.forStop("t", "s"), EventIds.forStop("t", "s"));
        assertNotEquals(EventIds.forStop("t", "s"), EventIds.forStop("t", "s2"));
        assertNotEquals(EventIds.forStop("t", "s"), EventIds.forStop("t2", "s"));
    }

    @Test
    public void usesOnlyCharactersGoogleAllowedWithinLengthLimits() {
        for (String stop : new String[]{"a", "ünï-cødé 😀", "x".repeat(2000), ""}) {
            String id = EventIds.forStop("trip", stop);
            assertTrue(id, id.matches("[a-v0-9]{5,1024}"));
        }
    }

    @Test
    public void sha256HexMatchesTheStandardVector() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                EventIds.sha256Hex("abc"));
    }
}
