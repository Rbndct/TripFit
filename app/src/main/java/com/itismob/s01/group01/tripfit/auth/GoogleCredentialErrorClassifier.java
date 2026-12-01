package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.NoCredentialException;

/** Pure mapping from a Credential Manager failure to what the login screen does about it. */
final class GoogleCredentialErrorClassifier {

    enum Outcome { CANCELLED, NO_GOOGLE_ACCOUNT, FAILED }

    private GoogleCredentialErrorClassifier() {
    }

    static Outcome classify(@Nullable Throwable error) {
        if (error instanceof GetCredentialCancellationException) {
            return Outcome.CANCELLED; // the user closed the sheet: not an error, show nothing
        }
        if (error instanceof NoCredentialException) {
            return Outcome.NO_GOOGLE_ACCOUNT;
        }
        return Outcome.FAILED;
    }
}
