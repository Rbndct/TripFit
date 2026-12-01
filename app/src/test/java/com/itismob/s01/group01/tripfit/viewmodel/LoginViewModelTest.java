package com.itismob.s01.group01.tripfit.viewmodel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.arch.core.executor.ArchTaskExecutor;
import androidx.arch.core.executor.TaskExecutor;
import androidx.lifecycle.LiveData;

import com.itismob.s01.group01.tripfit.auth.AuthError;
import com.itismob.s01.group01.tripfit.auth.AuthFormRules;
import com.itismob.s01.group01.tripfit.auth.AuthRepository.SignUpOutcome;
import com.itismob.s01.group01.tripfit.auth.AuthResult;
import com.itismob.s01.group01.tripfit.auth.AuthService;
import com.itismob.s01.group01.tripfit.auth.Session;
import com.itismob.s01.group01.tripfit.viewmodel.LoginViewModel.Mode;
import com.itismob.s01.group01.tripfit.viewmodel.LoginViewModel.Status;
import com.itismob.s01.group01.tripfit.viewmodel.LoginViewModel.UiState;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class LoginViewModelTest {

    private static final String EMAIL = "traveler@example.com";
    private static final String PASSWORD = "S3cret-Passw0rd!";

    @Rule
    public final MainThreadRule mainThread = new MainThreadRule();

    private FakeAuthService service;
    private LoginViewModel viewModel;
    private final List<Status> statuses = new ArrayList<>();

    /** Holds callbacks so a test decides when (and how) each call finishes. */
    private static final class FakeAuthService implements AuthService {
        int signInCalls;
        int signUpCalls;
        String lastEmail;
        AuthResult.Callback<Session> signInCallback;
        AuthResult.Callback<SignUpOutcome> signUpCallback;

        @Override
        public void signIn(String email, String password, AuthResult.Callback<Session> callback) {
            signInCalls++;
            lastEmail = email;
            signInCallback = callback;
        }

        @Override
        public void signUp(String email, String password,
                           AuthResult.Callback<SignUpOutcome> callback) {
            signUpCalls++;
            lastEmail = email;
            signUpCallback = callback;
        }
    }

    private static Session session() {
        return new Session("access", "refresh", 9_999_999_999L, "user-1", EMAIL);
    }

    @Before
    public void setUp() {
        service = new FakeAuthService();
        viewModel = new LoginViewModel(service);
        viewModel.getState().observeForever(state -> statuses.add(state.getStatus()));
    }

    private UiState state() {
        return viewModel.getState().getValue();
    }

    @Test
    public void initialState_isIdleSignIn() {
        assertEquals(Status.IDLE, state().getStatus());
        assertEquals(Mode.SIGN_IN, state().getMode());
        assertNull(state().getError());
    }

    @Test
    public void submit_invalidInput_doesNotCallService() {
        viewModel.submit("not-an-email", "short");
        viewModel.setMode(Mode.SIGN_UP);
        viewModel.submit("not-an-email", "short");

        assertEquals(0, service.signInCalls);
        assertEquals(0, service.signUpCalls);
        assertEquals(Status.IDLE, state().getStatus());
        assertEquals(AuthFormRules.EmailCheck.INVALID, state().getEmailCheck());
        assertEquals(AuthFormRules.PasswordCheck.TOO_SHORT, state().getPasswordCheck());
    }

    @Test
    public void submit_signInShortPassword_isSentBecauseOnlyBlankIsRejected() {
        viewModel.submit(EMAIL, "abc");

        assertEquals(1, service.signInCalls);
    }

    @Test
    public void submit_signInOverlongPassword_isSent_signUpOverlongIsRejected() {
        String emoji40 = String.join("", java.util.Collections.nCopies(40, "\uD83D\uDE00"));

        viewModel.submit(EMAIL, emoji40);
        assertEquals("sign-in has no maximum", 1, service.signInCalls);
        service.signInCallback.onResult(AuthResult.failure(AuthError.BAD_CREDENTIALS));

        viewModel.setMode(Mode.SIGN_UP);
        viewModel.submit(EMAIL, emoji40);
        assertEquals(0, service.signUpCalls);
        assertEquals(AuthFormRules.PasswordCheck.TOO_LONG, state().getPasswordCheck());
    }

    @Test
    public void submit_blankPasswordInSignIn_doesNotCallService() {
        viewModel.submit(EMAIL, "");

        assertEquals(0, service.signInCalls);
        assertEquals(AuthFormRules.PasswordCheck.BLANK, state().getPasswordCheck());
        assertEquals(AuthFormRules.EmailCheck.VALID, state().getEmailCheck());
    }

    @Test
    public void submit_sendsTrimmedEmail() {
        viewModel.submit("  " + EMAIL + " ", PASSWORD);

        assertEquals(EMAIL, service.lastEmail);
    }

    @Test
    public void signIn_success_emitsLoadingThenSuccess() {
        viewModel.submit(EMAIL, PASSWORD);
        assertEquals(Status.LOADING, state().getStatus());

        service.signInCallback.onResult(AuthResult.success(session()));

        assertEquals(Status.SUCCESS, state().getStatus());
        assertEquals(Status.IDLE, statuses.get(0));
        assertEquals(Status.LOADING, statuses.get(statuses.size() - 2));
        assertEquals(Status.SUCCESS, statuses.get(statuses.size() - 1));
        Event<Boolean> navigate = viewModel.getNavigateHome().getValue();
        assertNotNull(navigate);
        assertEquals(Boolean.TRUE, navigate.consume());
        assertNull("one-shot: second consume is empty", navigate.consume());
    }

    @Test
    public void signIn_badCredentials_emitsError() {
        viewModel.submit(EMAIL, PASSWORD);
        service.signInCallback.onResult(AuthResult.failure(AuthError.BAD_CREDENTIALS));

        assertEquals(Status.ERROR, state().getStatus());
        assertEquals(AuthError.BAD_CREDENTIALS, state().getError());
        assertNull(viewModel.getNavigateHome().getValue());
    }

    @Test
    public void signIn_offline_emitsOfflineError() {
        viewModel.submit(EMAIL, PASSWORD);
        service.signInCallback.onResult(AuthResult.failure(AuthError.OFFLINE));

        assertEquals(Status.ERROR, state().getStatus());
        assertEquals(AuthError.OFFLINE, state().getError());
    }

    @Test
    public void signIn_afterError_canRetry() {
        viewModel.submit(EMAIL, PASSWORD);
        service.signInCallback.onResult(AuthResult.failure(AuthError.OFFLINE));
        viewModel.submit(EMAIL, PASSWORD);

        assertEquals(2, service.signInCalls);
        assertEquals(Status.LOADING, state().getStatus());
        assertNull("error cleared while retrying", state().getError());
    }

    @Test
    public void signUp_confirmationRequired_emitsCheckEmail() {
        viewModel.setMode(Mode.SIGN_UP);
        viewModel.submit(EMAIL, PASSWORD);
        service.signUpCallback.onResult(AuthResult.success(SignUpOutcome.checkEmail()));

        assertEquals(1, service.signUpCalls);
        assertEquals(0, service.signInCalls);
        assertEquals(Status.CHECK_EMAIL, state().getStatus());
        assertNull(viewModel.getNavigateHome().getValue());
    }

    @Test
    public void signUp_sessionCreated_emitsSuccess() {
        viewModel.setMode(Mode.SIGN_UP);
        viewModel.submit(EMAIL, PASSWORD);
        service.signUpCallback.onResult(AuthResult.success(SignUpOutcome.signedIn(session())));

        assertEquals(Status.SUCCESS, state().getStatus());
        assertEquals(Boolean.TRUE, viewModel.getNavigateHome().getValue().consume());
    }

    @Test
    public void signUp_weakPassword_emitsError() {
        viewModel.setMode(Mode.SIGN_UP);
        viewModel.submit(EMAIL, PASSWORD);
        service.signUpCallback.onResult(AuthResult.failure(AuthError.WEAK_PASSWORD));

        assertEquals(AuthError.WEAK_PASSWORD, state().getError());
    }

    @Test
    public void submit_whileLoading_ignored() {
        viewModel.submit(EMAIL, PASSWORD);
        viewModel.submit(EMAIL, PASSWORD);
        viewModel.setMode(Mode.SIGN_UP);
        viewModel.submit(EMAIL, PASSWORD);

        assertEquals(1, service.signInCalls);
        assertEquals(0, service.signUpCalls);
        assertEquals("mode switch is ignored while loading", Mode.SIGN_IN, state().getMode());
    }

    @Test
    public void toggleMode_clearsError() {
        viewModel.submit(EMAIL, PASSWORD);
        service.signInCallback.onResult(AuthResult.failure(AuthError.BAD_CREDENTIALS));

        viewModel.setMode(Mode.SIGN_UP);

        assertEquals(Mode.SIGN_UP, state().getMode());
        assertEquals(Status.IDLE, state().getStatus());
        assertNull(state().getError());
    }

    @Test
    public void toggleMode_clearsCheckEmailAndFieldErrors() {
        viewModel.submit("bad", "");
        viewModel.setMode(Mode.SIGN_UP);
        assertEquals(AuthFormRules.EmailCheck.VALID, state().getEmailCheck());
        assertEquals(AuthFormRules.PasswordCheck.VALID, state().getPasswordCheck());

        viewModel.submit(EMAIL, PASSWORD);
        service.signUpCallback.onResult(AuthResult.success(SignUpOutcome.checkEmail()));
        viewModel.setMode(Mode.SIGN_IN);

        assertEquals(Status.IDLE, state().getStatus());
    }

    @Test
    public void passwordNotRetainedAfterSubmit() throws Exception {
        viewModel.submit(EMAIL, PASSWORD);

        assertFalse("while loading", retains(viewModel, PASSWORD));
        assertFalse("callback handed to the service must not capture it",
                retains(service.signInCallback, PASSWORD));

        service.signInCallback.onResult(AuthResult.failure(AuthError.BAD_CREDENTIALS));
        assertFalse("after an error", retains(viewModel, PASSWORD));
        assertFalse(state().toString().contains(PASSWORD));
    }

    @Test
    public void passwordNotRetainedAfterSignUpSuccess() throws Exception {
        viewModel.setMode(Mode.SIGN_UP);
        viewModel.submit(EMAIL, PASSWORD);
        assertFalse(retains(service.signUpCallback, PASSWORD));

        service.signUpCallback.onResult(AuthResult.success(SignUpOutcome.checkEmail()));
        assertFalse(retains(viewModel, PASSWORD));
    }

    @Test
    public void nullCallbackData_isReportedAsUnknownError() {
        viewModel.setMode(Mode.SIGN_UP);
        viewModel.submit(EMAIL, PASSWORD);
        service.signUpCallback.onResult(AuthResult.success(null));

        assertEquals(AuthError.UNKNOWN, state().getError());
    }

    // ---- non-main-thread callbacks ----

    /** Makes only the test's own thread "main"; posted work waits until the test runs it. */
    private List<Runnable> installStrictMainThread() {
        Thread main = Thread.currentThread();
        List<Runnable> posted = new ArrayList<>();
        ArchTaskExecutor.getInstance().setDelegate(new TaskExecutor() {
            @Override
            public void executeOnDiskIO(Runnable runnable) {
                runnable.run();
            }

            @Override
            public void postToMainThread(Runnable runnable) {
                synchronized (posted) {
                    posted.add(runnable);
                }
            }

            @Override
            public boolean isMainThread() {
                return Thread.currentThread() == main;
            }
        });
        return posted;
    }

    private static void runOnWorkerThread(Runnable action) throws Exception {
        Throwable[] failure = new Throwable[1];
        Thread worker = new Thread(() -> {
            try {
                action.run();
            } catch (Throwable t) {
                failure[0] = t;
            }
        });
        worker.start();
        worker.join();
        if (failure[0] != null) {
            throw new AssertionError("callback threw off the main thread", failure[0]);
        }
    }

    private static void drain(List<Runnable> posted) {
        for (Runnable runnable : new ArrayList<>(posted)) {
            runnable.run();
        }
        posted.clear();
    }

    @Test
    public void signInCallbackOnBackgroundThread_error_isPostedToMain() throws Exception {
        List<Runnable> posted = installStrictMainThread();
        viewModel.submit(EMAIL, PASSWORD);

        runOnWorkerThread(() -> service.signInCallback.onResult(
                AuthResult.failure(AuthError.OFFLINE)));
        assertEquals("not applied before main runs the post", Status.LOADING, state().getStatus());
        drain(posted);

        assertEquals(Status.ERROR, state().getStatus());
        assertEquals(AuthError.OFFLINE, state().getError());
    }

    @Test
    public void signInCallbackOnBackgroundThread_success_navigatesHome() throws Exception {
        List<Runnable> posted = installStrictMainThread();
        viewModel.submit(EMAIL, PASSWORD);

        runOnWorkerThread(() -> service.signInCallback.onResult(AuthResult.success(session())));
        drain(posted);

        assertEquals(Status.SUCCESS, state().getStatus());
        assertEquals(Boolean.TRUE, viewModel.getNavigateHome().getValue().consume());
    }

    @Test
    public void signUpCallbackOnBackgroundThread_checkEmail_isPostedToMain() throws Exception {
        List<Runnable> posted = installStrictMainThread();
        viewModel.setMode(Mode.SIGN_UP);
        viewModel.submit(EMAIL, PASSWORD);

        runOnWorkerThread(() -> service.signUpCallback.onResult(
                AuthResult.success(SignUpOutcome.checkEmail())));
        drain(posted);

        assertEquals(Status.CHECK_EMAIL, state().getStatus());
    }

    // ---- lazy service ----

    @Test
    public void serviceSupplier_isNotResolvedUntilFirstValidSubmit_thenOnlyOnce() {
        AtomicInteger resolved = new AtomicInteger();
        LoginViewModel lazy = new LoginViewModel(() -> {
            resolved.incrementAndGet();
            return service;
        });
        assertEquals("construction must not build the auth stack", 0, resolved.get());

        lazy.submit("bad", "");
        assertEquals("invalid input never needs the service", 0, resolved.get());

        lazy.submit(EMAIL, PASSWORD);
        service.signInCallback.onResult(AuthResult.failure(AuthError.OFFLINE));
        lazy.submit(EMAIL, PASSWORD);

        assertEquals(1, resolved.get());
        assertEquals(2, service.signInCalls);
    }

    /** True when a String field (searched two levels deep, skipping the service) equals the secret. */
    private static boolean retains(Object holder, String secret) throws Exception {
        return scan(holder, secret, 3);
    }

    private static boolean scan(Object value, String secret, int depth) throws Exception {
        if (value == null || depth < 0) {
            return false;
        }
        if (value instanceof String) {
            return secret.equals(value);
        }
        if (value instanceof LiveData) {
            return scan(((LiveData<?>) value).getValue(), secret, depth - 1);
        }
        if (value instanceof Event) {
            return scan(((Event<?>) value).peek(), secret, depth - 1);
        }
        if (value instanceof FakeAuthService
                || value.getClass().getName().startsWith("java.lang.")
                || value instanceof Enum) {
            return false;
        }
        for (Field field : value.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) {
                continue;
            }
            field.setAccessible(true);
            if (scan(field.get(value), secret, depth - 1)) {
                return true;
            }
        }
        return false;
    }
}
