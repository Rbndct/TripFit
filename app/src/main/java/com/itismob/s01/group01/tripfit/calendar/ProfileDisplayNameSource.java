package com.itismob.s01.group01.tripfit.calendar;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.data.remote.dto.AuthUserDto;

import java.util.function.Supplier;

/**
 * Names the calendar after the Google display name kept in the Supabase profile
 * ({@code user_metadata.full_name}, then {@code name}), falling back to the email's local part.
 * The profile lookup is injected; any failure of it is swallowed (the name is a nicety).
 */
public final class ProfileDisplayNameSource implements DisplayNameSource {

    private final Supplier<AuthUserDto> profile;

    public ProfileDisplayNameSource(Supplier<AuthUserDto> profile) {
        this.profile = profile;
    }

    @Override
    public String calendarSummary(String email) {
        AuthUserDto user = fetch();
        return CalendarNaming.summary(user == null ? null : user.getFullName(),
                user == null ? null : user.getName(), email);
    }

    @Nullable
    private AuthUserDto fetch() {
        try {
            return profile.get();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
