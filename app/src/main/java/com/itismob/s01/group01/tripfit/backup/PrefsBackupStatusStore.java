package com.itismob.s01.group01.tripfit.backup;

import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@link BackupStatusStore} over a {@link KeyValueStorage}. Meant for the same local-only file as
 * {@link PrefsBackupStateStore} ({@code LocalOnlyPrefs.BACKUP_STATE_FILE}), under its own key.
 * Holds ids, state names and timestamps only, never trip contents. Unreadable data reads as empty.
 */
public final class PrefsBackupStatusStore implements BackupStatusStore {

    static final String KEY = "backup_status";
    static final int FORMAT_VERSION = 1;

    private static final class Entry {
        @SerializedName("state")
        String state;
        @SerializedName("attempt")
        long lastAttemptMillis;
        @SerializedName("success")
        long lastSuccessMillis;
    }

    private static final class Doc {
        @SerializedName("v")
        int version = FORMAT_VERSION;
        @SerializedName("users")
        Map<String, Map<String, Entry>> users = new HashMap<>();
    }

    private final KeyValueStorage storage;
    private final Gson gson = new Gson();

    public PrefsBackupStatusStore(KeyValueStorage storage) {
        this.storage = storage;
    }

    @Override
    public synchronized void record(String userId, String tripId, TripBackupStatus.State state,
                                    long nowMillis) {
        Doc doc = load();
        Map<String, Entry> trips = doc.users.computeIfAbsent(userId, id -> new HashMap<>());
        Entry entry = trips.computeIfAbsent(tripId, id -> new Entry());
        entry.state = state.name();
        if (state != TripBackupStatus.State.PENDING) {
            entry.lastAttemptMillis = nowMillis;
        }
        if (state == TripBackupStatus.State.BACKED_UP) {
            entry.lastSuccessMillis = nowMillis;
        }
        save(doc);
    }

    @Nullable
    @Override
    public synchronized TripBackupStatus get(String userId, String tripId) {
        Map<String, Entry> trips = load().users.get(userId);
        return trips == null ? null : toStatus(trips.get(tripId));
    }

    @Override
    public synchronized Map<String, TripBackupStatus> forUser(String userId) {
        Map<String, TripBackupStatus> result = new LinkedHashMap<>();
        Map<String, Entry> trips = load().users.get(userId);
        if (trips != null) {
            trips.forEach((tripId, entry) -> {
                TripBackupStatus status = toStatus(entry);
                if (status != null) {
                    result.put(tripId, status);
                }
            });
        }
        return Collections.unmodifiableMap(result);
    }

    @Override
    public synchronized void forget(String userId, String tripId) {
        Doc doc = load();
        Map<String, Entry> trips = doc.users.get(userId);
        if (trips != null && trips.remove(tripId) != null) {
            if (trips.isEmpty()) {
                doc.users.remove(userId);
            }
            save(doc);
        }
    }

    @Override
    public synchronized void clearUser(String userId) {
        Doc doc = load();
        if (doc.users.remove(userId) != null) {
            save(doc);
        }
    }

    @Override
    public synchronized void discardOtherUsers(String currentUserId) {
        Doc doc = load();
        if (doc.users.keySet().retainAll(Collections.singleton(currentUserId))) {
            save(doc);
        }
    }

    @Nullable
    private static TripBackupStatus toStatus(@Nullable Entry entry) {
        if (entry == null || entry.state == null) {
            return null;
        }
        try {
            return new TripBackupStatus(TripBackupStatus.State.valueOf(entry.state),
                    entry.lastAttemptMillis, entry.lastSuccessMillis);
        } catch (IllegalArgumentException unknownState) {
            return null; // written by a newer app
        }
    }

    private void save(Doc doc) {
        doc.version = FORMAT_VERSION;
        if (!storage.putStringSync(KEY, gson.toJson(doc))) {
            throw new BackupStorageException("backup status was not persisted");
        }
    }

    private Doc load() {
        String json = storage.getString(KEY);
        if (json == null || json.isEmpty()) {
            return new Doc();
        }
        try {
            Doc parsed = gson.fromJson(json, Doc.class);
            if (parsed == null || parsed.users == null || parsed.version > FORMAT_VERSION) {
                return new Doc();
            }
            Doc clean = new Doc();
            parsed.users.forEach((user, trips) -> {
                if (user == null || trips == null) {
                    return;
                }
                Map<String, Entry> kept = new HashMap<>();
                trips.forEach((trip, entry) -> {
                    if (trip != null && entry != null) {
                        kept.put(trip, entry);
                    }
                });
                clean.users.put(user, kept);
            });
            return clean;
        } catch (RuntimeException e) {
            return new Doc();
        }
    }
}
