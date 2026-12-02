package com.itismob.s01.group01.tripfit.calendar;

import java.util.Objects;

/** The signed-in user a sync runs for. Immutable; the email is personal data, so it is never printed. */
public final class CalendarAccount {

    public final String userId;
    public final String email;

    public CalendarAccount(String userId, String email) {
        this.userId = Objects.requireNonNull(userId, "userId");
        this.email = Objects.requireNonNull(email, "email");
    }

    @Override
    public String toString() {
        return "CalendarAccount{userId=" + userId + ", email=<redacted>}";
    }
}
