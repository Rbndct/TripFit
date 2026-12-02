package com.itismob.s01.group01.tripfit.calendar;

import static org.junit.Assert.assertEquals;

import com.google.gson.Gson;
import com.itismob.s01.group01.tripfit.data.remote.dto.AuthUserDto;

import org.junit.Test;

public class ProfileDisplayNameSourceTest {

    private static AuthUserDto user(String json) {
        return new Gson().fromJson(json, AuthUserDto.class);
    }

    @Test
    public void usesTheFullNameFromTheServerProfile() {
        DisplayNameSource source = new ProfileDisplayNameSource(() -> user(
                "{\"user_metadata\":{\"full_name\":\"Ana Reyes\",\"name\":\"Ana\"}}"));
        assertEquals("Trippings - Ana Reyes", source.calendarSummary("ana@example.com"));
    }

    @Test
    public void fallsBackToNameThenEmailLocalPart() {
        assertEquals("Trippings - Ana", new ProfileDisplayNameSource(() -> user(
                "{\"user_metadata\":{\"name\":\"Ana\"}}")).calendarSummary("x@example.com"));
        assertEquals("Trippings - ana.r", new ProfileDisplayNameSource(() -> user("{}"))
                .calendarSummary("ana.r@example.com"));
    }

    @Test
    public void aMissingProfileFallsBackToTheEmail() {
        assertEquals("Trippings - ana", new ProfileDisplayNameSource(() -> null)
                .calendarSummary("ana@example.com"));
    }

    @Test
    public void aFailingLookupNeverPropagates() {
        DisplayNameSource source = new ProfileDisplayNameSource(() -> {
            throw new IllegalStateException("boom");
        });
        assertEquals("Trippings - ana", source.calendarSummary("ana@example.com"));
        assertEquals("Trippings", source.calendarSummary(""));
    }
}
