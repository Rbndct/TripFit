package com.itismob.s01.group01.tripfit.backup;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Remembers what was reported, so tests can assert on faults without Android's Log. */
final class RecordingBackupLog implements BackupLog {

    private final List<String> tags = Collections.synchronizedList(new ArrayList<>());
    private final List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());

    @Override
    public void warn(String tag, Throwable error) {
        tags.add(tag);
        errors.add(error);
    }

    List<Throwable> errors() {
        synchronized (errors) {
            return new ArrayList<>(errors);
        }
    }

    List<String> tags() {
        synchronized (tags) {
            return new ArrayList<>(tags);
        }
    }

    boolean isEmpty() {
        return errors.isEmpty();
    }
}
