package com.itismob.s01.group01.tripfit.auth;

/**
 * Asks the user to pick a Google account and returns an ID token bound to a fresh nonce. The real
 * one is {@link CredentialManagerGoogleIdTokenProvider}; the ViewModel and Espresso tests use
 * fakes. Exactly one callback method fires per request, on the main thread. Implementations
 * never log the token or the nonce.
 */
public interface GoogleIdTokenProvider {

    enum ErrorKind {
        /** No web client id in this build (blank {@code GOOGLE_WEB_CLIENT_ID}). */
        NOT_CONFIGURED,
        /** The device has no Google account the user can pick. */
        NO_GOOGLE_ACCOUNT,
        FAILED
    }

    interface Callback {
        /** @param rawNonce the RAW nonce, which Supabase needs; Google already got its hash */
        void onSuccess(String idToken, String rawNonce);

        /** The user dismissed the sheet. Not an error. */
        void onCancelled();

        void onError(ErrorKind kind);
    }

    void requestIdToken(Callback callback);

    /**
     * Abandons the request in flight, if any, and drops every reference to its callback and
     * context. The callback then gets {@link Callback#onCancelled()} at most once and never an
     * error or a result. Safe to call with nothing in flight, or twice.
     */
    void cancel();
}
