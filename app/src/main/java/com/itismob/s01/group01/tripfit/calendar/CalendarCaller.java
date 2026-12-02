package com.itismob.s01.group01.tripfit.calendar;

import androidx.annotation.Nullable;

import java.io.IOException;

import okhttp3.ResponseBody;
import okio.BufferedSource;
import retrofit2.Call;
import retrofit2.Response;

/**
 * Runs the calls of one sync: adds the bearer token, reauthorizes once on 401 and replays, and
 * waits and retries transient failures (429, 5xx, per-second rate limits) up to three tries,
 * honouring Retry-After. Anything else comes back as a {@link Reply} for the caller to judge.
 * {@link #sendOnce} is for calls that must not be repeated (creating a calendar): no waiting
 * and retrying on 429 or 5xx. Before every request it checks the user is still signed in.
 * One instance per sync (it remembers the current token and whether it already reauthorized).
 * Never logs; exceptions carry only a {@link CalendarSyncError}.
 */
final class CalendarCaller {

    /** Builds a fresh call with the given {@code Authorization} header value. */
    interface Request<T> {
        Call<T> build(String bearer);
    }

    /** A response that was not retried away. {@code body} is set when {@link #isOk}. */
    static final class Reply<T> {
        final int code;
        @Nullable
        final T body;
        final String reason;

        Reply(int code, @Nullable T body, String reason) {
            this.code = code;
            this.body = body;
            this.reason = reason;
        }

        boolean isOk() {
            return code >= 200 && code < 300;
        }

        /** Throws the error kind for a failed reply; returns it unchanged when it succeeded. */
        Reply<T> orThrow() throws CalendarSyncException {
            if (!isOk()) {
                throw new CalendarSyncException(GoogleErrorClassifier.classify(code, reason));
            }
            return this;
        }
    }

    static final int MAX_TRIES = 3;
    static final long MAX_ERROR_BYTES = 8 * 1024;

    private final CalendarTokenSource tokens;
    private final Sleeper sleeper;
    @Nullable
    private String token;
    private boolean reauthorized;

    CalendarCaller(CalendarTokenSource tokens, Sleeper sleeper) {
        this.tokens = tokens;
        this.sleeper = sleeper;
    }

    <T> Reply<T> send(Request<T> request) throws CalendarSyncException {
        return send(request, true);
    }

    /** Like {@link #send} but a 429 or 5xx comes back as the failure: the call may have worked. */
    <T> Reply<T> sendOnce(Request<T> request) throws CalendarSyncException {
        return send(request, false);
    }

    private <T> Reply<T> send(Request<T> request, boolean retryServerSide)
            throws CalendarSyncException {
        if (token == null) {
            token = tokens.current();
        }
        int tries = 0;
        while (true) {
            tokens.ensureActive();
            Response<T> response = execute(request.build("Bearer " + token));
            if (response.isSuccessful()) {
                return new Reply<>(response.code(), response.body(), "");
            }
            int code = response.code();
            String reason = GoogleErrorClassifier.reasonOf(errorText(response.errorBody()));
            if (code == 401) {
                reauthorize();
            } else if (mayRetry(code, reason, retryServerSide)) {
                tries++;
                if (tries >= MAX_TRIES) {
                    throw new CalendarSyncException(GoogleErrorClassifier.classify(code, reason));
                }
                pause(tries - 1, retryAfterSeconds(response));
            } else {
                return new Reply<>(code, null, reason);
            }
        }
    }

    private static boolean mayRetry(int code, String reason, boolean retryServerSide) {
        return GoogleErrorClassifier.isRetryable(code, reason)
                && (retryServerSide || (code != 429 && code < 500));
    }

    private void reauthorize() throws CalendarSyncException {
        if (reauthorized) {
            throw new CalendarSyncException(CalendarSyncError.TOKEN_EXPIRED);
        }
        reauthorized = true;
        token = tokens.reauthorize(token);
    }

    private void pause(int attempt, long retryAfterSec) throws CalendarSyncException {
        try {
            sleeper.sleep(GoogleErrorClassifier.backoffMillis(attempt, retryAfterSec));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CalendarSyncException(CalendarSyncError.UNKNOWN);
        }
    }

    private static <T> Response<T> execute(Call<T> call) throws CalendarSyncException {
        try {
            return call.execute();
        } catch (ResponseTooLargeException e) {
            throw new CalendarSyncException(CalendarSyncError.UNKNOWN);
        } catch (IOException e) {
            throw new CalendarSyncException(CalendarSyncError.OFFLINE);
        } catch (RuntimeException e) {
            throw new CalendarSyncException(CalendarSyncError.UNKNOWN); // unreadable body
        }
    }

    static String errorText(@Nullable ResponseBody body) {
        if (body == null) {
            return "";
        }
        try (ResponseBody closing = body) {
            BufferedSource source = closing.source();
            source.request(MAX_ERROR_BYTES);
            return source.getBuffer().readUtf8(Math.min(source.getBuffer().size(), MAX_ERROR_BYTES));
        } catch (IOException e) {
            return "";
        }
    }

    private static long retryAfterSeconds(Response<?> response) {
        String header = response.headers().get("Retry-After");
        try {
            return header == null ? -1 : Math.max(0, Long.parseLong(header.trim()));
        } catch (NumberFormatException e) {
            return -1; // an HTTP date: use the normal backoff
        }
    }
}
