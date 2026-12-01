package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;

/**
 * Wraps one provider request's callback so that it fires once, and so that a {@link #cancel()}
 * turns whatever the system answers afterwards (typically a cancellation error) into silence.
 * Plain Java: the cancel rules are unit-tested without Android.
 */
final class GoogleRequestGuard {

    private GoogleIdTokenProvider.Callback target;
    private Runnable abort;

    /** @param abort stops the system request (for example by cancelling its CancellationSignal) */
    GoogleRequestGuard(GoogleIdTokenProvider.Callback target, Runnable abort) {
        this.target = target;
        this.abort = abort;
    }

    /** The callback to hand to the system. */
    GoogleIdTokenProvider.Callback callback() {
        return new GoogleIdTokenProvider.Callback() {
            @Override
            public void onSuccess(String idToken, String rawNonce) {
                GoogleIdTokenProvider.Callback t = finish();
                if (t != null) {
                    t.onSuccess(idToken, rawNonce);
                }
            }

            @Override
            public void onCancelled() {
                GoogleIdTokenProvider.Callback t = finish();
                if (t != null) {
                    t.onCancelled();
                }
            }

            @Override
            public void onError(GoogleIdTokenProvider.ErrorKind kind) {
                GoogleIdTokenProvider.Callback t = finish();
                if (t != null) {
                    t.onError(kind);
                }
            }
        };
    }

    /** Aborts the request and reports it as cancelled, never as an error. No-op once finished. */
    void cancel() {
        Runnable toAbort;
        GoogleIdTokenProvider.Callback t;
        synchronized (this) {
            toAbort = abort;
            t = target;
            abort = null;
            target = null; // first: anything the abort provokes finds nobody to tell
        }
        if (t == null) {
            return;
        }
        if (toAbort != null) {
            toAbort.run();
        }
        t.onCancelled();
    }

    /** Claims the single delivery; null when it was already made or the request was cancelled. */
    @Nullable
    private synchronized GoogleIdTokenProvider.Callback finish() {
        GoogleIdTokenProvider.Callback t = target;
        target = null;
        abort = null;
        return t;
    }
}
