package com.itismob.s01.group01.tripfit.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CalendarNamingTest {

    @Test
    public void usesFullNameFirst() {
        assertEquals("Trippings - Ana Reyes",
                CalendarNaming.summary("Ana Reyes", "Ana", "ana@example.com"));
    }

    @Test
    public void fallsBackToShortNameWhenFullNameIsBlank() {
        assertEquals("Trippings - Ana", CalendarNaming.summary("   ", "Ana", "ana@example.com"));
        assertEquals("Trippings - Ana", CalendarNaming.summary(null, "Ana", "ana@example.com"));
    }

    @Test
    public void fallsBackToEmailLocalPart() {
        assertEquals("Trippings - ana.r", CalendarNaming.summary(null, null, "ana.r@example.com"));
        assertEquals("Trippings - ana.r", CalendarNaming.summary("", "", " ana.r@example.com "));
    }

    @Test
    public void usesPlainAppNameWhenNothingIsKnown() {
        assertEquals("Trippings", CalendarNaming.summary(null, null, null));
        assertEquals("Trippings", CalendarNaming.summary(" ", "\t", ""));
    }

    @Test
    public void trimsCollapsesWhitespaceAndStripsControlCharacters() {
        assertEquals("Trippings - Ana Reyes",
                CalendarNaming.summary("  Ana \t\n  Reyes\u0007\u0000 ", null, null));
    }

    @Test
    public void aNameMadeOnlyOfControlCharactersCountsAsBlank() {
        assertEquals("Trippings - Ana", CalendarNaming.summary("\u0007\u0001", "Ana", null));
    }

    @Test
    public void capsTheNameAtFortyCodePoints() {
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < 50; i++) {
            name.append('a');
        }
        String summary = CalendarNaming.summary(name.toString(), null, null);
        assertEquals("Trippings - " + name.substring(0, 40), summary);
    }

    @Test
    public void neverSplitsASurrogatePairWhenCapping() {
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < 45; i++) {
            name.appendCodePoint(0x1F600);
        }
        String shown = CalendarNaming.summary(name.toString(), null, null)
                .substring("Trippings - ".length());
        assertEquals(40, shown.codePointCount(0, shown.length()));
        assertEquals(80, shown.length());
        assertFalse(Character.isHighSurrogate(shown.charAt(shown.length() - 1)));
    }

    @Test
    public void dropsTrailingSpaceLeftByTheCap() {
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < 39; i++) {
            name.append('a');
        }
        name.append(" b");
        String summary = CalendarNaming.summary(name.toString(), null, null);
        assertEquals("Trippings - " + name.substring(0, 39), summary);
    }

    @Test
    public void descriptionIsFixed() {
        assertEquals("Created by Trippings", CalendarNaming.DESCRIPTION);
        assertTrue(CalendarNaming.summary("x", null, null).startsWith("Trippings - "));
    }

    @Test
    public void dropsInvisibleFormatCharacters() {
        assertEquals("Ana", CalendarNaming.sanitize("A\u200Bn\u202Ea"));
        assertEquals("Trippings - Ana",
                CalendarNaming.summary("\u202EAna\u2066\uFEFF", null, null));
        assertEquals("", CalendarNaming.sanitize("\u200B\u202E"));
    }
}
