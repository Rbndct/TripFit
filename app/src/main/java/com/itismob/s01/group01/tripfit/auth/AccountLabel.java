package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;

/** Display text derived from the signed-in email. Pure. */
public final class AccountLabel {

    private AccountLabel() {
    }

    /** The part before the first '@'; the whole email when that part is empty; "" for blank input. */
    public static String nameFrom(@Nullable String email) {
        if (email == null || email.trim().isEmpty()) {
            return "";
        }
        String trimmed = email.trim();
        int at = trimmed.indexOf('@');
        return at > 0 ? trimmed.substring(0, at) : trimmed;
    }
}
