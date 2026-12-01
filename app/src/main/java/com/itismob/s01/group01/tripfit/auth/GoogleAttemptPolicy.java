package com.itismob.s01.group01.tripfit.auth;

/**
 * Decides what to do after the first Credential Manager attempt (the "Sign in with Google"
 * button option). Older Google Play services cannot parse that option and answer
 * NoCredentialException, so exactly that outcome earns one retry with the classic Google ID
 * option. Plain Java so it is unit-tested without Android.
 */
final class GoogleAttemptPolicy {

    enum Decision {
        /** The user cancelled: report cancelled, no error. */
        DONE,
        /** Try once more with the Google ID option, same nonce. */
        RETRY_WITH_GOOGLE_ID,
        /** Report an error. */
        FAIL
    }

    private GoogleAttemptPolicy() {
    }

    static Decision afterFirstAttempt(GoogleCredentialErrorClassifier.Outcome outcome) {
        switch (outcome) {
            case CANCELLED:
                return Decision.DONE;
            case NO_GOOGLE_ACCOUNT:
                return Decision.RETRY_WITH_GOOGLE_ID;
            case FAILED:
            default:
                return Decision.FAIL;
        }
    }
}
