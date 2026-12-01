package com.itismob.s01.group01.tripfit.auth;

import android.content.Context;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CredentialOption;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialException;
import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;

/**
 * Credential Manager "Sign in with Google" button flow, with one fallback to the Google ID option
 * when old Play services answers NoCredentialException (see {@link GoogleAttemptPolicy}). It needs an Activity context to show the
 * sheet, so build one per click and do not keep it. Callbacks arrive on the main thread.
 */
public final class CredentialManagerGoogleIdTokenProvider implements GoogleIdTokenProvider {

    private Context context; // dropped by cancel() so a finished screen is not kept alive
    private final String serverClientId;
    private GoogleRequestGuard inFlight;
    private CancellationSignal currentSignal; // the attempt in flight (first or fallback)

    /** @param serverClientId the Google WEB client id (not the Android one); blank means not configured */
    public CredentialManagerGoogleIdTokenProvider(Context context, String serverClientId) {
        this.context = context;
        this.serverClientId = serverClientId == null ? "" : serverClientId.trim();
    }

    @Override
    public void requestIdToken(Callback target) {
        Context activityContext = context;
        if (serverClientId.isEmpty()) {
            target.onError(ErrorKind.NOT_CONFIGURED);
            return;
        }
        if (activityContext == null) {
            target.onError(ErrorKind.FAILED); // cancelled earlier: build a new provider per request
            return;
        }
        GoogleRequestGuard guard = new GoogleRequestGuard(target, this::cancelCurrentSignal);
        inFlight = guard;
        String rawNonce = GoogleNonce.newRaw();
        try {
            attempt(activityContext, guard, rawNonce, false);
        } catch (RuntimeException e) {
            guard.callback().onError(ErrorKind.FAILED);
        }
    }

    /**
     * One Credential Manager call. The first uses the button option; if the device's Play services
     * is too old for it (NoCredentialException), a single retry uses the Google ID option with the
     * same nonce.
     */
    private void attempt(Context activityContext, GoogleRequestGuard guard, String rawNonce,
                         boolean isFallback) {
        Callback callback = guard.callback();
        String hashedNonce = GoogleNonce.sha256Hex(rawNonce);
        CredentialOption option;
        if (isFallback) {
            option = new GetGoogleIdOption.Builder()
                    .setServerClientId(serverClientId)
                    .setFilterByAuthorizedAccounts(false)
                    .setAutoSelectEnabled(false)
                    .setNonce(hashedNonce)
                    .build();
        } else {
            option = new GetSignInWithGoogleOption.Builder(serverClientId)
                    .setNonce(hashedNonce)
                    .build();
        }
        GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(option)
                .build();
        CancellationSignal signal = new CancellationSignal();
        currentSignal = signal; // cancel() must reach whichever attempt is in flight
        CredentialManager.create(activityContext).getCredentialAsync(activityContext, request,
                signal, ContextCompat.getMainExecutor(activityContext),
                new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    @Override
                    public void onResult(GetCredentialResponse response) {
                        deliver(response.getCredential(), rawNonce, callback);
                    }

                    @Override
                    public void onError(@NonNull GetCredentialException e) {
                        GoogleCredentialErrorClassifier.Outcome outcome =
                                GoogleCredentialErrorClassifier.classify(e);
                        if (!isFallback && inFlight == guard && GoogleAttemptPolicy
                                .afterFirstAttempt(outcome)
                                == GoogleAttemptPolicy.Decision.RETRY_WITH_GOOGLE_ID) {
                            try {
                                attempt(activityContext, guard, rawNonce, true);
                            } catch (RuntimeException re) {
                                callback.onError(ErrorKind.FAILED);
                            }
                            return;
                        }
                        switch (outcome) {
                            case CANCELLED:
                                callback.onCancelled();
                                break;
                            case NO_GOOGLE_ACCOUNT:
                                callback.onError(ErrorKind.NO_GOOGLE_ACCOUNT);
                                break;
                            case FAILED:
                            default:
                                callback.onError(ErrorKind.FAILED);
                                break;
                        }
                    }
                });
    }

    private void cancelCurrentSignal() {
        CancellationSignal signal = currentSignal;
        currentSignal = null;
        if (signal != null) {
            signal.cancel();
        }
    }

    @Override
    public void cancel() {
        GoogleRequestGuard guard = inFlight;
        inFlight = null;
        context = null;
        if (guard != null) {
            guard.cancel();
        }
    }

    private static void deliver(Credential credential, String rawNonce, Callback callback) {
        if (credential instanceof CustomCredential
                && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(credential.getType())) {
            try {
                String idToken = GoogleIdTokenCredential
                        .createFrom(((CustomCredential) credential).getData()).getIdToken();
                callback.onSuccess(idToken, rawNonce);
                return;
            } catch (Exception e) {
                // createFrom throws GoogleIdTokenParsingException without declaring it (Kotlin), so
                // Java can only catch Exception. Fall through: an unreadable token is a failure, and its text is never logged
            }
        }
        callback.onError(ErrorKind.FAILED);
    }
}
