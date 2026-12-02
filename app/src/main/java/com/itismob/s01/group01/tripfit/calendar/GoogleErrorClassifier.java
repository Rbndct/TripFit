package com.itismob.s01.group01.tripfit.calendar;

import androidx.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Turns Google API status codes and error bodies into {@link CalendarSyncError}. Pure. */
public final class GoogleErrorClassifier {

    static final long MAX_BACKOFF_MS = 30_000L;
    private static final long BASE_BACKOFF_MS = 1_000L;

    private GoogleErrorClassifier() {
    }

    /** The first {@code reason} in the error body ("" when there is none or it is unreadable). */
    public static String reasonOf(@Nullable String body) {
        if (body == null || body.isEmpty()) {
            return "";
        }
        try {
            JsonElement root = JsonParser.parseString(body);
            JsonObject error = root.isJsonObject() && root.getAsJsonObject().get("error") != null
                    && root.getAsJsonObject().get("error").isJsonObject()
                    ? root.getAsJsonObject().getAsJsonObject("error") : null;
            if (error == null) {
                return "";
            }
            String reason = firstReason(error.get("errors"));
            return reason.isEmpty() ? firstReason(error.get("details")) : reason;
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static String firstReason(@Nullable JsonElement list) {
        if (list == null || !list.isJsonArray()) {
            return "";
        }
        JsonArray array = list.getAsJsonArray();
        for (JsonElement item : array) {
            if (item.isJsonObject() && item.getAsJsonObject().has("reason")
                    && item.getAsJsonObject().get("reason").isJsonPrimitive()) {
                return item.getAsJsonObject().get("reason").getAsString();
            }
        }
        return "";
    }

    public static CalendarSyncError classify(int code, String reason) {
        if (code == 401) {
            return CalendarSyncError.TOKEN_EXPIRED;
        }
        if (code == 403) {
            return classifyForbidden(reason);
        }
        if (code == 429) {
            return CalendarSyncError.RATE_LIMITED;
        }
        if (code >= 500 && code < 600) {
            return CalendarSyncError.SERVER;
        }
        return CalendarSyncError.UNKNOWN;
    }

    private static CalendarSyncError classifyForbidden(String reason) {
        if ("accessNotConfigured".equals(reason) || "SERVICE_DISABLED".equals(reason)) {
            return CalendarSyncError.API_NOT_ENABLED;
        }
        if (isRateReason(reason) || "dailyLimitExceeded".equals(reason)) {
            return CalendarSyncError.RATE_LIMITED;
        }
        return CalendarSyncError.ACCESS_BLOCKED;
    }

    private static boolean isRateReason(String reason) {
        return "rateLimitExceeded".equals(reason) || "userRateLimitExceeded".equals(reason);
    }

    /** True when waiting and trying again can help: 429, 5xx and 403 per-second rate limits. */
    public static boolean isRetryable(int code, String reason) {
        return code == 429 || code >= 500 && code < 600 || code == 403 && isRateReason(reason);
    }

    /** 404 or 410: the calendar (or event) no longer exists. */
    public static boolean isGone(int code) {
        return code == 404 || code == 410;
    }

    /**
     * Wait before retry number {@code attempt} (0-based). A Retry-After of {@code retryAfterSec}
     * (negative when absent) wins, otherwise 1 s, 2 s, 4 s; never more than 30 s.
     */
    public static long backoffMillis(int attempt, long retryAfterSec) {
        long wanted = retryAfterSec >= 0 ? retryAfterSec * 1000L : BASE_BACKOFF_MS << attempt;
        return Math.min(wanted, MAX_BACKOFF_MS);
    }
}
