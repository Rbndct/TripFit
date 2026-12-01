package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;

import java.util.regex.Pattern;

/**
 * Client-side checks for the login form. Pure: results are enums so the UI maps each to a string
 * resource. These only save a round trip; the server stays the authority.
 */
public final class AuthFormRules {

    public static final int EMAIL_MAX_LENGTH = 254;
    public static final int PASSWORD_MIN_LENGTH = 8;
    /**
     * bcrypt ignores everything past 72 BYTES, so a longer password would silently be truncated.
     * Measured in UTF-8 bytes (an emoji is 4, a CJK character 3), and only enforced at sign-up.
     */
    public static final int PASSWORD_MAX_BYTES = 72;

    /** One @, a non-empty local part, and a domain of two or more dot-separated non-empty labels. */
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s.]+(?:\\.[^@\\s.]+)+");

    public enum EmailCheck { VALID, BLANK, INVALID, TOO_LONG }

    public enum PasswordCheck { VALID, BLANK, TOO_SHORT, TOO_LONG }

    private AuthFormRules() {
    }

    /** The email as it should be sent: trimmed, never null. */
    public static String normalizeEmail(@Nullable String email) {
        return email == null ? "" : email.trim();
    }

    public static EmailCheck validateEmail(@Nullable String email) {
        String value = normalizeEmail(email);
        if (value.isEmpty()) {
            return EmailCheck.BLANK;
        }
        if (value.length() > EMAIL_MAX_LENGTH) {
            return EmailCheck.TOO_LONG;
        }
        return EMAIL.matcher(value).matches() ? EmailCheck.VALID : EmailCheck.INVALID;
    }

    /** Sign-up rules. The password is never trimmed: spaces are legitimate characters. */
    public static PasswordCheck validatePassword(@Nullable String password) {
        return validatePassword(password, true);
    }

    /**
     * @param isSignUp true applies the full policy (at least 8 characters, at most 72 UTF-8
     *                 bytes). false is for sign-in, where an existing account's password may have
     *                 been set elsewhere under another policy: it is only checked for being
     *                 present and the server decides if it is right.
     */
    public static PasswordCheck validatePassword(@Nullable String password, boolean isSignUp) {
        if (password == null || password.isEmpty()) {
            return PasswordCheck.BLANK;
        }
        if (!isSignUp) {
            return PasswordCheck.VALID;
        }
        if (utf8Length(password) > PASSWORD_MAX_BYTES) {
            return PasswordCheck.TOO_LONG;
        }
        return password.length() < PASSWORD_MIN_LENGTH ? PasswordCheck.TOO_SHORT : PasswordCheck.VALID;
    }

    /** UTF-8 size without encoding, so no extra copy of the password is ever made. */
    static int utf8Length(String value) {
        int bytes = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x80) {
                bytes += 1;
            } else if (c < 0x800) {
                bytes += 2;
            } else if (Character.isHighSurrogate(c) && i + 1 < value.length()
                    && Character.isLowSurrogate(value.charAt(i + 1))) {
                bytes += 4;
                i++;
            } else {
                bytes += 3; // BMP char (a lone surrogate is counted as 3, the conservative side)
            }
        }
        return bytes;
    }
}
