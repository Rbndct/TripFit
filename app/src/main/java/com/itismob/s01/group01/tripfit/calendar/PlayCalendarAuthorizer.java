package com.itismob.s01.group01.tripfit.calendar;

import android.accounts.Account;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import androidx.annotation.Nullable;

import com.google.android.gms.auth.api.identity.AuthorizationClient;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.ClearTokenRequest;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.Scope;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * {@link CalendarAuthorizer} over Play services' Identity AuthorizationClient, asking only for
 * the {@code calendar.app.created} scope (calendars this app creates). No offline access and no
 * server auth code: the access token is short-lived and used in memory only.
 */
public final class PlayCalendarAuthorizer implements CalendarAuthorizer {

    static final String SCOPE = "https://www.googleapis.com/auth/calendar.app.created";
    private static final String GOOGLE_ACCOUNT_TYPE = "com.google";

    private final Context context;

    public PlayCalendarAuthorizer(Context context) {
        this.context = context.getApplicationContext();
    }

    static List<String> requestedScopeNames() {
        return Collections.singletonList(SCOPE);
    }

    @Override
    public void authorize(String email, @Nullable String staleToken, Listener listener) {
        try {
            AuthorizationClient client = Identity.getAuthorizationClient(context);
            if (staleToken == null) {
                request(client, email, listener);
            } else {
                client.clearToken(ClearTokenRequest.builder().setToken(staleToken).build())
                        .addOnCompleteListener(task -> request(client, email, listener));
            }
        } catch (RuntimeException e) {
            listener.onFailure(PlayAuthErrors.map(e));
        }
    }

    @Override
    public void revoke(String token) {
        Identity.getAuthorizationClient(context)
                .clearToken(ClearTokenRequest.builder().setToken(token).build());
    }

    private static void request(AuthorizationClient client, String email, Listener listener) {
        List<Scope> scopes = new ArrayList<>();
        for (String name : requestedScopeNames()) {
            scopes.add(new Scope(name));
        }
        AuthorizationRequest request = AuthorizationRequest.builder()
                .setRequestedScopes(scopes)
                .setAccount(new Account(email, GOOGLE_ACCOUNT_TYPE))
                .build();
        client.authorize(request)
                .addOnSuccessListener(result -> deliver(result, listener))
                .addOnFailureListener(error -> listener.onFailure(PlayAuthErrors.map(error)));
    }

    @Override
    public void resultFromIntent(@Nullable Intent data, Listener listener) {
        try {
            AuthorizationResult result = Identity.getAuthorizationClient(context)
                    .getAuthorizationResultFromIntent(data);
            deliver(result, listener);
        } catch (ApiException | RuntimeException e) {
            listener.onFailure(PlayAuthErrors.map(e));
        }
    }

    private static void deliver(AuthorizationResult result, Listener listener) {
        ConsentRequest consent = null;
        PendingIntent pending = result.getPendingIntent();
        if (result.hasResolution() && pending != null) {
            consent = new ConsentRequest(pending.getIntentSender());
        }
        interpret(consent, result.getAccessToken(), listener);
    }

    /** A consent request wins; otherwise a non-empty token; otherwise it is an unknown failure. */
    static void interpret(@Nullable ConsentRequest consent, @Nullable String token,
                          Listener listener) {
        if (consent != null) {
            listener.onNeedsConsent(consent);
        } else if (token != null && !token.isEmpty()) {
            listener.onToken(token);
        } else {
            listener.onFailure(CalendarSyncError.UNKNOWN);
        }
    }
}
