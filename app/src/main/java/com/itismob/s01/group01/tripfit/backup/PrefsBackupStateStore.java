package com.itismob.s01.group01.tripfit.backup;

import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * {@link BackupStateStore} over a {@link KeyValueStorage} (the local-only backup-state prefs file).
 * One JSON document holds every user, so each change is a single atomic synchronous write; a write
 * that does not persist throws {@link BackupStorageException} and records nothing. A missing,
 * corrupt, wrong-shaped or newer-version document reads as empty. Revisions survive
 * {@link #clearUser} so they never repeat. Holds ids and numbers only, never trip contents.
 *
 * <p>Persisted shape: {@code {"v":1,"users":{"<user>":{"revisions":{"<trip>":n},"pending":["<trip>"]}}}}.
 * The names are pinned with {@link SerializedName} so minification cannot change the file format.
 */
public final class PrefsBackupStateStore implements BackupStateStore {

    static final String KEY = "backup_state";
    static final int FORMAT_VERSION = 1;

    private static final class UserState {
        @SerializedName("revisions")
        Map<String, Long> revisions = new HashMap<>();
        @SerializedName("pending")
        Set<String> pending = new LinkedHashSet<>();
    }

    private static final class State {
        @SerializedName("v")
        int version = FORMAT_VERSION;
        @SerializedName("users")
        Map<String, UserState> users = new HashMap<>();
    }

    private final KeyValueStorage storage;
    private final Gson gson = new Gson();

    public PrefsBackupStateStore(KeyValueStorage storage) {
        this.storage = storage;
    }

    @Override
    public synchronized long markDirty(String userId, String tripId) {
        State state = load();
        long next = bump(userOf(state, userId), tripId);
        save(state);
        return next;
    }

    @Override
    public synchronized Map<String, Long> markAllDirty(String userId, Collection<String> tripIds) {
        Map<String, Long> revisions = new LinkedHashMap<>();
        if (tripIds == null || tripIds.isEmpty()) {
            return Collections.unmodifiableMap(revisions);
        }
        State state = load();
        UserState user = userOf(state, userId);
        for (String tripId : tripIds) {
            if (tripId != null) {
                revisions.put(tripId, bump(user, tripId));
            }
        }
        if (!revisions.isEmpty()) {
            save(state);
        }
        return Collections.unmodifiableMap(revisions);
    }

    @Override
    public synchronized Map<String, Long> pending(String userId) {
        UserState user = load().users.get(userId);
        Map<String, Long> result = new LinkedHashMap<>();
        if (user != null) {
            for (String tripId : user.pending) {
                Long revision = user.revisions.get(tripId);
                result.put(tripId, revision == null ? 1L : revision);
            }
        }
        return Collections.unmodifiableMap(result);
    }

    @Override
    public synchronized boolean compareAndClear(String userId, String tripId, long revision) {
        State state = load();
        UserState user = state.users.get(userId);
        if (user == null || !user.pending.contains(tripId)) {
            return false;
        }
        Long current = user.revisions.get(tripId);
        if (current == null || current != revision) {
            return false;
        }
        user.pending.remove(tripId);
        save(state);
        return true;
    }

    @Override
    public synchronized void clearUser(String userId) {
        State state = load();
        UserState user = state.users.get(userId);
        if (user != null && !user.pending.isEmpty()) {
            user.pending.clear(); // revisions stay: they must never repeat
            save(state);
        }
    }

    @Override
    public synchronized void forgetTrip(String userId, String tripId) {
        State state = load();
        UserState user = state.users.get(userId);
        if (user == null) {
            return;
        }
        boolean changed = user.pending.remove(tripId);
        changed |= user.revisions.remove(tripId) != null;
        if (user.revisions.isEmpty() && user.pending.isEmpty()) {
            state.users.remove(userId);
            changed = true;
        }
        if (changed) {
            save(state);
        }
    }

    @Override
    public synchronized void discardOtherUsers(String currentUserId) {
        State state = load();
        if (state.users.keySet().retainAll(Collections.singleton(currentUserId))) {
            save(state);
        }
    }

    @Override
    public synchronized Set<String> users() {
        Set<String> queued = new HashSet<>();
        for (Map.Entry<String, UserState> entry : load().users.entrySet()) {
            if (!entry.getValue().pending.isEmpty()) {
                queued.add(entry.getKey());
            }
        }
        return Collections.unmodifiableSet(queued);
    }

    private static long bump(UserState user, String tripId) {
        Long last = user.revisions.get(tripId);
        long next = last == null ? 1L : last + 1L;
        user.revisions.put(tripId, next);
        user.pending.add(tripId);
        return next;
    }

    private static UserState userOf(State state, String userId) {
        return state.users.computeIfAbsent(userId, id -> new UserState());
    }

    private void save(State state) {
        state.version = FORMAT_VERSION;
        if (!storage.putStringSync(KEY, gson.toJson(state))) {
            throw new BackupStorageException("backup state was not persisted");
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
            UserState user = entry.getValue();
            if (entry.getKey() == null || user == null) {
                continue;
            }
            UserState copy = new UserState();
            if (user.revisions != null) {
                user.revisions.forEach((trip, rev) -> {
                    if (trip != null && rev != null) {
                        copy.revisions.put(trip, rev);
                    }
                });
            }
            if (user.pending != null) {
                for (String trip : user.pending) {
                    if (trip != null) {
                        copy.pending.add(trip);
                    }
                }
            }
            clean.users.put(entry.getKey(), copy);
        }
        return clean;
    }
}
