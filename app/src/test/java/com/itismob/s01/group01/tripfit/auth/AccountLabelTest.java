package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class AccountLabelTest {

    @Test
    public void nameFrom_usesLocalPart() {
        assertEquals("jane.doe", AccountLabel.nameFrom("jane.doe@example.com"));
    }

    @Test
    public void nameFrom_noAtSign_usesWholeValue() {
        assertEquals("odd", AccountLabel.nameFrom("odd"));
    }

    @Test
    public void nameFrom_emptyLocalPart_fallsBackToEmail() {
        assertEquals("@example.com", AccountLabel.nameFrom("@example.com"));
    }

    @Test
    public void nameFrom_blankOrNull_isEmpty() {
        assertEquals("", AccountLabel.nameFrom("  "));
        assertEquals("", AccountLabel.nameFrom(null));
    }

    @Test
    public void nameFrom_keepsUnicodeAndOnlySplitsOnFirstAt() {
        assertEquals("zoë+trip", AccountLabel.nameFrom("zoë+trip@exämple.com"));
        assertEquals("a", AccountLabel.nameFrom("a@b@c"));
    }
}
