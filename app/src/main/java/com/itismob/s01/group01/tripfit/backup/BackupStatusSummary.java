package com.itismob.s01.group01.tripfit.backup;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * What the Profile status line says about backup, reduced from the queue and the per-trip status
 * records to one kind and a trip count. Pure: no Android, no I/O.
 */
public final class BackupStatusSummary {

    public enum Kind {
        /** Nobody is signed in. */
        SIGNED_OUT,
        /** The user has not turned backup on. */
        OFF,
        /** On, with nothing recorded yet. */
        ON_IDLE,
        /** On, and {@code count} trips are backed up and none is owed. */
        BACKED_UP,
        /** On, and {@code count} trips are queued or will retry by themselves. */
        WAITING,
        /** On, and {@code count} trips will not upload until something changes (failed, too large, invalid). */
        FAILED
    }

    public final Kind kind;
    public final int count;

    private BackupStatusSummary(Kind kind, int count) {
        this.kind = kind;
        this.count = count;
    }

    /**
     * @param pending  trip id to revision of trips queued for upload (null counts as empty)
     * @param statuses trip id to last recorded status (null counts as empty)
     */
    public static BackupStatusSummary of(boolean signedIn, boolean enabled,
                                         Map<String, Long> pending,
                                         Map<String, TripBackupStatus> statuses) {
        if (!signedIn) {
            return new BackupStatusSummary(Kind.SIGNED_OUT, 0);
        }
        if (!enabled) {
            return new BackupStatusSummary(Kind.OFF, 0);
        }
        Set<String> ids = new HashSet<>();
        if (pending != null) {
            ids.addAll(pending.keySet());
        }
        if (statuses != null) {
            ids.addAll(statuses.keySet());
        }
        int failed = 0;
        int waiting = 0;
        int backedUp = 0;
        for (String tripId : ids) {
            TripBackupStatus recorded = statuses == null ? null : statuses.get(tripId);
            boolean queued = pending != null && pending.containsKey(tripId);
            switch (classify(recorded, queued)) {
                case FAILED:
                    failed++;
                    break;
                case WAITING:
                    waiting++;
                    break;
                default:
                    backedUp++;
            }
        }
        if (failed > 0) {
            return new BackupStatusSummary(Kind.FAILED, failed);
        }
        if (waiting > 0) {
            return new BackupStatusSummary(Kind.WAITING, waiting);
        }
        return backedUp > 0 ? new BackupStatusSummary(Kind.BACKED_UP, backedUp)
                : new BackupStatusSummary(Kind.ON_IDLE, 0);
    }

    private static Kind classify(TripBackupStatus recorded, boolean queued) {
        if (recorded == null) {
            return Kind.WAITING; // queued, nothing attempted yet
        }
        switch (recorded.state) {
            case FAILED:
            case TOO_LARGE:
            case INVALID:
                return Kind.FAILED;
            case PENDING:
            case FAILED_RETRY:
                return Kind.WAITING;
            default: // BACKED_UP: owed again when edited since
                return queued ? Kind.WAITING : Kind.BACKED_UP;
        }
    }
}
