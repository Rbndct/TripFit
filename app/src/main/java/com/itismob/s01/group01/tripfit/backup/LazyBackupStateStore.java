package com.itismob.s01.group01.tripfit.backup;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Defers building the real {@link BackupStateStore} until the first call, which in the app happens
 * on the backup executor: building it opens the prefs file, which must not happen at launch or on
 * the main thread. The {@code source} must return the same instance every time (the app's
 * memoising accessor).
 */
public final class LazyBackupStateStore implements BackupStateStore {

    private final Supplier<BackupStateStore> source;

    public LazyBackupStateStore(Supplier<BackupStateStore> source) {
        this.source = source;
    }

    @Override
    public long markDirty(String userId, String tripId) {
        return source.get().markDirty(userId, tripId);
    }

    @Override
    public Map<String, Long> markAllDirty(String userId, Collection<String> tripIds) {
        return source.get().markAllDirty(userId, tripIds);
    }

    @Override
    public void forgetTrip(String userId, String tripId) {
        source.get().forgetTrip(userId, tripId);
    }

    @Override
    public Map<String, Long> pending(String userId) {
        return source.get().pending(userId);
    }

    @Override
    public boolean compareAndClear(String userId, String tripId, long revision) {
        return source.get().compareAndClear(userId, tripId, revision);
    }

    @Override
    public void clearUser(String userId) {
        source.get().clearUser(userId);
    }

    @Override
    public void discardOtherUsers(String currentUserId) {
        source.get().discardOtherUsers(currentUserId);
    }

    @Override
    public Set<String> users() {
        return source.get().users();
    }
}
