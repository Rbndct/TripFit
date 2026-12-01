package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;

/**
 * What the login screen needs from authentication. {@link AuthRepository} is the real one; the
 * ViewModel and Espresso tests use fakes. Callbacks usually arrive on the main thread, but the
 * ViewModel does not rely on it.
 */
public interface AuthService {

    void signIn(String email, String password, @Nullable AuthResult.Callback<Session> callback);

    /** Google sign-in: exchanges a Google ID token and the RAW nonce for a session. */
    void signInWithIdToken(String idToken, String rawNonce, @Nullable AuthResult.Callback<Session> callback);

    void signUp(String email, String password,
                @Nullable AuthResult.Callback<AuthRepository.SignUpOutcome> callback);
}
