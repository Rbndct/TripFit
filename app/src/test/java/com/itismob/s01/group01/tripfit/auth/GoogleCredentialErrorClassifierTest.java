package com.itismob.s01.group01.tripfit.auth;

import static org.junit.Assert.assertEquals;

import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialCustomException;
import androidx.credentials.exceptions.GetCredentialUnknownException;
import androidx.credentials.exceptions.NoCredentialException;

import org.junit.Test;

public class GoogleCredentialErrorClassifierTest {

    @Test
    public void cancellation_isCancelled() {
        assertEquals(GoogleCredentialErrorClassifier.Outcome.CANCELLED,
                GoogleCredentialErrorClassifier.classify(new GetCredentialCancellationException()));
    }

    @Test
    public void noCredential_isNoGoogleAccount() {
        assertEquals(GoogleCredentialErrorClassifier.Outcome.NO_GOOGLE_ACCOUNT,
                GoogleCredentialErrorClassifier.classify(new NoCredentialException()));
    }

    @Test
    public void unknownException_isFailed() {
        assertEquals(GoogleCredentialErrorClassifier.Outcome.FAILED,
                GoogleCredentialErrorClassifier.classify(new GetCredentialUnknownException()));
    }

    @Test
    public void customException_isFailed() {
        assertEquals(GoogleCredentialErrorClassifier.Outcome.FAILED,
                GoogleCredentialErrorClassifier.classify(
                        new GetCredentialCustomException("custom.type", "x")));
    }

    @Test
    public void nonCredentialThrowable_isFailed() {
        assertEquals(GoogleCredentialErrorClassifier.Outcome.FAILED,
                GoogleCredentialErrorClassifier.classify(new IllegalStateException("boom")));
    }

    @Test
    public void nullThrowable_isFailed() {
        assertEquals(GoogleCredentialErrorClassifier.Outcome.FAILED,
                GoogleCredentialErrorClassifier.classify(null));
    }
}
