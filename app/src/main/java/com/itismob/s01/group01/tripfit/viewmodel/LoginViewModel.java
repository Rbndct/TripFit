package com.itismob.s01.group01.tripfit.viewmodel;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.itismob.s01.group01.tripfit.auth.AuthError;
import com.itismob.s01.group01.tripfit.auth.AuthFailure;
import com.itismob.s01.group01.tripfit.auth.AuthFormRules;
import com.itismob.s01.group01.tripfit.auth.AuthFormRules.EmailCheck;
import com.itismob.s01.group01.tripfit.auth.AuthFormRules.PasswordCheck;
import com.itismob.s01.group01.tripfit.auth.AuthRepository.SignUpOutcome;
import com.itismob.s01.group01.tripfit.auth.AuthResult;
import com.itismob.s01.group01.tripfit.auth.AuthService;
import com.itismob.s01.group01.tripfit.auth.GoogleIdTokenProvider;

import java.util.function.Supplier;

/**
 * State holder for the login screen. It survives rotation, so the mode and any error persist.
 * The password is only ever a method argument here: it is never stored, put in state, or captured
 * by the callback handed to the service.
 */
public class LoginViewModel extends ViewModel {

    public enum Mode { SIGN_IN, SIGN_UP }

    public enum Status { IDLE, LOADING, ERROR, CHECK_EMAIL, SUCCESS }

    /** Immutable snapshot the screen renders. Holds no user-typed text. */
    public static final class UiState {
        private final Mode mode;
        private final Status status;
        private final AuthError error;
        private final EmailCheck emailCheck;
        private final PasswordCheck passwordCheck;

        private UiState(Mode mode, Status status, @Nullable AuthError error,
                        EmailCheck emailCheck, PasswordCheck passwordCheck) {
            this.mode = mode;
            this.status = status;
            this.error = error;
            this.emailCheck = emailCheck;
            this.passwordCheck = passwordCheck;
        }

        private static UiState of(Mode mode, Status status) {
            return new UiState(mode, status, null, EmailCheck.VALID, PasswordCheck.VALID);
        }

        public Mode getMode() {
            return mode;
        }

        public Status getStatus() {
            return status;
        }

        /** Non-null only when {@link #getStatus()} is {@link Status#ERROR}. */
        @Nullable
        public AuthError getError() {
            return error;
        }

        /** {@link EmailCheck#VALID} means "no field error to show". */
        public EmailCheck getEmailCheck() {
            return emailCheck;
        }

        /** {@link PasswordCheck#VALID} means "no field error to show". */
        public PasswordCheck getPasswordCheck() {
            return passwordCheck;
        }

        public boolean isLoading() {
            return status == Status.LOADING;
        }

        private boolean hasFieldErrors() {
            return emailCheck != EmailCheck.VALID || passwordCheck != PasswordCheck.VALID;
        }

        @NonNull
        @Override
        public String toString() {
            return "UiState{" + mode + ", " + status + ", " + error + "}";
        }
    }

    /** Longest LOADING may last while waiting for the Google sheet (or for it to never answer). */
    static final long GOOGLE_REQUEST_TIMEOUT_MS = 120_000L;

    /** Runs a task later on the main thread; tests inject one that never sleeps. */
    interface Scheduler {
        /** @return a handle that cancels the task when run */
        Runnable schedule(Runnable task, long delayMs);
    }

    private final Supplier<AuthService> serviceSupplier;
    private final Scheduler scheduler;
    private AuthService service;
    /** Cancels the provider request in flight; null whenever none is. It is never the provider itself. */
    private Runnable googleCanceller;
    private Runnable googleWatchdogCancel;
    /** Bumped whenever a Google request ends or is abandoned, so a late answer is recognised and dropped. */
    private int googleRequestId;
    private final MutableLiveData<UiState> state =
            new MutableLiveData<>(UiState.of(Mode.SIGN_IN, Status.IDLE));
    private final MutableLiveData<Event<Boolean>> navigateHome = new MutableLiveData<>();

    public LoginViewModel(AuthService service) {
        this(() -> service);
    }

    /** The supplier runs on the calling thread at the first valid submit, never at construction. */
    public LoginViewModel(Supplier<AuthService> serviceSupplier) {
        this(serviceSupplier, new MainHandlerScheduler());
    }

    LoginViewModel(Supplier<AuthService> serviceSupplier, Scheduler scheduler) {
        this.serviceSupplier = serviceSupplier;
        this.scheduler = scheduler;
    }

    private AuthService service() {
        if (service == null) {
            service = serviceSupplier.get();
        }
        return service;
    }

    public LiveData<UiState> getState() {
        return state;
    }

    /** Fires once when the user is signed in and Home should open. */
    public LiveData<Event<Boolean>> getNavigateHome() {
        return navigateHome;
    }

    /** Switches form mode and clears any error or notice. Ignored while a request is running. */
    public void setMode(Mode mode) {
        UiState current = current();
        boolean nothingToChange = current.mode == mode && current.status == Status.IDLE
                && !current.hasFieldErrors();
        if (current.isLoading() || nothingToChange) {
            return;
        }
        state.setValue(UiState.of(mode, Status.IDLE));
    }

    /**
     * Validates, then signs in or signs up depending on the mode. Invalid input only produces
     * field errors and never reaches the service; a call during a running request is ignored.
     */
    public void submit(@Nullable String email, @Nullable String password) {
        UiState current = current();
        if (current.isLoading()) {
            return;
        }
        Mode mode = current.mode;
        EmailCheck emailCheck = AuthFormRules.validateEmail(email);
        PasswordCheck passwordCheck =
                AuthFormRules.validatePassword(password, mode == Mode.SIGN_UP);
        if (emailCheck != EmailCheck.VALID || passwordCheck != PasswordCheck.VALID) {
            state.setValue(new UiState(mode, Status.IDLE, null, emailCheck, passwordCheck));
            return;
        }
        state.setValue(UiState.of(mode, Status.LOADING));
        String cleanEmail = AuthFormRules.normalizeEmail(email);
        // The callbacks capture only `mode`, never the password.
        if (mode == Mode.SIGN_IN) {
            service().signIn(cleanEmail, password, result -> finish(mode, result, true));
        } else {
            service().signUp(cleanEmail, password, result -> finishSignUp(mode, result));
        }
    }

    /**
     * Google sign-in. The provider is handed in per click and never stored: it may wrap the
     * Activity. Only a way to cancel it is kept, and only while its request is in flight. LOADING
     * covers the account sheet and the token exchange; closing the sheet returns silently to IDLE,
     * and so does {@link #GOOGLE_REQUEST_TIMEOUT_MS} if the system never answers. A call during a
     * running request is ignored.
     */
    public void signInWithGoogle(GoogleIdTokenProvider provider) {
        UiState current = current();
        if (current.isLoading()) {
            return;
        }
        Mode mode = current.mode;
        int requestId = ++googleRequestId;
        googleCanceller = provider::cancel;
        state.setValue(UiState.of(mode, Status.LOADING));
        googleWatchdogCancel = scheduler.schedule(() -> {
            if (requestId == googleRequestId && googleCanceller != null) {
                abandonGoogleRequest(); // the sheet never answered: give the screen back
                state.setValue(UiState.of(mode, Status.IDLE));
            }
        }, GOOGLE_REQUEST_TIMEOUT_MS);
        provider.requestIdToken(new GoogleIdTokenProvider.Callback() {
            @Override
            public void onSuccess(String idToken, String rawNonce) {
                if (!endGoogleRequest(requestId)) {
                    return;
                }
                service().signInWithIdToken(idToken, rawNonce,
                        result -> finish(mode, result, true));
            }

            @Override
            public void onCancelled() {
                if (endGoogleRequest(requestId)) {
                    state.postValue(UiState.of(mode, Status.IDLE));
                }
            }

            @Override
            public void onError(GoogleIdTokenProvider.ErrorKind kind) {
                if (endGoogleRequest(requestId)) {
                    state.postValue(new UiState(mode, Status.ERROR, googleError(kind),
                            EmailCheck.VALID, PasswordCheck.VALID));
                }
            }
        });
    }

    /**
     * The screen is closing for good: stop the account sheet and forget the request, so nothing
     * answers into a dead screen and LOADING cannot stay on. A rotation must NOT call this (the
     * request survives it). No-op once the token has been handed on for exchange.
     */
    public void cancelGoogleSignIn() {
        if (googleCanceller == null) {
            return;
        }
        Mode mode = current().mode;
        abandonGoogleRequest();
        state.setValue(UiState.of(mode, Status.IDLE));
    }

    @Override
    protected void onCleared() {
        if (googleCanceller != null) {
            abandonGoogleRequest();
        }
    }

    /** Stops the provider and the watchdog and invalidates the request's callbacks. */
    private void abandonGoogleRequest() {
        Runnable canceller = googleCanceller;
        googleRequestId++;
        clearGoogleRequest();
        if (canceller != null) {
            canceller.run();
        }
    }

    /** Claims the provider's one answer; false when the request was abandoned meanwhile. */
    private boolean endGoogleRequest(int requestId) {
        if (requestId != googleRequestId || googleCanceller == null) {
            return false;
        }
        clearGoogleRequest();
        return true;
    }

    private void clearGoogleRequest() {
        googleCanceller = null;
        if (googleWatchdogCancel != null) {
            googleWatchdogCancel.run();
            googleWatchdogCancel = null;
        }
    }

    private static AuthError googleError(GoogleIdTokenProvider.ErrorKind kind) {
        return kind == GoogleIdTokenProvider.ErrorKind.NO_GOOGLE_ACCOUNT
                ? AuthError.NO_GOOGLE_ACCOUNT : AuthError.GOOGLE_UNAVAILABLE;
    }

    // The two methods below run in the service callback, which may be on any thread, so they
    // publish with postValue (setValue would throw off the main thread). Everything else here
    // is called from the UI and uses setValue.
    private void finishSignUp(Mode mode, AuthResult<SignUpOutcome> result) {
        SignUpOutcome outcome = result.getData();
        if (result.isSuccess() && outcome != null && outcome.isCheckEmail()) {
            state.postValue(UiState.of(mode, Status.CHECK_EMAIL));
            return;
        }
        finish(mode, result, outcome != null);
    }

    /** @param hasOutcome false when a "successful" result carried no payload, which is a bug upstream */
    private void finish(Mode mode, AuthResult<?> result, boolean hasOutcome) {
        if (result.isSuccess() && hasOutcome) {
            state.postValue(UiState.of(mode, Status.SUCCESS));
            navigateHome.postValue(new Event<>(Boolean.TRUE));
            return;
        }
        AuthFailure failure = result.getFailure();
        AuthError error = failure == null ? AuthError.UNKNOWN : failure.getError();
        state.postValue(new UiState(mode, Status.ERROR, error,
                EmailCheck.VALID, PasswordCheck.VALID));
    }

    private UiState current() {
        UiState value = state.getValue();
        return value == null ? UiState.of(Mode.SIGN_IN, Status.IDLE) : value;
    }

    public static class Factory implements ViewModelProvider.Factory {
        private final Supplier<AuthService> serviceSupplier;

        /** The supplier is called at the first valid submit, so the auth stack is not built in onCreate. */
        public Factory(Supplier<AuthService> serviceSupplier) {
            this.serviceSupplier = serviceSupplier;
        }

        @NonNull
        @SuppressWarnings("unchecked")
        @Override
        public <T extends ViewModel> T create(@NonNull Class<T> modelClass) {
            return (T) new LoginViewModel(serviceSupplier);
        }
    }
}
