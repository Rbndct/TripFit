package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SessionTest {

    private static final long EXPIRY = 10_000L;

    private static Session session() {
        return new Session("access-secret-AAA", "refresh-secret-BBB", EXPIRY, "user-1", "a@b.c");
    }

    @Test
    public void needsRefresh_within60sOfExpiry_true() {
        assertTrue(session().needsRefresh(EXPIRY - 60));
        assertTrue(session().needsRefresh(EXPIRY - 1));
        assertTrue(session().needsRefresh(EXPIRY + 5));
    }

    @Test
    public void needsRefresh_wellBeforeExpiry_false() {
        assertFalse(session().needsRefresh(EXPIRY - 61));
        assertFalse(session().needsRefresh(0));
    }

    @Test
    public void isExpired_afterExpiry_true() {
        assertTrue(session().isExpired(EXPIRY));
        assertTrue(session().isExpired(EXPIRY + 1));
        assertFalse(session().isExpired(EXPIRY - 1));
    }

    @Test
    public void toString_doesNotContainTokens() {
        String text = session().toString();
        assertFalse(text.contains("access-secret-AAA"));
        assertFalse(text.contains("refresh-secret-BBB"));
    }

    @Test
    public void constructor_rejectsNullFields() {
        assertNpe(() -> new Session(null, "r", 1L, "u", "e"));
        assertNpe(() -> new Session("a", null, 1L, "u", "e"));
        assertNpe(() -> new Session("a", "r", 1L, null, "e"));
        assertNpe(() -> new Session("a", "r", 1L, "u", null));
    }

    private static void assertNpe(Runnable r) {
        try {
            r.run();
            org.junit.Assert.fail("expected NullPointerException");
        } catch (NullPointerException expected) {
            // ok
        }
    }
}
