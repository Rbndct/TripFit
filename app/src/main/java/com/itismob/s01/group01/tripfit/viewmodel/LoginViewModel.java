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

    private final Supplier<AuthService> serviceSupplier;
    private AuthService service;
    private final MutableLiveData<UiState> state =
            new MutableLiveData<>(UiState.of(Mode.SIGN_IN, Status.IDLE));
    private final MutableLiveData<Event<Boolean>> navigateHome = new MutableLiveData<>();

    public LoginViewModel(AuthService service) {
        this(() -> service);
    }

    /** The supplier runs on the calling thread at the first valid submit, never at construction. */
    public LoginViewModel(Supplier<AuthService> serviceSupplier) {
        this.serviceSupplier = serviceSupplier;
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
