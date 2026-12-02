package com.itismob.s01.group01.tripfit.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;

/**
 * Token and content redaction by construction: the calendar package must not log, print or attach
 * a logging interceptor, and failures carry only an error kind.
 */
public class CalendarSourceHygieneTest {

    private static final String[] FORBIDDEN = {
            "Log.", "System.out", "System.err", "printStackTrace", "HttpLoggingInterceptor",
            "Timber", "BuildConfig.DEBUG"};

    private static File sourceDir() {
        File dir = new File("src/main/java/com/itismob/s01/group01/tripfit/calendar");
        return dir.isDirectory() ? dir
                : new File("app/src/main/java/com/itismob/s01/group01/tripfit/calendar");
    }

    @Test
    public void noCalendarSourceLogsOrPrints() throws IOException {
        File[] files = sourceDir().listFiles((d, name) -> name.endsWith(".java"));
        assertTrue("calendar sources not found", files != null && files.length > 10);
        for (File file : files) {
            String code = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
                    .replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\n]*", "");
            for (String bad : FORBIDDEN) {
                assertFalse(file.getName() + " uses " + bad, code.contains(bad));
            }
        }
    }

    @Test
    public void exceptionMessageIsOnlyTheKindName() {
        for (CalendarSyncError kind : CalendarSyncError.values()) {
            CalendarSyncException error = new CalendarSyncException(kind);
            assertEquals(kind.name(), error.getMessage());
            assertEquals(kind, error.kind());
        }
    }

    @Test
    public void reportsAndDraftsPrintNoContent() {
        EventDraft draft = new EventDraft("trip", "stop", "Secret Place", "1 Secret St",
                "Secret note", "2026-12-01T09:00:00", "2026-12-01T10:00:00", "UTC");
        assertFalse(draft.toString().contains("Secret"));
        assertFalse(new SyncReport(true, 1, 2, 3, 4).toString().contains("Secret"));
    }
}
