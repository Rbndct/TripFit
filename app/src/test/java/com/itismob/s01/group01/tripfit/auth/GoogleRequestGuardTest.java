package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** The cancel rules of a Credential Manager request, without needing Android. */
public class GoogleRequestGuardTest {

    private static final class Recorder implements GoogleIdTokenProvider.Callback {
        int successes;
        int cancels;
        int errors;
        GoogleIdTokenProvider.ErrorKind lastError;

        @Override
        public void onSuccess(String idToken, String rawNonce) {
            successes++;
        }

        @Override
        public void onCancelled() {
            cancels++;
        }

        @Override
        public void onError(GoogleIdTokenProvider.ErrorKind kind) {
            errors++;
            lastError = kind;
        }
    }

    private int aborts;
    private final Recorder target = new Recorder();
    private final GoogleRequestGuard guard = new GoogleRequestGuard(target, () -> aborts++);

    @Test
    public void passesTheFirstOutcomeThrough() {
        guard.callback().onSuccess("t", "n");

        assertEquals(1, target.successes);
    }

    @Test
    public void deliversExactlyOnce() {
        guard.callback().onError(GoogleIdTokenProvider.ErrorKind.FAILED);
        guard.callback().onError(GoogleIdTokenProvider.ErrorKind.NO_GOOGLE_ACCOUNT);
        guard.callback().onSuccess("t", "n");
        guard.callback().onCancelled();

        assertEquals(1, target.errors);
        assertEquals(GoogleIdTokenProvider.ErrorKind.FAILED, target.lastError);
        assertEquals(0, target.successes);
        assertEquals(0, target.cancels);
    }

    @Test
    public void cancel_abortsTheSystemRequestAndReportsCancelledNotAnError() {
        guard.cancel();

        assertEquals(1, aborts);
        assertEquals(1, target.cancels);
        assertEquals(0, target.errors);
    }

    @Test
    public void afterCancel_theSystemsLateErrorOrResultIsDropped() {
        guard.cancel();

        guard.callback().onError(GoogleIdTokenProvider.ErrorKind.FAILED);
        guard.callback().onSuccess("t", "n");
        guard.callback().onCancelled();

        assertEquals(0, target.errors);
        assertEquals(0, target.successes);
        assertEquals(1, target.cancels);
        assertNull(target.lastError);
    }

    @Test
    public void cancel_whenTheAbortRaisesTheErrorSynchronously_stillNoError() {
        GoogleRequestGuard[] holder = new GoogleRequestGuard[1];
        Recorder recorder = new Recorder();
        holder[0] = new GoogleRequestGuard(recorder,
                () -> holder[0].callback().onError(GoogleIdTokenProvider.ErrorKind.FAILED));

        holder[0].cancel();

        assertEquals(0, recorder.errors);
        assertEquals(1, recorder.cancels);
    }

    @Test
    public void cancel_afterDelivery_isANoOp() {
        guard.callback().onSuccess("t", "n");

        guard.cancel();

        assertEquals(0, aborts);
        assertEquals(0, target.cancels);
        assertEquals(1, target.successes);
    }

    @Test
    public void cancelTwice_abortsOnce() {
        guard.cancel();
        guard.cancel();

        assertEquals(1, aborts);
        assertEquals(1, target.cancels);
    }
}
