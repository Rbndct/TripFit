package com.itismob.s01.group01.tripfit;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.itismob.s01.group01.tripfit.auth.AuthError;
import com.itismob.s01.group01.tripfit.auth.AuthFormRules.EmailCheck;
import com.itismob.s01.group01.tripfit.auth.AuthFormRules.PasswordCheck;
import com.itismob.s01.group01.tripfit.auth.LaunchRouter;
import com.itismob.s01.group01.tripfit.viewmodel.LoginViewModel;
import com.itismob.s01.group01.tripfit.viewmodel.LoginViewModel.Mode;
import com.itismob.s01.group01.tripfit.viewmodel.LoginViewModel.Status;
import com.itismob.s01.group01.tripfit.viewmodel.LoginViewModel.UiState;

/**
 * Launcher activity: routes a stored session straight to Home, otherwise shows the sign-in and
 * sign-up form. Form logic lives in {@link LoginViewModel}; this class renders its state and
 * forwards input.
 *
 * <p>Routing reads the encrypted session store, so it runs on a worker. Until it answers, the
 * layout is {@code INVISIBLE} and only the themed window shows, so a signed-in user never sees a
 * flash of the form. An expired access token still routes Home (offline-first, ADR-001).
 */
public class LoginActivity extends AppCompatActivity {

    private static final String TAG = "LoginActivity";
    /** Boolean extra: the session died. Only picks the banner; routing still runs and a valid session goes Home. */
    public static final String EXTRA_SESSION_EXPIRED = "com.itismob.s01.group01.tripfit.SESSION_EXPIRED";
    private static final String STATE_FORM_SHOWN = "form_shown";
    // Literal values of View.AUTOFILL_HINT_PASSWORD / AUTOFILL_HINT_NEW_PASSWORD (API 26 constants).
    private static final String HINT_PASSWORD = "password";
    private static final String HINT_NEW_PASSWORD = "newPassword";

    private LoginViewModel viewModel;
    private boolean wasLoading;
    private TextInputLayout layoutEmail;
    private TextInputLayout layoutPassword;
    private TextInputEditText inputEmail;
    private TextInputEditText inputPassword;
    private MaterialButtonToggleGroup toggleMode;
    private MaterialButton buttonModeSignIn;
    private MaterialButton buttonModeSignUp;
    private MaterialButton buttonSubmit;
    private MaterialButton buttonGoogle;
    private LinearProgressIndicator progress;
    private TextView textMessage;
    private View loginRoot;
    private boolean formShown;
    /** Launch-intent hint only: it selects the banner, never skips routing. */
    private boolean sessionExpiredIntent;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Keeps the typed password out of screenshots, screen recording and the recents thumbnail.
        // Must be set before setContentView. Espresso reads the view tree, so it is unaffected.
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_login);
        loginRoot = findViewById(R.id.login_root);
        ViewCompat.setOnApplyWindowInsetsListener(loginRoot, (v, insets) -> {
            // IME inset keeps the submit button reachable above the keyboard (edge-to-edge).
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        bindViews();
        ViewCompat.setAccessibilityHeading(findViewById(R.id.text_brand), true);

        TripFitApp app = (TripFitApp) getApplication();
        // The auth stack is resolved lazily at the first valid submit, not here on the main thread.
        viewModel = new ViewModelProvider(this, new LoginViewModel.Factory(app::authService))
                .get(LoginViewModel.class);

        inputPassword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) {
                return false;
            }
            submit();
            return true;
        });
        buttonSubmit.setOnClickListener(v -> submit());
        // A fresh provider per tap, over this Activity; the ViewModel never keeps it.
        buttonGoogle.setOnClickListener(v ->
                viewModel.signInWithGoogle(app.googleIdTokenProvider(this)));
        toggleMode.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            Mode mode = checkedId == R.id.button_mode_sign_up ? Mode.SIGN_UP : Mode.SIGN_IN;
            UiState current = viewModel.getState().getValue();
            if (current == null || current.getMode() != mode) {
                viewModel.setMode(mode);
            }
        });

        viewModel.getState().observe(this, this::render);
        viewModel.getNavigateHome().observe(this, event -> {
            if (event != null && event.consume() != null) {
                goToHome();
            }
        });

        // Login is on screen, so any blocked "session expired" start has effectively happened.
        app.sessionInvalidationHandler().clearPendingSessionExpired();
        sessionExpiredIntent = getIntent().getBooleanExtra(EXTRA_SESSION_EXPIRED, false);
        findViewById(R.id.text_session_expired).setVisibility(View.GONE);
        if (savedInstanceState != null && savedInstanceState.getBoolean(STATE_FORM_SHOWN, false)) {
            // This instance already showed the form before being recreated (rotation): do not route again.
            showForm(app);
        } else {
            loginRoot.setVisibility(View.INVISIBLE);
            loginRoot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            routeOffMain(app);
        }
    }

    @Override
    protected void onDestroy() {
        if (isFinishing() && viewModel != null) {
            // Closed for good (not a rotation): stop the account sheet so it cannot answer into a
            // dead screen. A rotation keeps the request; the ViewModel still receives its answer.
            viewModel.cancelGoogleSignIn();
        }
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_FORM_SHOWN, formShown);
    }

    /** Reads the session store on a worker, then hands the decision to the main thread. */
    private void routeOffMain(TripFitApp app) {
        app.authIo().execute(() -> {
            LaunchRouter.Destination destination;
            try {
                destination = LaunchRouter.route(app.sessionStore());
            } catch (RuntimeException e) {
                destination = LaunchRouter.Destination.LOGIN; // store could not even be built
            }
            LaunchRouter.Destination routed = destination;
            runOnUiThread(() -> onRouted(app, routed));
        });
    }

    private void onRouted(TripFitApp app, LaunchRouter.Destination destination) {
        if (isFinishing() || isDestroyed()) {
            return; // recreated or closed meanwhile: the new instance routes by itself
        }
        if (destination == LaunchRouter.Destination.HOME) {
            goToHome();
        } else {
            showForm(app);
        }
    }

    private void showForm(TripFitApp app) {
        formShown = true;
        loginRoot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        loginRoot.setVisibility(View.VISIBLE);
        findViewById(R.id.text_session_expired)
                .setVisibility(sessionExpiredIntent ? View.VISIBLE : View.GONE);
        warmAuthStackOffMain(app);
    }

    /**
     * Intent that opens Login as the only screen of a fresh task, so Back cannot return to a
     * signed-in screen.
     */
    public static Intent newClearTaskIntent(Context context, boolean sessionExpired) {
        Intent intent = new Intent(context, LoginActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        if (sessionExpired) {
            intent.putExtra(EXTRA_SESSION_EXPIRED, true);
        }
        return intent;
    }

    /** Builds the auth stack on a worker so the first submit does not pay for Keystore setup. */
    private static void warmAuthStackOffMain(TripFitApp app) {
        app.authIo().execute(() -> {
            try {
                app.authService();
            } catch (RuntimeException e) {
                // Not fatal here: the first submit builds it again and reports the failure then.
                Log.w(TAG, "auth warm-up failed: " + e.getClass().getSimpleName());
            }
        });
    }

    /**
     * Error-clearing watchers are attached after the framework restored the fields' text
     * (onRestoreInstanceState runs before this), so restoring text never wipes a restored error.
     */
    @Override
    protected void onPostCreate(@Nullable Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        clearErrorOnEdit(inputEmail, layoutEmail);
        clearErrorOnEdit(inputPassword, layoutPassword);
    }

    private void bindViews() {
        layoutEmail = findViewById(R.id.layout_email);
        layoutPassword = findViewById(R.id.layout_password);
        inputEmail = findViewById(R.id.input_email);
        inputPassword = findViewById(R.id.input_password);
        toggleMode = findViewById(R.id.toggle_auth_mode);
        buttonModeSignIn = findViewById(R.id.button_mode_sign_in);
        buttonModeSignUp = findViewById(R.id.button_mode_sign_up);
        // Material buttons are single-line and ellipsized; at large font scales that cuts the
        // labels, so let the two toggle labels wrap instead.
        for (MaterialButton button : new MaterialButton[]{buttonModeSignIn, buttonModeSignUp}) {
            button.setEllipsize(null);
            button.setMaxLines(2);
        }
        buttonSubmit = findViewById(R.id.button_submit);
        buttonGoogle = findViewById(R.id.button_google);
        buttonGoogle.setEllipsize(null); // wrap, never cut, at large font scales
        buttonGoogle.setMaxLines(2);
        // A build without GOOGLE_WEB_CLIENT_ID must not ship a button that can only fail.
        int googleVisibility = ((TripFitApp) getApplication()).isGoogleSignInConfigured()
                ? View.VISIBLE : View.GONE;
        buttonGoogle.setVisibility(googleVisibility);
        findViewById(R.id.layout_google_divider).setVisibility(googleVisibility);
        progress = findViewById(R.id.progress_auth);
        textMessage = findViewById(R.id.text_message);
    }

    private void submit() {
        // The password goes straight from the field to the ViewModel; it is never copied to a field here.
        viewModel.submit(textOf(inputEmail), textOf(inputPassword));
        UiState state = viewModel.getState().getValue();
        if (state == null || state.isLoading()) {
            return;
        }
        if (state.getEmailCheck() != EmailCheck.VALID) {
            inputEmail.requestFocus();
        } else if (state.getPasswordCheck() != PasswordCheck.VALID) {
            inputPassword.requestFocus();
        }
    }

    private void render(UiState state) {
        boolean loading = state.isLoading();
        boolean signUp = state.getMode() == Mode.SIGN_UP;

        int checkedId = signUp ? R.id.button_mode_sign_up : R.id.button_mode_sign_in;
        if (toggleMode.getCheckedButtonId() != checkedId) {
            toggleMode.check(checkedId);
        }
        buttonSubmit.setText(signUp ? R.string.action_sign_up : R.string.action_sign_in);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Lets password managers offer to save a new password on sign-up and fill one on sign-in.
            inputPassword.setAutofillHints(signUp ? HINT_NEW_PASSWORD : HINT_PASSWORD);
        }

        layoutEmail.setError(emailError(state.getEmailCheck()));
        layoutPassword.setError(passwordError(state.getPasswordCheck()));

        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        layoutEmail.setEnabled(!loading);
        layoutPassword.setEnabled(!loading);
        buttonModeSignIn.setEnabled(!loading);
        buttonModeSignUp.setEnabled(!loading);
        buttonSubmit.setEnabled(!loading);
        buttonGoogle.setEnabled(!loading);

        renderMessage(state);
        if (wasLoading && !loading && state.getStatus() != Status.SUCCESS) {
            // The submit button was disabled (and lost focus) while loading; give it back so a
            // keyboard or D-pad user lands somewhere sensible. (No-op in touch mode; TalkBack
            // users hear the result through the live region and keep their own focus.)
            buttonSubmit.requestFocus();
        }
        wasLoading = loading;
    }

    private void renderMessage(UiState state) {
        switch (state.getStatus()) {
            case ERROR:
                showMessage(messageFor(state.getError()), androidx.appcompat.R.attr.colorError);
                break;
            case CHECK_EMAIL:
                showMessage(R.string.auth_check_email, com.google.android.material.R.attr.colorOnSurface);
                break;
            default:
                textMessage.setVisibility(View.GONE);
                textMessage.setText(null);
                break;
        }
    }

    private void showMessage(@StringRes int message, int colorAttr) {
        textMessage.setText(message);
        textMessage.setTextColor(MaterialColors.getColor(textMessage, colorAttr));
        textMessage.setVisibility(View.VISIBLE);
    }

    @StringRes
    static int messageFor(@Nullable AuthError error) {
        if (error == null) {
            return R.string.auth_error_generic;
        }
        switch (error) {
            case BAD_CREDENTIALS:
                return R.string.auth_error_bad_credentials;
            case EMAIL_NOT_CONFIRMED:
                return R.string.auth_error_email_not_confirmed;
            case WEAK_PASSWORD:
                return R.string.auth_error_weak_password;
            case RATE_LIMITED:
                return R.string.auth_error_rate_limited;
            case OFFLINE:
                return R.string.auth_error_offline;
            case GOOGLE_REJECTED:
                return R.string.auth_error_google_rejected;
            case NO_GOOGLE_ACCOUNT:
                return R.string.auth_error_no_google_account;
            case GOOGLE_UNAVAILABLE:
                return R.string.auth_error_google_unavailable;
            case SESSION_INVALID:
            case RETRYABLE:
            case UNKNOWN:
            default:
                return R.string.auth_error_generic;
        }
    }

    @Nullable
    private String emailError(EmailCheck check) {
        switch (check) {
            case BLANK:
                return getString(R.string.error_email_required);
            case INVALID:
                return getString(R.string.error_email_invalid);
            case TOO_LONG:
                return getString(R.string.error_email_too_long);
            case VALID:
            default:
                return null;
        }
    }

    @Nullable
    private String passwordError(PasswordCheck check) {
        switch (check) {
            case BLANK:
                return getString(R.string.error_password_required);
            case TOO_SHORT:
                return getString(R.string.error_password_too_short);
            case TOO_LONG:
                return getString(R.string.error_password_too_long);
            case VALID:
            default:
                return null;
        }
    }

    /**
     * Drops a field's error when its text actually changes (not on a same-text set), so stale
     * errors never linger but a restored or re-applied identical text keeps them.
     */
    private void clearErrorOnEdit(TextInputEditText editText, TextInputLayout layout) {
        editText.addTextChangedListener(new TextWatcher() {
            private String before = textOf(editText);

            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                before = s.toString();
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (!s.toString().equals(before)) {
                    layout.setError(null);
                }
            }
        });
    }

    private void goToHome() {
        startActivity(new Intent(this, HomeActivity.class));
        finish();
    }

    /** Raw text: the email is trimmed by the rules, the password must never be. */
    private static String textOf(TextInputEditText editText) {
        return editText.getText() == null ? "" : editText.getText().toString();
    }
}
