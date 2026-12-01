package com.itismob.s01.group01.tripfit.backup;

import static org.junit.Assert.assertEquals;

import com.itismob.s01.group01.tripfit.backup.TripBackupStatus.State;

import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class BackupStatusSummaryTest {

    private static Map<String, TripBackupStatus> statuses(Object... pairs) {
        Map<String, TripBackupStatus> map = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], new TripBackupStatus((State) pairs[i + 1], 1L, 1L));
        }
        return map;
    }

    private static Map<String, Long> pending(String... ids) {
        Map<String, Long> map = new HashMap<>();
        for (String id : ids) {
            map.put(id, 1L);
        }
        return map;
    }

    private static BackupStatusSummary summary(boolean signedIn, boolean enabled,
                                               Map<String, Long> pending,
                                               Map<String, TripBackupStatus> statuses) {
        return BackupStatusSummary.of(signedIn, enabled, pending, statuses);
    }

    @Test
    public void signedOut_winsOverEverything() {
        assertEquals(BackupStatusSummary.Kind.SIGNED_OUT,
                summary(false, true, pending("a"), statuses("a", State.FAILED)).kind);
    }

    @Test
    public void off_ignoresAnyLeftoverRecords() {
        BackupStatusSummary off = summary(true, false, pending("a"), statuses("a", State.FAILED));
        assertEquals(BackupStatusSummary.Kind.OFF, off.kind);
        assertEquals(0, off.count);
    }

    @Test
    public void onWithNothingRecorded_isOnIdle() {
        assertEquals(BackupStatusSummary.Kind.ON_IDLE,
                summary(true, true, Collections.emptyMap(), Collections.emptyMap()).kind);
    }

    @Test
    public void allBackedUp_isBackedUp() {
        BackupStatusSummary s = summary(true, true, Collections.emptyMap(),
                statuses("a", State.BACKED_UP, "b", State.BACKED_UP));
        assertEquals(BackupStatusSummary.Kind.BACKED_UP, s.kind);
        assertEquals(2, s.count);
    }

    @Test
    public void pendingAndRetryingTripsAreWaiting_withoutDoubleCounting() {
        BackupStatusSummary s = summary(true, true, pending("a", "b", "c"),
                statuses("a", State.PENDING, "b", State.FAILED_RETRY, "d", State.FAILED_RETRY,
                        "e", State.BACKED_UP));
        assertEquals(BackupStatusSummary.Kind.WAITING, s.kind);
        assertEquals("a, b, c(no status), d", 4, s.count);
    }

    @Test
    public void editedAfterBackup_isWaitingAgain() {
        BackupStatusSummary s = summary(true, true, pending("a"), statuses("a", State.BACKED_UP));
        assertEquals(BackupStatusSummary.Kind.WAITING, s.kind);
        assertEquals(1, s.count);
    }

    @Test
    public void failureStatesCountAsFailed_andOutrankWaiting() {
        BackupStatusSummary s = summary(true, true, pending("w"),
                statuses("w", State.PENDING, "f", State.FAILED, "l", State.TOO_LARGE,
                        "i", State.INVALID, "ok", State.BACKED_UP));
        assertEquals(BackupStatusSummary.Kind.FAILED, s.kind);
        assertEquals(3, s.count);
    }

    @Test
    public void failedStatusWins_evenWhenTheTripIsStillQueued() {
        BackupStatusSummary s = summary(true, true, pending("f"), statuses("f", State.FAILED));
        assertEquals(BackupStatusSummary.Kind.FAILED, s.kind);
        assertEquals(1, s.count);
    }

    @Test
    public void nullMapsAreTreatedAsEmpty() {
        assertEquals(BackupStatusSummary.Kind.ON_IDLE, summary(true, true, null, null).kind);
    }
}
