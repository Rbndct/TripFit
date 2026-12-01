package com.itismob.s01.group01.tripfit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.ParcelFileDescriptor;
import android.text.Layout;
import android.view.View;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.FileInputStream;
import java.io.IOException;

/** At the largest system font the sign-in/create-account toggle must not cut its labels off. */
@RunWith(AndroidJUnit4.class)
public class LoginFontScaleTest {
    private static final String HUGE_FONT = "2.0";
    private static final String NORMAL_FONT = "1.0";
    private static final long LAYOUT_WAIT_MS = 4000;

    @After
    public void restoreFontScale() throws IOException {
        setFontScale(NORMAL_FONT);
    }

    @Test
    public void toggleButtonsShowWholeLabelsAtDoubleFontScale() throws Exception {
        setFontScale(HUGE_FONT);
        try (ActivityScenario<LoginActivity> scenario = ActivityScenario.launch(LoginActivity.class)) {
            boolean[] laidOut = new boolean[1];
            long deadline = System.currentTimeMillis() + LAYOUT_WAIT_MS;
            while (System.currentTimeMillis() < deadline && !laidOut[0]) {
                Thread.sleep(200);
                scenario.onActivity(activity -> laidOut[0] =
                        ((TextView) activity.findViewById(R.id.button_mode_sign_up)).getLayout() != null
                                && activity.findViewById(R.id.button_mode_sign_up).getHeight() > 0);
            }
            assertTrue("toggle was never laid out", laidOut[0]);
            scenario.onActivity(activity -> {
                View toggle = activity.findViewById(R.id.toggle_auth_mode);
                for (int id : new int[]{R.id.button_mode_sign_in, R.id.button_mode_sign_up}) {
                    TextView button = activity.findViewById(id);
                    Layout layout = button.getLayout();
                    for (int line = 0; line < layout.getLineCount(); line++) {
                        assertEquals("label ellipsized on line " + line + " of " + button.getText()
                                + " lines=" + layout.getLineCount() + " maxLines=" + button.getMaxLines()
                                + " w=" + button.getWidth() + " ell=" + button.getEllipsize() + " scale="
                                + activity.getResources().getConfiguration().fontScale, 0,
                                layout.getEllipsisCount(line));
                    }
                    assertTrue("text taller than its button",
                            button.getHeight() >= layout.getHeight());
                    assertTrue("button sticks out of the toggle",
                            button.getLeft() >= 0 && button.getRight() <= toggle.getWidth());
                }
            });
        }
    }

    private static void setFontScale(String scale) throws IOException {
        ParcelFileDescriptor output = InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .executeShellCommand("settings put system font_scale " + scale);
        try (FileInputStream stream = new ParcelFileDescriptor.AutoCloseInputStream(output)) {
            while (stream.read() != -1) {
                // drain so the command has finished before the screen is launched
            }
        }
        try {
            Thread.sleep(1500); // let the new configuration reach the app
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
