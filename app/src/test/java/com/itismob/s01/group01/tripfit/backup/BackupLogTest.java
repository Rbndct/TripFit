package com.itismob.s01.group01.tripfit.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

public class BackupLogTest {

    @Test
    public void describe_isTheSimpleClassNameOnly() {
        String secret = "trip 11111111-1111-4111-8111-111111111111 of alice@example.com";

        String described = BackupLog.describe(new IllegalStateException(secret));

        assertEquals("IllegalStateException", described);
        assertFalse(described.contains("alice"));
        assertFalse(described.contains("1111"));
    }

    @Test
    public void describe_nullIsSafe() {
        assertEquals("null", BackupLog.describe(null));
    }

    @Test
    public void none_discardsWithoutThrowing() {
        BackupLog.NONE.warn("tag", new RuntimeException("x"));
    }
}
