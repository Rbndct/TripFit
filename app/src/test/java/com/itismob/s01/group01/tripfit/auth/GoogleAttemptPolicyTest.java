package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;

import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialUnknownException;
import androidx.credentials.exceptions.NoCredentialException;

import org.junit.Test;

public class GoogleAttemptPolicyTest {

    private static GoogleAttemptPolicy.Decision decide(Throwable t) {
        return GoogleAttemptPolicy.afterFirstAttempt(GoogleCredentialErrorClassifier.classify(t));
    }

    @Test
    public void noCredential_retriesWithGoogleId() {
        assertEquals(GoogleAttemptPolicy.Decision.RETRY_WITH_GOOGLE_ID,
                decide(new NoCredentialException()));
    }

    @Test
    public void cancellation_isDoneNeverRetried() {
        assertEquals(GoogleAttemptPolicy.Decision.DONE,
                decide(new GetCredentialCancellationException()));
    }

    @Test
    public void otherErrors_failWithoutRetry() {
        assertEquals(GoogleAttemptPolicy.Decision.FAIL, decide(new GetCredentialUnknownException()));
        assertEquals(GoogleAttemptPolicy.Decision.FAIL, decide(new IllegalStateException()));
        assertEquals(GoogleAttemptPolicy.Decision.FAIL, decide(null));
    }

    @Test
    public void guardInteraction_cancelDuringFallback_abortsCurrentAttemptAndSilencesLateResult() {
        // Mirrors the provider: one guard, abort cancels whichever signal is current.
        final String[] current = {"first"};
        final java.util.List<String> aborted = new java.util.ArrayList<>();
        final int[] cancels = {0};
        final int[] others = {0};
        GoogleIdTokenProvider.Callback target = new GoogleIdTokenProvider.Callback() {
            @Override public void onSuccess(String t, String n) { others[0]++; }
            @Override public void onCancelled() { cancels[0]++; }
            @Override public void onError(GoogleIdTokenProvider.ErrorKind k) { others[0]++; }
        };
        GoogleRequestGuard guard = new GoogleRequestGuard(target, () -> aborted.add(current[0]));

        // first attempt fails with NoCredential -> retry, swapping the tracked signal
        assertEquals(GoogleAttemptPolicy.Decision.RETRY_WITH_GOOGLE_ID, decide(new NoCredentialException()));
        current[0] = "fallback";
        guard.cancel();
        // the system's late answers for the fallback are ignored
        guard.callback().onError(GoogleIdTokenProvider.ErrorKind.NO_GOOGLE_ACCOUNT);
        guard.callback().onSuccess("t", "n");

        assertEquals(java.util.Collections.singletonList("fallback"), aborted);
        assertEquals(1, cancels[0]);
        assertEquals(0, others[0]);
    }

    @Test
    public void guardInteraction_fallbackNoCredential_reportsNoGoogleAccountOnce() {
        final GoogleIdTokenProvider.ErrorKind[] seen = new GoogleIdTokenProvider.ErrorKind[1];
        final int[] calls = {0};
        GoogleIdTokenProvider.Callback target = new GoogleIdTokenProvider.Callback() {
            @Override public void onSuccess(String t, String n) { calls[0]++; }
            @Override public void onCancelled() { calls[0]++; }
            @Override public void onError(GoogleIdTokenProvider.ErrorKind k) { calls[0]++; seen[0] = k; }
        };
        GoogleRequestGuard guard = new GoogleRequestGuard(target, () -> { });
        // attempt 1 produced RETRY (no terminal callback); attempt 2 also NoCredential
        guard.callback().onError(GoogleIdTokenProvider.ErrorKind.NO_GOOGLE_ACCOUNT);
        guard.callback().onError(GoogleIdTokenProvider.ErrorKind.NO_GOOGLE_ACCOUNT);

        assertEquals(1, calls[0]);
        assertEquals(GoogleIdTokenProvider.ErrorKind.NO_GOOGLE_ACCOUNT, seen[0]);
    }
}
