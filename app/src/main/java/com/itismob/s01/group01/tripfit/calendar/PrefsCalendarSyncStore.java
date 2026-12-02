package com.itismob.s01.group01.tripfit.calendar;

import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;

import java.util.HashMap;
import java.util.Map;

/**
 * {@link CalendarSyncStore} over a {@link KeyValueStorage} (the local-only calendar-sync prefs
 * file). One JSON document, written atomically and synchronously. A missing, corrupt,
 * wrong-shaped or newer-version document reads as empty. Holds user ids and calendar ids only:
 * never tokens, never trip content.
 *
 * <p>Persisted shape: {@code {"v":1,"users":{"<user>":{"calendarId":"<id>"}}}}.
 */
public final class PrefsCalendarSyncStore implements CalendarSyncStore {

    static final String KEY = "calendar_sync";
    static final int FORMAT_VERSION = 1;

    private static final class UserState {
        @SerializedName("calendarId")
        String calendarId;
    }

    private static final class State {
        @SerializedName("v")
        int version = FORMAT_VERSION;
        @SerializedName("users")
        Map<String, UserState> users = new HashMap<>();
    }

    private final KeyValueStorage storage;
    private final Gson gson = new Gson();

    public PrefsCalendarSyncStore(KeyValueStorage storage) {
        this.storage = storage;
    }

    @Nullable
    @Override
    public synchronized String calendarId(@Nullable String userId) {
        if (userId == null || userId.isEmpty()) {
            return null;
        }
        UserState user = load().users.get(userId);
        return user == null || user.calendarId == null || user.calendarId.isEmpty()
                ? null : user.calendarId;
    }

    @Override
    public synchronized void saveCalendarId(String userId, String calendarId) {
        if (userId == null || userId.isEmpty() || calendarId == null || calendarId.trim().isEmpty()) {
            throw new IllegalArgumentException("user id and calendar id are required");
        }
        State state = load();
        UserState user = new UserState();
        user.calendarId = calendarId;
        state.users.put(userId, user);
        save(state);
    }

    @Override
    public synchronized void clearCalendarId(String userId) {
        State state = load();
        if (userId != null && state.users.remove(userId) != null) {
            save(state);
        }
    }

    private void save(State state) {
        state.version = FORMAT_VERSION;
        if (!storage.putStringSync(KEY, gson.toJson(state))) {
            throw new IllegalStateException("calendar id was not persisted");
        }
    }

    private State load() {
        String json = storage.getString(KEY);
        if (json == null || json.isEmpty()) {
            return new State();
        }
        try {
            return sanitised(gson.fromJson(json, State.class));
        } catch (RuntimeException e) {
            return new State(); // corrupt: treat as empty
        }
    }

    private static State sanitised(@Nullable State parsed) {
        State clean = new State();
        if (parsed == null || parsed.users == null || parsed.version > FORMAT_VERSION) {
            return clean; // unreadable, or written by a newer app: never guess
        }
        for (Map.Entry<String, UserState> entry : parsed.users.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null
                    && entry.getValue().calendarId != null) {
                clean.users.put(entry.getKey(), entry.getValue());
            }
        }
        return clean;
    }
}
