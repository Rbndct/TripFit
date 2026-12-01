package com.itismob.s01.group01.tripfit.backup;

import androidx.annotation.Nullable;

import java.util.Map;
import java.util.function.Supplier;

/**
 * Defers building the real {@link BackupStatusStore} (it opens the prefs file) until the first
 * call, which happens on a background thread. {@code source} must return the same instance each time.
 */
public final class LazyBackupStatusStore implements BackupStatusStore {

    private final Supplier<BackupStatusStore> source;

    public LazyBackupStatusStore(Supplier<BackupStatusStore> source) {
        this.source = source;
    }

    @Override
    public void record(String userId, String tripId, TripBackupStatus.State state, long nowMillis) {
        source.get().record(userId, tripId, state, nowMillis);
    }

    @Nullable
    @Override
    public TripBackupStatus get(String userId, String tripId) {
        return source.get().get(userId, tripId);
    }

    @Override
    public Map<String, TripBackupStatus> forUser(String userId) {
        return source.get().forUser(userId);
    }

    @Override
    public void forget(String userId, String tripId) {
        source.get().forget(userId, tripId);
    }

    @Override
    public void clearUser(String userId) {
        source.get().clearUser(userId);
    }

    @Override
    public void discardOtherUsers(String currentUserId) {
        source.get().discardOtherUsers(currentUserId);
    }
}
