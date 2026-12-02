package com.itismob.s01.group01.tripfit.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GoogleErrorClassifierTest {

    private static String body(String reason) {
        return "{\"error\":{\"code\":403,\"message\":\"x\",\"errors\":[{\"domain\":\"usageLimits\","
                + "\"reason\":\"" + reason + "\"}]}}";
    }

    @Test
    public void readsTheFirstErrorReason() {
        assertEquals("rateLimitExceeded", GoogleErrorClassifier.reasonOf(body("rateLimitExceeded")));
    }

    @Test
    public void readsTheReasonFromDetailsToo() {
        String json = "{\"error\":{\"code\":403,\"status\":\"PERMISSION_DENIED\",\"details\":"
                + "[{\"@type\":\"x\",\"reason\":\"SERVICE_DISABLED\"}]}}";
        assertEquals("SERVICE_DISABLED", GoogleErrorClassifier.reasonOf(json));
    }

    @Test
    public void unreadableBodiesGiveAnEmptyReason() {
        for (String json : new String[]{null, "", "not json", "[]", "{}", "{\"error\":\"str\"}",
                "{\"error\":{\"errors\":[]}}"}) {
            assertEquals(String.valueOf(json), "", GoogleErrorClassifier.reasonOf(json));
        }
    }

    @Test
    public void classifiesStatusCodes() {
        assertEquals(CalendarSyncError.TOKEN_EXPIRED, GoogleErrorClassifier.classify(401, ""));
        assertEquals(CalendarSyncError.RATE_LIMITED, GoogleErrorClassifier.classify(429, ""));
        assertEquals(CalendarSyncError.SERVER, GoogleErrorClassifier.classify(500, ""));
        assertEquals(CalendarSyncError.SERVER, GoogleErrorClassifier.classify(503, ""));
        assertEquals(CalendarSyncError.UNKNOWN, GoogleErrorClassifier.classify(400, ""));
        assertEquals(CalendarSyncError.UNKNOWN, GoogleErrorClassifier.classify(302, ""));
    }

    @Test
    public void classifiesForbiddenByReason() {
        assertEquals(CalendarSyncError.API_NOT_ENABLED,
                GoogleErrorClassifier.classify(403, "accessNotConfigured"));
        assertEquals(CalendarSyncError.API_NOT_ENABLED,
                GoogleErrorClassifier.classify(403, "SERVICE_DISABLED"));
        assertEquals(CalendarSyncError.RATE_LIMITED,
                GoogleErrorClassifier.classify(403, "rateLimitExceeded"));
        assertEquals(CalendarSyncError.RATE_LIMITED,
                GoogleErrorClassifier.classify(403, "userRateLimitExceeded"));
        assertEquals(CalendarSyncError.RATE_LIMITED,
                GoogleErrorClassifier.classify(403, "dailyLimitExceeded"));
        assertEquals(CalendarSyncError.ACCESS_BLOCKED,
                GoogleErrorClassifier.classify(403, "forbidden"));
        assertEquals(CalendarSyncError.ACCESS_BLOCKED,
                GoogleErrorClassifier.classify(403, "insufficientPermissions"));
        assertEquals(CalendarSyncError.ACCESS_BLOCKED, GoogleErrorClassifier.classify(403, ""));
    }

    @Test
    public void onlyTransientFailuresAreRetried() {
        assertTrue(GoogleErrorClassifier.isRetryable(429, ""));
        assertTrue(GoogleErrorClassifier.isRetryable(500, ""));
        assertTrue(GoogleErrorClassifier.isRetryable(503, ""));
        assertTrue(GoogleErrorClassifier.isRetryable(403, "rateLimitExceeded"));
        assertTrue(GoogleErrorClassifier.isRetryable(403, "userRateLimitExceeded"));
        assertFalse(GoogleErrorClassifier.isRetryable(403, "dailyLimitExceeded"));
        assertFalse(GoogleErrorClassifier.isRetryable(403, "forbidden"));
        assertFalse(GoogleErrorClassifier.isRetryable(401, ""));
        assertFalse(GoogleErrorClassifier.isRetryable(400, ""));
        assertFalse(GoogleErrorClassifier.isRetryable(404, ""));
    }

    @Test
    public void goneMeansNotFoundOrGone() {
        assertTrue(GoogleErrorClassifier.isGone(404));
        assertTrue(GoogleErrorClassifier.isGone(410));
        assertFalse(GoogleErrorClassifier.isGone(403));
    }

    @Test
    public void backoffHonoursRetryAfterAndCapsIt() {
        assertEquals(2_000L, GoogleErrorClassifier.backoffMillis(0, 2));
        assertEquals(GoogleErrorClassifier.MAX_BACKOFF_MS, GoogleErrorClassifier.backoffMillis(0, 3600));
    }

    @Test
    public void backoffDoublesWithoutRetryAfter() {
        assertEquals(1_000L, GoogleErrorClassifier.backoffMillis(0, -1));
        assertEquals(2_000L, GoogleErrorClassifier.backoffMillis(1, -1));
        assertEquals(4_000L, GoogleErrorClassifier.backoffMillis(2, -1));
    }
}
