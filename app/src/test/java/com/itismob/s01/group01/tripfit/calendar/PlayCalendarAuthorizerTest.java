package com.itismob.s01.group01.tripfit.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.Collections;

import org.junit.Test;

/** The decision logic around Play services' authorize result; the Task plumbing needs a device. */
public class PlayCalendarAuthorizerTest {

    private static final class Recorder implements CalendarAuthorizer.Listener {
        String token;
        ConsentRequest consent;
        CalendarSyncError error;

        @Override
        public void onToken(String accessToken) {
            token = accessToken;
        }

        @Override
        public void onNeedsConsent(ConsentRequest request) {
            consent = request;
        }

        @Override
        public void onFailure(CalendarSyncError kind) {
            error = kind;
        }
    }

    @Test
    public void requestsOnlyTheAppCreatedScope() {
        assertEquals("https://www.googleapis.com/auth/calendar.app.created",
                PlayCalendarAuthorizer.SCOPE);
        assertEquals(Collections.singletonList(PlayCalendarAuthorizer.SCOPE),
                PlayCalendarAuthorizer.requestedScopeNames());
    }

    @Test
    public void aResolutionWinsOverAToken() {
        Recorder out = new Recorder();
        ConsentRequest consent = new ConsentRequest(null);
        PlayCalendarAuthorizer.interpret(consent, "tok", out);
        assertSame(consent, out.consent);
        assertNull(out.token);
    }

    @Test
    public void aTokenWithoutResolutionIsDelivered() {
        Recorder out = new Recorder();
        PlayCalendarAuthorizer.interpret(null, "tok", out);
        assertEquals("tok", out.token);
        assertNull(out.error);
    }

    @Test
    public void neitherTokenNorResolutionIsUnknown() {
        for (String empty : new String[]{null, ""}) {
            Recorder out = new Recorder();
            PlayCalendarAuthorizer.interpret(null, empty, out);
            assertEquals(CalendarSyncError.UNKNOWN, out.error);
            assertTrue(out.token == null && out.consent == null);
        }
    }
}
