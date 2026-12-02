package com.itismob.s01.group01.tripfit.calendar;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.auth.AccountLabel;

/** Builds the calendar's name from what we know about the user. Pure. */
public final class CalendarNaming {

    public static final String DESCRIPTION = "Created by Trippings";

    static final String APP_NAME = "Trippings";
    static final int MAX_NAME_CODE_POINTS = 40;

    private CalendarNaming() {
    }

    /**
     * "Trippings - &lt;name&gt;" using the first usable of full name, short name and the email's
     * local part; plain "Trippings" when none is usable.
     */
    public static String summary(@Nullable String fullName, @Nullable String name,
                                 @Nullable String email) {
        String[] candidates = {fullName, name, AccountLabel.nameFrom(email)};
        for (String candidate : candidates) {
            String clean = sanitize(candidate);
            if (!clean.isEmpty()) {
                return APP_NAME + " - " + clean;
            }
        }
        return APP_NAME;
    }

    /** Trims, collapses whitespace, drops control and invisible format characters (zero-width, bidi overrides) and caps at 40 whole code points. */
    static String sanitize(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        int count = 0;
        for (int i = 0; i < raw.length() && count < MAX_NAME_CODE_POINTS; ) {
            int cp = raw.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) {
                if (out.length() > 0 && out.charAt(out.length() - 1) != ' ') {
                    out.append(' ');
                    count++;
                }
            } else if (!Character.isISOControl(cp) && Character.getType(cp) != Character.FORMAT) {
                out.appendCodePoint(cp);
                count++;
            }
        }
        return out.toString().trim();
    }
}
