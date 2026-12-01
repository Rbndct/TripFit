package com.itismob.s01.group01.tripfit;

import android.app.Dialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.itismob.s01.group01.tripfit.auth.AccountLabel;
import com.itismob.s01.group01.tripfit.auth.Session;
import com.itismob.s01.group01.tripfit.backup.BackupConsentController;
import com.itismob.s01.group01.tripfit.backup.BackupStatusSummary;
import com.itismob.s01.group01.tripfit.data.CurrencyRates;
import com.itismob.s01.group01.tripfit.prototype.PrototypeStore;

import java.util.List;

/** Account card plus app-wide preferences; Sign out returns to Login with a cleared back stack. */
public class ProfileActivity extends ScreenActivity {

    private static final int[] BUFFER_OPTIONS_MIN = {0, 10, 15, 20, 30};
    private static final String STATE_DIALOG = "open_dialog";
    private static final int DIALOG_NONE = 0;
    private static final int DIALOG_CURRENCY = 1;
    private static final int DIALOG_BUFFER = 2;
    private static final int DIALOG_ABOUT = 3;
    private static final int DIALOG_SIGN_OUT = 4;
    private static final int DIALOG_BACKUP = 5;

    private final PrototypeStore store = PrototypeStore.get();
    private View rowCurrency;
    private View rowBuffer;
    private Dialog shownDialog;
    private int openDialog = DIALOG_NONE;
    private OnBackPressedCallback swallowBack;
    private MaterialSwitch backupSwitch;
    private TextView backupStatus;
    private boolean backupSignedIn;
    private boolean backupBusy;
    private boolean signingOutNow;

    @Override
    protected boolean requiresTrip() {
        return false;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!setScreen(R.layout.activity_profile, R.string.profile_title)) {
            return;
        }

        rowCurrency = findViewById(R.id.row_currency);
        rowBuffer = findViewById(R.id.row_buffer);
        bindRow(rowCurrency, R.string.setting_home_currency, R.drawable.ic_expand_more_24,
                R.string.profile_action_choose, v -> pickCurrency());
        bindRow(rowBuffer, R.string.setting_buffer, R.drawable.ic_expand_more_24,
                R.string.profile_action_choose, v -> pickBuffer());
        bindRow(findViewById(R.id.row_archived), R.string.setting_archived_trips,
                R.drawable.ic_chevron_right_24, R.string.profile_action_open,
                v -> startActivity(new Intent(this, ArchivedTripsActivity.class)));
        bindRow(findViewById(R.id.row_about), R.string.setting_about, R.drawable.ic_chevron_right_24,
                R.string.profile_action_open, v -> showAbout());
        renderCurrency();
        renderBuffer();

        MaterialSwitch dark = findViewById(R.id.switch_dark_mode);
        dark.setChecked(isDarkNow());
        dark.setOnCheckedChangeListener((button, checked) -> AppCompatDelegate.setDefaultNightMode(
                checked ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO));

        MaterialSwitch reminders = findViewById(R.id.switch_reminders);
        reminders.setOnCheckedChangeListener((button, checked) ->
                toast(checked ? R.string.reminders_on : R.string.reminders_off));

        backupSwitch = findViewById(R.id.switch_backup);
        backupStatus = findViewById(R.id.text_backup_status);
        backupSwitch.setOnCheckedChangeListener(this::onBackupToggled);
        BackupUiState backupUi = ((TripFitApp) getApplication()).backupUi();
        backupUi.summary().observe(this, summary -> {
            if (summary != null) {
                renderBackup(summary);
            }
        });
        backupUi.busy().observe(this, busy -> {
            backupBusy = Boolean.TRUE.equals(busy);
            BackupStatusSummary latest = backupUi.summary().getValue();
            if (!backupBusy && latest != null) {
                renderBackup(latest); // the toggle finished: the switch shows what was really stored
            } else {
                applyBackupEnabled();
            }
        });
        backupUi.error().observe(this, error -> renderBackupError(error == null ? 0 : error));

        findViewById(R.id.button_sign_out).setOnClickListener(v -> confirmSignOut());
        // Back is swallowed while signing out: leaving mid-way would hide the outcome from the user.
        swallowBack = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                // intentionally empty
            }
        };
        getOnBackPressedDispatcher().addCallback(this, swallowBack);
        // The state lives on the Application, so it survives rotation and a failure reaches the new instance.
        ((TripFitApp) getApplication()).signingOut().observe(this,
                signingOut -> renderSigningOut(Boolean.TRUE.equals(signingOut)));
        // Loading: name, email and the "Signed in" caption stay empty/hidden until a worker has read the store.
        loadAccountOffMain();

        if (savedInstanceState != null) {
            reopenDialog(savedInstanceState.getInt(STATE_DIALOG, DIALOG_NONE));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        ((TripFitApp) getApplication()).backupUi().refresh();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_DIALOG, openDialog);
    }

    @Override
    protected void onDestroy() {
        if (shownDialog != null) {
            shownDialog.dismiss();
        }
        super.onDestroy();
    }

    /** True when the screen is actually drawn dark, including when the system theme drives it. */
    private boolean isDarkNow() {
        int mask = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mask == Configuration.UI_MODE_NIGHT_YES;
    }

    /** Titles the row, adds a trailing affordance and names the tap action for TalkBack. */
    private void bindRow(View row, @StringRes int title, @DrawableRes int trailingIcon,
                         @StringRes int actionLabel, View.OnClickListener click) {
        ((TextView) row.findViewById(R.id.text_setting_title)).setText(title);
        TextView value = row.findViewById(R.id.text_setting_value);
        value.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, trailingIcon, 0);
        value.setCompoundDrawablePadding(getResources().getDimensionPixelSize(R.dimen.space_xs));
        ViewCompat.replaceAccessibilityAction(row,
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
                getString(actionLabel), null);
        row.setOnClickListener(click);
    }

    private void renderCurrency() {
        String code = store.getDefaultHomeCurrency();
        ((TextView) rowCurrency.findViewById(R.id.text_setting_value)).setText(code);
        rowCurrency.setContentDescription(
                getString(R.string.profile_row_cd, getString(R.string.setting_home_currency), code));
    }

    private void renderBuffer() {
        int minutes = store.getBufferMin();
        ((TextView) rowBuffer.findViewById(R.id.text_setting_value)).setText(bufferLabel(minutes));
        String spoken = minutes == 0 ? getString(R.string.buffer_none)
                : getResources().getQuantityString(R.plurals.buffer_minutes_spoken, minutes, minutes);
        rowBuffer.setContentDescription(
                getString(R.string.profile_row_cd, getString(R.string.setting_buffer), spoken));
    }

    /** Shows a dialog and remembers which one, so it can be reopened after rotation. */
    private void present(int kind, MaterialAlertDialogBuilder builder) {
        openDialog = kind;
        shownDialog = builder.setOnDismissListener(d -> {
            if (shownDialog == d) {
                shownDialog = null;
                openDialog = DIALOG_NONE;
            }
        }).show();
    }

    private void reopenDialog(int kind) {
        if (kind == DIALOG_CURRENCY) {
            pickCurrency();
        } else if (kind == DIALOG_BUFFER) {
            pickBuffer();
        } else if (kind == DIALOG_ABOUT) {
            showAbout();
        } else if (kind == DIALOG_SIGN_OUT) {
            confirmSignOut();
        } else if (kind == DIALOG_BACKUP) {
            showBackupDisclosure();
        }
    }

    private void pickCurrency() {
        List<String> codes = CurrencyRates.codes();
        int checked = codes.indexOf(store.getDefaultHomeCurrency());
        String[] labels = new String[codes.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = currencyLabel(codes.get(i));
        }
        present(DIALOG_CURRENCY, new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setting_home_currency)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    store.setDefaultHomeCurrency(codes.get(which));
                    renderCurrency();
                    toast(getString(R.string.profile_currency_set, codes.get(which)));
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.action_cancel, null));
    }

    /** "JPY · Japanese Yen"; just the code when no name is known (offline fallback table). */
    private String currencyLabel(String code) {
        String name = CurrencyRates.nameOf(code);
        return name.equals(code) ? code : getString(R.string.currency_option, code, name);
    }

    private void pickBuffer() {
        String[] labels = new String[BUFFER_OPTIONS_MIN.length];
        int checked = 0;
        for (int i = 0; i < BUFFER_OPTIONS_MIN.length; i++) {
            labels[i] = bufferLabel(BUFFER_OPTIONS_MIN[i]);
            if (BUFFER_OPTIONS_MIN[i] == store.getBufferMin()) {
                checked = i;
            }
        }
        present(DIALOG_BUFFER, new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setting_buffer)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    store.setBufferMin(BUFFER_OPTIONS_MIN[which]);
                    renderBuffer();
                    toast(bufferSetMessage(BUFFER_OPTIONS_MIN[which]));
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.action_cancel, null));
    }

    private String bufferSetMessage(int minutes) {
        return minutes == 0 ? getString(R.string.profile_buffer_none_set)
                : getResources().getQuantityString(R.plurals.profile_buffer_set, minutes, minutes);
    }

    private String bufferLabel(int minutes) {
        return minutes == 0 ? getString(R.string.buffer_none)
                : getString(R.string.buffer_minutes, minutes);
    }

    private void showAbout() {
        present(DIALOG_ABOUT, new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setting_about)
                .setMessage(R.string.about_message)
                .setPositiveButton(R.string.action_close, null));
    }

    /** The session store is encrypted disk I/O, so the account card fills in once a worker has read it. */
    private void loadAccountOffMain() {
        TripFitApp app = (TripFitApp) getApplication();
        app.authIo().execute(() -> {
            String email = null;
            try {
                Session session = app.sessionStore().get();
                email = session == null ? null : session.email;
            } catch (RuntimeException ignored) {
                // store could not be built or read: show the signed-out card rather than crash
            }
            String shownEmail = email;
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    renderAccount(shownEmail);
                }
            });
        });
    }

    private void renderAccount(@Nullable String email) {
        TextView name = findViewById(R.id.text_profile_name);
        TextView emailView = findViewById(R.id.text_profile_email);
        View signedInCaption = findViewById(R.id.text_profile_signed_in);
        boolean signedIn = email != null;
        if (!signedIn) {
            name.setText(R.string.profile_not_signed_in);
            emailView.setVisibility(View.GONE);
            signedInCaption.setVisibility(View.GONE);
            return;
        }
        name.setText(AccountLabel.nameFrom(email));
        emailView.setText(email);
        emailView.setVisibility(View.VISIBLE);
        signedInCaption.setVisibility(View.VISIBLE);
    }

    /** Progress state: nothing else is tappable and Back does nothing until the sign-out answers. */
    private void renderSigningOut(boolean signingOut) {
        swallowBack.setEnabled(signingOut);
        signingOutNow = signingOut;
        applyBackupEnabled();
        findViewById(R.id.progress_sign_out).setVisibility(signingOut ? View.VISIBLE : View.GONE);
        for (int id : new int[]{R.id.button_sign_out, R.id.row_currency, R.id.row_buffer,
                R.id.row_about, R.id.switch_dark_mode, R.id.switch_reminders}) {
            findViewById(id).setEnabled(!signingOut);
        }
    }

    // ---- Back up my trips ----

    /** The switch is only usable when signed in, not mid-toggle and not while signing out. */
    private void applyBackupEnabled() {
        backupSwitch.setEnabled(backupSignedIn && !backupBusy && !signingOutNow);
    }

    /** Sets the switch without running the toggle listener. */
    private void setBackupChecked(boolean checked) {
        backupSwitch.setOnCheckedChangeListener(null);
        backupSwitch.setChecked(checked);
        backupSwitch.setOnCheckedChangeListener(this::onBackupToggled);
    }

    private void onBackupToggled(android.widget.CompoundButton button, boolean checked) {
        if (checked) {
            setBackupChecked(false); // stays off until the user accepts the disclosure
            showBackupDisclosure();
        } else {
            changeBackup(false);
        }
    }

    private void showBackupDisclosure() {
        present(DIALOG_BACKUP, new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.backup_disclosure_title)
                .setMessage(R.string.backup_disclosure_message)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.backup_disclosure_confirm,
                        (dialog, which) -> changeBackup(true)));
        // The consent button must ignore taps while another window covers it (tapjacking).
        shownDialog.getWindow().getDecorView().setFilterTouchesWhenObscured(true);
        ((androidx.appcompat.app.AlertDialog) shownDialog)
                .getButton(android.content.DialogInterface.BUTTON_POSITIVE)
                .setFilterTouchesWhenObscured(true);
    }

    /** Hands the choice to the Application-level state, which outlives this Activity. */
    private void changeBackup(boolean on) {
        setBackupChecked(on);
        ((TripFitApp) getApplication()).backupUi().change(on);
    }

    private void renderBackup(BackupStatusSummary summary) {
        backupSignedIn = summary.kind != BackupStatusSummary.Kind.SIGNED_OUT;
        if (!backupBusy) {
            setBackupChecked(summary.kind != BackupStatusSummary.Kind.OFF
                    && summary.kind != BackupStatusSummary.Kind.SIGNED_OUT);
        }
        String text = backupStatusText(summary);
        if (!text.contentEquals(backupStatus.getText())) { // an unchanged line must not re-announce
            backupStatus.setText(text);
        }
        // The switch itself already says "Off": reading the same word again is noise for TalkBack.
        backupStatus.setImportantForAccessibility(summary.kind == BackupStatusSummary.Kind.OFF
                ? View.IMPORTANT_FOR_ACCESSIBILITY_NO : View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        applyBackupEnabled();
    }

    private void renderBackupError(int stringRes) {
        TextView errorView = findViewById(R.id.text_backup_error);
        if (stringRes == 0) {
            errorView.setVisibility(View.GONE);
            return;
        }
        errorView.setText(stringRes);
        errorView.setVisibility(View.VISIBLE);
    }

    private String backupStatusText(BackupStatusSummary summary) {
        switch (summary.kind) {
            case SIGNED_OUT:
                return getString(R.string.backup_status_signed_out);
            case OFF:
                return getString(R.string.backup_status_off);
            case BACKED_UP:
                return getString(R.string.backup_status_backed_up);
            case WAITING:
                return getResources().getQuantityString(R.plurals.backup_status_waiting,
                        summary.count, summary.count);
            case FAILED:
                return getResources().getQuantityString(R.plurals.backup_status_failed,
                        summary.count, summary.count);
            default:
                return getString(R.string.backup_status_on_idle);
        }
    }

    private void confirmSignOut() {
        present(DIALOG_SIGN_OUT, new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.sign_out_title)
                .setMessage(R.string.sign_out_message)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_sign_out, (dialog, which) -> signOut()));
    }

    private void signOut() {
        TripFitApp app = (TripFitApp) getApplication();
        if (Boolean.TRUE.equals(app.signingOut().getValue())) {
            return; // a second tap or a re-shown dialog: one sign-out at a time
        }
        app.setSigningOut(true);
        app.signOutCoordinator().signOut(result -> {
            app.setSigningOut(false);
            if (result.isSuccess()) {
                // Application context: still works if this screen was recreated meanwhile.
                app.startActivity(LoginActivity.newClearTaskIntent(app, false));
            } else {
                Toast.makeText(app, R.string.profile_sign_out_failed, Toast.LENGTH_LONG).show();
            }
        });
    }
}
