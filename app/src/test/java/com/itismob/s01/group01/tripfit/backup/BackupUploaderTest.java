package com.itismob.s01.group01.tripfit.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.prototype.InMemoryKeyValueStorage;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class BackupUploaderTest {

    private static final String USER = "user-a";
    private static final String OTHER = "user-b";
    private static final String TRIP = "11111111-1111-4111-8111-111111111111";
    private static final String SECRET = "SECRET-TRIP-CONTENT-Tokyo";
    private static final int MAX = 6;
    private static final long NOW = 1_700_000_000_000L;

    /** Real state store that also reports the order of calls. */
    private static final class RecordingState implements BackupStateStore {
        final BackupStateStore delegate = new PrefsBackupStateStore(new InMemoryKeyValueStorage());
        final List<String> events;

        RecordingState(List<String> events) {
            this.events = events;
        }

        @Override
        public long markDirty(String userId, String tripId) {
            return delegate.markDirty(userId, tripId);
        }

        @Override
        public Map<String, Long> markAllDirty(String userId, Collection<String> tripIds) {
            return delegate.markAllDirty(userId, tripIds);
        }

        @Override
        public Map<String, Long> pending(String userId) {
            events.add("pending");
            return delegate.pending(userId);
        }

        @Override
        public boolean compareAndClear(String userId, String tripId, long revision) {
            events.add("clear");
            return delegate.compareAndClear(userId, tripId, revision);
        }

        @Override
        public void clearUser(String userId) {
            delegate.clearUser(userId);
        }

        @Override
        public void forgetTrip(String userId, String tripId) {
            events.add("forget");
            delegate.forgetTrip(userId, tripId);
        }

        @Override
        public void discardOtherUsers(String currentUserId) {
            delegate.discardOtherUsers(currentUserId);
        }

        @Override
        public Set<String> users() {
            return delegate.users();
        }
    }

    private final List<String> events = new ArrayList<>();
    private final List<String> uploadedTrips = new ArrayList<>();
    private RecordingState state;
    private BackupStatusStore status;
    private RecordingBackupLog log;
    private volatile String sessionUser;
    private volatile String owner;
    private volatile boolean consent;
    private volatile boolean tripExists;
    private volatile boolean stopped;
    private volatile RuntimeException buildFault;
    private Runnable onBuild;
    private Runnable onUpload;
    private UploadOutcome uploadOutcome;
    private BackupUploader uploader;

    @Before
    public void setUp() {
        events.clear();
        uploadedTrips.clear();
        state = new RecordingState(events);
        status = new PrefsBackupStatusStore(new InMemoryKeyValueStorage());
        log = new RecordingBackupLog();
        sessionUser = USER;
        owner = USER;
        consent = true;
        tripExists = true;
        stopped = false;
        buildFault = null;
        onBuild = null;
        onUpload = null;
        uploadOutcome = UploadOutcome.SUCCESS;
        BackupSnapshotSource source = new BackupSnapshotSource() {
            @Override
            public boolean tripExists(String tripId) {
                return tripExists;
            }

            @Nullable
            @Override
            public TripSnapshot build(String tripId) {
                events.add("build");
                if (buildFault != null) {
                    throw buildFault;
                }
                if (onBuild != null) {
                    onBuild.run();
                }
                return tripExists
                        ? TripSnapshot.ok(tripId, "{\"name\":\"" + SECRET + "\"}", 30, 30)
                        : null;
            }
        };
        uploader = new BackupUploader(() -> sessionUser, tripId -> owner, u -> consent, state, status,
                source, (userId, snapshot) -> {
                    events.add("upload");
                    uploadedTrips.add(userId + "/" + snapshot.getTripId());
                    if (onUpload != null) {
                        onUpload.run();
                    }
                    return uploadOutcome;
                }, () -> NOW, log, MAX);
    }

    /** Runs the way the worker does: with its "stopped" flag. */
    private BackupUploader.Result runStoppable(int attempt) {
        return uploader.run(USER, TRIP, attempt, () -> stopped);
    }

    private long markDirty() {
        return state.markDirty(USER, TRIP);
    }

    @Test
    public void success_clearsDirtyWhenRevisionUnchanged() {
        markDirty();

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.SUCCESS, result.outcome());
        assertFalse(result.reschedule());
        assertTrue(state.delegate.pending(USER).isEmpty());
        assertEquals(new TripBackupStatus(TripBackupStatus.State.BACKED_UP, NOW, NOW),
                status.get(USER, TRIP));
        assertEquals(List.of(USER + "/" + TRIP), uploadedTrips);
    }

    @Test
    public void revisionChangedDuringUpload_keepsDirtyAndReschedules() {
        long first = markDirty();
        onUpload = this::markDirty; // an edit lands while the upload is in flight

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.SUCCESS, result.outcome());
        assertTrue(result.reschedule());
        Long kept = state.delegate.pending(USER).get(TRIP);
        assertNotNull(kept);
        assertTrue(kept > first);
        assertEquals(TripBackupStatus.State.PENDING, status.get(USER, TRIP).state);
        assertEquals(NOW, status.get(USER, TRIP).lastSuccessMillis);
    }

    @Test
    public void retryable_returnsRetryWithinCap() {
        markDirty();
        uploadOutcome = UploadOutcome.RETRYABLE;

        BackupUploader.Result result = uploader.run(USER, TRIP, MAX - 2);

        assertEquals(WorkOutcome.RETRY, result.outcome());
        assertFalse(result.reschedule());
        assertTrue(state.delegate.pending(USER).containsKey(TRIP));
        assertEquals(TripBackupStatus.State.FAILED_RETRY, status.get(USER, TRIP).state);
    }

    @Test
    public void retryable_atCap_recordsFailedAndStops() {
        markDirty();
        uploadOutcome = UploadOutcome.RETRYABLE;

        BackupUploader.Result result = uploader.run(USER, TRIP, MAX - 1);

        assertEquals(WorkOutcome.FAILURE, result.outcome());
        assertTrue(state.delegate.pending(USER).containsKey(TRIP));
        assertEquals("at the cap nothing retries automatically any more",
                TripBackupStatus.State.FAILED, status.get(USER, TRIP).state);
    }

    @Test
    public void signedOut_keepsDirtyAndDoesNotUpload() {
        markDirty();
        sessionUser = null;

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertTrue(uploadedTrips.isEmpty());
        assertTrue(state.delegate.pending(USER).containsKey(TRIP));
    }

    @Test
    public void uploaderReportsSignedOut_keepsDirtyAndSkips() {
        markDirty();
        uploadOutcome = UploadOutcome.SIGNED_OUT;

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertTrue(state.delegate.pending(USER).containsKey(TRIP));
        assertNull(status.get(USER, TRIP));
    }

    @Test
    public void sessionUserDiffersFromJobUser_noNetwork() {
        markDirty();
        sessionUser = OTHER;

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertTrue(uploadedTrips.isEmpty());
        assertFalse(events.contains("build"));
        assertTrue(state.delegate.pending(USER).containsKey(TRIP));
    }

    @Test
    public void sessionUserChangesBeforeUpload_noUpload() {
        markDirty();
        onBuild = () -> sessionUser = OTHER;

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertTrue(uploadedTrips.isEmpty());
        assertTrue(state.delegate.pending(USER).containsKey(TRIP));
    }

    @Test
    public void tripOwnerDiffers_noUpload() {
        markDirty();
        owner = OTHER;

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertTrue(uploadedTrips.isEmpty());
        assertFalse(events.contains("build"));
        assertTrue(state.delegate.pending(USER).containsKey(TRIP));
    }

    @Test
    public void ownerChangesBeforeUpload_noUpload() {
        markDirty();
        onBuild = () -> owner = OTHER;

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertTrue(uploadedTrips.isEmpty());
        assertTrue(state.delegate.pending(USER).containsKey(TRIP));
    }

    @Test
    public void consentOffAtRunTime_dropsWithoutUpload() {
        markDirty();
        consent = false;

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertTrue(uploadedTrips.isEmpty());
        assertFalse(events.contains("build"));
        assertTrue(state.delegate.pending(USER).isEmpty());
    }

    @Test
    public void consentTurnedOffBeforeUpload_noUpload() {
        markDirty();
        onBuild = () -> consent = false;

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertTrue(uploadedTrips.isEmpty());
    }

    @Test
    public void uploaderReportsDisabled_dropsSilently() {
        markDirty();
        uploadOutcome = UploadOutcome.DISABLED;

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertTrue(state.delegate.pending(USER).isEmpty());
        assertNull(status.get(USER, TRIP));
    }

    @Test
    public void tooLarge_recordsStatusKeepsDirtyNoRetry() {
        markDirty();
        uploadOutcome = UploadOutcome.TOO_LARGE;

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.FAILURE, result.outcome());
        assertFalse(result.reschedule());
        assertTrue(state.delegate.pending(USER).containsKey(TRIP));
        assertEquals(TripBackupStatus.State.TOO_LARGE, status.get(USER, TRIP).state);
    }

    @Test
    public void invalid_sameAsTooLarge() {
        markDirty();
        uploadOutcome = UploadOutcome.INVALID;

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.FAILURE, result.outcome());
        assertTrue(state.delegate.pending(USER).containsKey(TRIP));
        assertEquals(TripBackupStatus.State.INVALID, status.get(USER, TRIP).state);
    }

    @Test
    public void permanent_recordsStatusKeepsDirty() {
        markDirty();
        uploadOutcome = UploadOutcome.PERMANENT;

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.FAILURE, result.outcome());
        assertTrue(state.delegate.pending(USER).containsKey(TRIP));
        assertEquals(TripBackupStatus.State.FAILED, status.get(USER, TRIP).state);
    }

    @Test
    public void tripMissingLocally_forgetsAndClears() {
        markDirty();
        status.record(USER, TRIP, TripBackupStatus.State.PENDING, NOW);
        tripExists = false;
        owner = null;

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertTrue(uploadedTrips.isEmpty());
        assertTrue(state.delegate.pending(USER).isEmpty());
        assertNull(status.get(USER, TRIP));
    }

    @Test
    public void tripDeletedWhileBuilding_forgetsAndClears() {
        markDirty();
        onBuild = () -> tripExists = false;

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertTrue(uploadedTrips.isEmpty());
        assertTrue(state.delegate.pending(USER).isEmpty());
    }

    @Test
    public void nothingPending_skipsWithoutBuildingOrUploading() {
        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertFalse(events.contains("build"));
        assertTrue(uploadedTrips.isEmpty());
    }

    @Test
    public void snapshotBuiltAfterReadingPendingRevision() {
        markDirty();

        uploader.run(USER, TRIP, 0);

        assertEquals(List.of("pending", "build", "upload", "clear"), events);
    }

    @Test
    public void neverLogsTripContent() {
        markDirty();
        buildFault = new IllegalStateException(SECRET, new RuntimeException(SECRET));

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.RETRY, result.outcome());
        assertFalse("a fault must be reported", log.errors().isEmpty());
        for (Throwable error : log.errors()) {
            for (Throwable t = error; t != null; t = t.getCause()) {
                assertFalse(String.valueOf(t.getMessage()).contains(SECRET));
                assertFalse(t.toString().contains(SECRET));
            }
        }
        assertFalse(log.tags().toString().contains(SECRET));
        assertFalse(result.toString().contains(SECRET));
        assertFalse(result.toString().contains(TRIP));
        assertEquals(Collections.emptyList(), uploadedTrips);
    }

    @Test
    public void faultAtCap_stopsInsteadOfRetrying() {
        markDirty();
        buildFault = new IllegalStateException(SECRET);

        BackupUploader.Result result = uploader.run(USER, TRIP, MAX - 1);

        assertEquals(WorkOutcome.FAILURE, result.outcome());
        assertTrue(state.delegate.pending(USER).containsKey(TRIP));
        assertEquals(TripBackupStatus.State.FAILED, status.get(USER, TRIP).state);
    }

    @Test
    public void faultBelowCap_recordsFailedRetry() {
        markDirty();
        buildFault = new IllegalStateException(SECRET);

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertEquals(WorkOutcome.RETRY, result.outcome());
        assertEquals(TripBackupStatus.State.FAILED_RETRY, status.get(USER, TRIP).state);
    }

    // ---- stopped worker ----

    @Test
    public void stoppedBeforeUpload_sendsNothingAndWritesNoStatus() {
        markDirty();
        onBuild = () -> stopped = true; // cancelled while the snapshot was being built

        BackupUploader.Result result = runStoppable(0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertFalse(result.reschedule());
        assertTrue(uploadedTrips.isEmpty());
        assertNull(status.get(USER, TRIP));
        assertTrue(state.delegate.pending(USER).containsKey(TRIP));
    }

    @Test
    public void stoppedDuringUpload_neverClearsRecordsOrRequeues() {
        markDirty();
        onUpload = () -> stopped = true;

        BackupUploader.Result result = runStoppable(0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertFalse(result.reschedule());
        assertNull(status.get(USER, TRIP));
        assertTrue("stays owed: the replacing job or the next launch uploads it",
                state.delegate.pending(USER).containsKey(TRIP));
    }

    @Test
    public void stoppedDuringUploadWithNewerEdit_neverRequeues() {
        markDirty();
        onUpload = () -> {
            markDirty(); // the edit that replaced (and so stopped) this job
            stopped = true;
        };

        BackupUploader.Result result = runStoppable(0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertFalse(result.reschedule());
        assertNull(status.get(USER, TRIP));
    }

    @Test
    public void stoppedDuringRetryableUpload_writesNoStatusAndDoesNotRetry() {
        markDirty();
        uploadOutcome = UploadOutcome.RETRYABLE;
        onUpload = () -> stopped = true;

        BackupUploader.Result result = runStoppable(0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertNull(status.get(USER, TRIP));
    }

    @Test
    public void stoppedWhenAFaultHappens_writesNoStatus() {
        markDirty();
        stopped = true;
        buildFault = new IllegalStateException(SECRET);
        onBuild = null;

        BackupUploader.Result result = runStoppable(0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertNull(status.get(USER, TRIP));
    }

    @Test
    public void notStopped_behavesLikeTheThreeArgumentRun() {
        markDirty();

        BackupUploader.Result result = runStoppable(0);

        assertEquals(WorkOutcome.SUCCESS, result.outcome());
        assertEquals(TripBackupStatus.State.BACKED_UP, status.get(USER, TRIP).state);
    }

    // ---- sign-out during the upload ----

    @Test
    public void signOutDuringUpload_queueClearedAndSessionGone_noRequeueNoStatus() {
        markDirty();
        onUpload = () -> {
            markDirty(); // an edit lands
            state.delegate.clearUser(USER); // then sign-out empties the queue...
            sessionUser = null; // ...and the session
        };

        BackupUploader.Result result = runStoppable(0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertFalse(result.reschedule());
        assertNull("no PENDING status for the signed-out user", status.get(USER, TRIP));
        assertTrue(state.delegate.pending(USER).isEmpty());
    }

    @Test
    public void signOutDuringUpload_sessionGoneButQueueNotYetCleared_noRequeueNoStatus() {
        markDirty();
        onUpload = () -> {
            markDirty();
            sessionUser = null;
        };

        BackupUploader.Result result = runStoppable(0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertFalse(result.reschedule());
        assertNull(status.get(USER, TRIP));
    }

    @Test
    public void signOutDuringUpload_otherAccountSignedIn_noRequeueNoStatus() {
        markDirty();
        onUpload = () -> {
            markDirty();
            sessionUser = OTHER;
        };

        BackupUploader.Result result = runStoppable(0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertFalse(result.reschedule());
        assertNull(status.get(USER, TRIP));
    }

    @Test
    public void queueClearedDuringUploadButSessionStays_noRequeueNoStatus() {
        markDirty();
        onUpload = () -> {
            markDirty();
            state.delegate.clearUser(USER);
        };

        BackupUploader.Result result = runStoppable(0);

        assertEquals(WorkOutcome.SKIP, result.outcome());
        assertFalse(result.reschedule());
        assertNull(status.get(USER, TRIP));
    }

    @Test
    public void newerEditDuringUpload_sameSessionStillOwed_requeuesWithPendingStatus() {
        markDirty();
        onUpload = this::markDirty;

        BackupUploader.Result result = runStoppable(0);

        assertEquals(WorkOutcome.SUCCESS, result.outcome());
        assertTrue(result.reschedule());
        assertEquals(TripBackupStatus.State.PENDING, status.get(USER, TRIP).state);
    }

    @Test
    public void consentWithdrawnDuringUpload_writesNoStatusForAnyOutcome() {
        for (UploadOutcome outcome : new UploadOutcome[]{UploadOutcome.SUCCESS,
                UploadOutcome.RETRYABLE, UploadOutcome.TOO_LARGE, UploadOutcome.INVALID,
                UploadOutcome.PERMANENT}) {
            status.clearUser(USER);
            consent = true;
            markDirty();
            uploadOutcome = outcome;
            onUpload = () -> consent = false; // the user switches backup off mid-upload

            BackupUploader.Result result = uploader.run(USER, TRIP, 0);

            assertNull("no status after OFF for " + outcome, status.get(USER, TRIP));
            assertFalse("no follow-up after OFF for " + outcome, result.reschedule());
            assertTrue("queue stays clear for " + outcome, state.delegate.pending(USER).isEmpty());
        }
    }

    @Test
    public void consentWithdrawnDuringUpload_noFollowUpEvenWhenEditedMeanwhile() {
        markDirty();
        onUpload = () -> {
            markDirty();
            consent = false;
        };

        BackupUploader.Result result = uploader.run(USER, TRIP, 0);

        assertFalse(result.reschedule());
        assertNull(status.get(USER, TRIP));
    }
}
