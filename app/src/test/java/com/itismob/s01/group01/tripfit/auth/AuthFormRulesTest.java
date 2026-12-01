package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Collections;

public class AuthFormRulesTest {

    private static String repeat(String unit, int times) {
        return String.join("", Collections.nCopies(times, unit));
    }

    @Test
    public void email_blank_invalid() {
        assertEquals(AuthFormRules.EmailCheck.BLANK, AuthFormRules.validateEmail(null));
        assertEquals(AuthFormRules.EmailCheck.BLANK, AuthFormRules.validateEmail(""));
        assertEquals(AuthFormRules.EmailCheck.BLANK, AuthFormRules.validateEmail("   \t "));
    }

    @Test
    public void email_missingAtOrDomain_invalid() {
        String[] bad = {"plain", "a@", "@b.com", "a@b", "a@@b.com", "a@b@c.com", "a b@c.com",
                "a@b..com", "a@.com", "a@b.", "a@b .com"};
        for (String value : bad) {
            assertEquals(value, AuthFormRules.EmailCheck.INVALID, AuthFormRules.validateEmail(value));
        }
    }

    @Test
    public void email_wellFormed_valid() {
        String[] good = {"a@b.co", "first.last+tag@mail.example.com", "ünï@exämple.ph", "😀@x.io"};
        for (String value : good) {
            assertEquals(value, AuthFormRules.EmailCheck.VALID, AuthFormRules.validateEmail(value));
        }
    }

    @Test
    public void email_isTrimmed() {
        assertEquals(AuthFormRules.EmailCheck.VALID, AuthFormRules.validateEmail("  a@b.co \n"));
        assertEquals("a@b.co", AuthFormRules.normalizeEmail("  a@b.co \n"));
        assertEquals("", AuthFormRules.normalizeEmail(null));
    }

    @Test
    public void email_tooLong_invalid() {
        String atLimit = repeat("a", 254 - "@b.co".length()) + "@b.co";
        assertEquals(254, atLimit.length());
        assertEquals(AuthFormRules.EmailCheck.VALID, AuthFormRules.validateEmail(atLimit));
        assertEquals(AuthFormRules.EmailCheck.TOO_LONG, AuthFormRules.validateEmail("a" + atLimit));
    }

    @Test
    public void password_empty_blank() {
        assertEquals(AuthFormRules.PasswordCheck.BLANK, AuthFormRules.validatePassword(null));
        assertEquals(AuthFormRules.PasswordCheck.BLANK, AuthFormRules.validatePassword(""));
    }

    @Test
    public void password_under8_tooShort() {
        assertEquals(AuthFormRules.PasswordCheck.TOO_SHORT, AuthFormRules.validatePassword("1234567"));
    }

    @Test
    public void password_8chars_valid() {
        assertEquals(AuthFormRules.PasswordCheck.VALID, AuthFormRules.validatePassword("12345678"));
    }

    @Test
    public void password_isNeverTrimmed() {
        // 7 visible chars plus a space is 8 chars: valid only because spaces count.
        assertEquals(AuthFormRules.PasswordCheck.VALID, AuthFormRules.validatePassword("1234567 "));
        assertEquals(AuthFormRules.PasswordCheck.VALID, AuthFormRules.validatePassword("        "));
        assertEquals(AuthFormRules.PasswordCheck.TOO_SHORT, AuthFormRules.validatePassword("  abc  "));
    }

    private static final AuthFormRules.PasswordCheck VALID = AuthFormRules.PasswordCheck.VALID;
    private static final AuthFormRules.PasswordCheck TOO_LONG = AuthFormRules.PasswordCheck.TOO_LONG;

    @Test
    public void signUp_ascii72Bytes_valid_73_tooLong() {
        assertEquals(VALID, AuthFormRules.validatePassword(repeat("a", 72), true));
        assertEquals(TOO_LONG, AuthFormRules.validatePassword(repeat("a", 73), true));
    }

    @Test
    public void signUp_lengthIsMeasuredInUtf8Bytes_notChars() {
        String emoji = "\uD83D\uDE00"; // 4 bytes, 2 chars
        String cjk = "\u6F22"; // 3 bytes, 1 char
        String twoByte = "\u00E9"; // 2 bytes, 1 char
        assertEquals("18 emoji = 72 bytes", VALID, AuthFormRules.validatePassword(repeat(emoji, 18), true));
        assertEquals("19 emoji = 76 bytes", TOO_LONG, AuthFormRules.validatePassword(repeat(emoji, 19), true));
        assertEquals("40 emoji = 160 bytes", TOO_LONG, AuthFormRules.validatePassword(repeat(emoji, 40), true));
        assertEquals("24 CJK = 72 bytes", VALID, AuthFormRules.validatePassword(repeat(cjk, 24), true));
        assertEquals("25 CJK = 75 bytes", TOO_LONG, AuthFormRules.validatePassword(repeat(cjk, 25), true));
        assertEquals("36 CJK = 108 bytes", TOO_LONG, AuthFormRules.validatePassword(repeat(cjk, 36), true));
        assertEquals("36 two-byte = 72 bytes", VALID, AuthFormRules.validatePassword(repeat(twoByte, 36), true));
        assertEquals("37 two-byte = 74 bytes", TOO_LONG, AuthFormRules.validatePassword(repeat(twoByte, 37), true));
    }

    @Test
    public void signUp_minimumLengthStaysInCharacters() {
        // The minimum is unchanged (String.length): 3 emoji are 12 bytes but only 6 chars.
        assertEquals(AuthFormRules.PasswordCheck.TOO_SHORT,
                AuthFormRules.validatePassword(repeat("\uD83D\uDE00", 3), true));
        assertEquals(VALID, AuthFormRules.validatePassword(repeat("\u6F22", 8), true));
    }

    @Test
    public void signIn_hasNoMaximum_onlyBlankIsRejected() {
        assertEquals(VALID, AuthFormRules.validatePassword(repeat("a", 73), false));
        assertEquals(VALID, AuthFormRules.validatePassword(repeat("a", 5000), false));
        assertEquals(VALID, AuthFormRules.validatePassword(repeat("\uD83D\uDE00", 40), false));
        assertEquals(VALID, AuthFormRules.validatePassword("abc", false));
        assertEquals(AuthFormRules.PasswordCheck.BLANK, AuthFormRules.validatePassword("", false));
        assertEquals(AuthFormRules.PasswordCheck.BLANK, AuthFormRules.validatePassword(null, false));
    }
}
