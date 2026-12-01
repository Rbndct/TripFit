package com.itismob.s01.group01.tripfit.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import static org.junit.Assert.assertNull;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.ContextWrapper;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.work.Data;
import androidx.work.ListenableWorker;
import androidx.work.WorkInfo;
import androidx.work.testing.TestListenableWorkerBuilder;

import com.itismob.s01.group01.tripfit.TripFitTestApp;
import com.itismob.s01.group01.tripfit.prototype.InMemoryKeyValueStorage;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@RunWith(AndroidJUnit4.class)
@SuppressLint("RestrictedApi") // ListenableWorker.stop is the only way to stop a worker built by hand
public class TripBackupWorkerTest {

    /** Remembers which scheduling call the worker used. */
    private static final class RecordingScheduler implements BackupScheduler {
        final List<String> schedules = Collections.synchronizedList(new ArrayList<>());
        final List<String> followUps = Collections.synchronizedList(new ArrayList<>());
        volatile boolean failing;

        @Override
        public void schedule(String userId, String tripId) {
            schedules.add(userId + "/" + tripId);
        }

        @Override
        public void scheduleFollowUp(String userId, String tripId) {
            if (failing) {
                throw new IllegalStateException("scheduler down");
            }
            followUps.add(userId + "/" + tripId);
        }

        @Override
        public void cancelAll(String userId) {
        }

        @Override
        public void cancelEverything() {
        }
    }

    /** An Application that is not ready yet: it has no uploader. */
    private static final class NotReadyEnvironment extends ContextWrapper
            implements BackupWorkerEnvironment {
        NotReadyEnvironment(Context base) {
            super(base);
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }

        @Override
        public BackupUploader backupUploader() {
            return null;
        }

        @Override
        public BackupScheduler backupScheduler() {
            throw new AssertionError("must not be used");
        }

        @Override
        public BackupLog backupLog() {
            throw new AssertionError("must not be used");
        }

        @Override
        public boolean isBackupEnabled(String userId) {
            throw new AssertionError("must not be used");
        }
    }

    private static final String USER = "user-a";
    private static final String TRIP = "11111111-1111-4111-8111-111111111111";

    private TripFitTestApp app;
    private BackupStateStore state;
    private BackupStatusStore status;
    private RecordingScheduler scheduler;
    private volatile String sessionUser;
    private volatile UploadOutcome outcome;
    private volatile Runnable onUpload;
    private volatile ListenableWorker current;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        state = new PrefsBackupStateStore(new InMemoryKeyValueStorage());
        status = new PrefsBackupStatusStore(new InMemoryKeyValueStorage());
        scheduler = new RecordingScheduler();
        onUpload = null;
        current = null;
        app.setBackupSchedulerOverride(scheduler);
        sessionUser = USER;
        outcome = UploadOutcome.SUCCESS;
        BackupSnapshotSource source = new BackupSnapshotSource() {
            @Override
            public boolean tripExists(String tripId) {
                return true;
            }

            @Override
            public TripSnapshot build(String tripId) {
                return TripSnapshot.ok(tripId, "{}", 2, 2);
            }
        };
        app.setBackupUploaderOverride(new BackupUploader(() -> sessionUser, tripId -> USER,
                userId -> app.backupSettingsForTest().isBackupEnabled(userId), state, status, source, (userId, snapshot) -> {
                    Runnable hook = onUpload;
                    if (hook != null) {
                        hook.run();
                    }
                    return outcome;
                }, () -> 1L, BackupLog.NONE, BackupUploader.DEFAULT_MAX_ATTEMPTS));
        state.markDirty(USER, TRIP);
        app.backupSettingsForTest().setBackupEnabled(USER, true); // the worker re-checks it
    }

    @After
    public void tearDown() {
        app.backupSettingsForTest().setBackupEnabled(USER, false);
        app.setBackupUploaderOverride(null);
        app.setBackupSchedulerOverride(null);
        app.setBackupLogOverride(null);
    }

    private ListenableWorker.Result run(int runAttemptCount) throws Exception {
        Context context = app;
        Data input = new Data.Builder().putString("userId", USER).putString("tripId", TRIP).build();
        TripBackupWorker worker = TestListenableWorkerBuilder.from(context, TripBackupWorker.class)
                .setInputData(input)
                .setRunAttemptCount(runAttemptCount)
                .build();
        current = worker;
        return worker.doWork();
    }

    private void stopCurrent() {
        current.stop(WorkInfo.STOP_REASON_CANCELLED_BY_APP);
    }

    @Test
    public void worker_mapsUploaderOutcomesToResults() throws Exception {
        assertResult(UploadOutcome.SUCCESS, ListenableWorker.Result.success());
        assertResult(UploadOutcome.RETRYABLE, ListenableWorker.Result.retry());
        assertResult(UploadOutcome.TOO_LARGE, ListenableWorker.Result.failure());
        assertResult(UploadOutcome.INVALID, ListenableWorker.Result.failure());
        assertResult(UploadOutcome.PERMANENT, ListenableWorker.Result.failure());
        assertResult(UploadOutcome.SIGNED_OUT, ListenableWorker.Result.success());
        assertResult(UploadOutcome.DISABLED, ListenableWorker.Result.success());
    }

    private void assertResult(UploadOutcome uploaderOutcome, ListenableWorker.Result expected)
            throws Exception {
        state.markDirty(USER, TRIP); // a previous case may have cleared it
        outcome = uploaderOutcome;
        assertEquals(uploaderOutcome.name(), expected, run(0));
    }

    @Test
    public void worker_retryStopsAtCap() throws Exception {
        outcome = UploadOutcome.RETRYABLE;

        assertEquals(ListenableWorker.Result.retry(),
                run(BackupUploader.DEFAULT_MAX_ATTEMPTS - 2));
        assertEquals(ListenableWorker.Result.failure(),
                run(BackupUploader.DEFAULT_MAX_ATTEMPTS - 1));
        assertTrue(state.pending(USER).containsKey(TRIP)); // stays dirty for the next change/launch
        assertEquals(TripBackupStatus.State.FAILED, status.get(USER, TRIP).state);
    }

    @Test
    public void worker_belowTheCap_recordsFailedRetry() throws Exception {
        outcome = UploadOutcome.RETRYABLE;

        assertEquals(ListenableWorker.Result.retry(), run(0));

        assertEquals(TripBackupStatus.State.FAILED_RETRY, status.get(USER, TRIP).state);
    }

    @Test
    public void worker_newerEditDuringUpload_requeuesWithTheFollowUpPolicy() throws Exception {
        onUpload = () -> state.markDirty(USER, TRIP);

        assertEquals(ListenableWorker.Result.success(), run(0));

        assertEquals(Collections.singletonList(USER + "/" + TRIP), scheduler.followUps);
        assertTrue("never the REPLACE path, which would cancel this very job",
                scheduler.schedules.isEmpty());
    }

    @Test
    public void worker_consentWithdrawnDuringUpload_neverRequeuesNorWritesStatus() throws Exception {
        onUpload = () -> {
            state.markDirty(USER, TRIP); // a newer edit would normally earn a follow-up run
            app.backupSettingsForTest().setBackupEnabled(USER, false);
        };

        run(0);

        assertTrue(scheduler.followUps.isEmpty());
        assertTrue(scheduler.schedules.isEmpty());
        assertNull(status.get(USER, TRIP));
    }

    @Test
    public void worker_stoppedBeforeItRuns_neverUploadsOrRequeues() throws Exception {
        Data input = new Data.Builder().putString("userId", USER).putString("tripId", TRIP).build();
        TripBackupWorker worker = TestListenableWorkerBuilder.from((Context) app, TripBackupWorker.class)
                .setInputData(input).build();
        current = worker;
        onUpload = () -> {
            throw new AssertionError("a stopped worker must not upload");
        };
        stopCurrent();

        worker.doWork();

        assertTrue(scheduler.followUps.isEmpty());
        assertTrue(scheduler.schedules.isEmpty());
        assertNull(status.get(USER, TRIP));
    }

    @Test
    public void worker_stoppedDuringUploadWithNewerEdit_neverRequeuesNorWritesStatus() throws Exception {
        onUpload = () -> {
            state.markDirty(USER, TRIP); // the edit that replaces this job
            stopCurrent();
        };

        run(0);

        assertTrue(scheduler.followUps.isEmpty());
        assertTrue(scheduler.schedules.isEmpty());
        assertNull(status.get(USER, TRIP));
    }

    @Test
    public void worker_signOutDuringUpload_leavesNoNewJobAndNoPendingStatus() throws Exception {
        onUpload = () -> {
            state.markDirty(USER, TRIP);
            state.clearUser(USER); // sign-out empties the queue...
            sessionUser = null; // ...and the session
        };

        assertEquals(ListenableWorker.Result.success(), run(0));

        assertTrue(scheduler.followUps.isEmpty());
        assertTrue(scheduler.schedules.isEmpty());
        assertNull(status.get(USER, TRIP));
    }

    @Test
    public void worker_uploaderNotReady_retriesWithoutCountingAnAttempt() throws Exception {
        Data input = new Data.Builder().putString("userId", USER).putString("tripId", TRIP).build();
        int beyondTheCap = BackupUploader.DEFAULT_MAX_ATTEMPTS + 10;

        ListenableWorker.Result result = TestListenableWorkerBuilder
                .from((Context) new NotReadyEnvironment(app), TripBackupWorker.class)
                .setInputData(input).setRunAttemptCount(beyondTheCap).build().doWork();

        assertEquals("not ready is never a failure, whatever the run count",
                ListenableWorker.Result.retry(), result);
        assertNull(status.get(USER, TRIP));
        assertTrue(state.pending(USER).containsKey(TRIP));
    }

    @Test
    public void worker_failingSchedulerAndLog_cannotFailTheJob() throws Exception {
        scheduler.failing = true;
        app.setBackupLogOverride((tag, error) -> {
            throw new IllegalStateException("log down");
        });
        onUpload = () -> state.markDirty(USER, TRIP);

        assertEquals(ListenableWorker.Result.success(), run(0));
    }

    @Test
    public void worker_signedOut_isSuccessWithoutClearing() throws Exception {
        sessionUser = null;

        assertEquals(ListenableWorker.Result.success(), run(0));
        assertTrue(state.pending(USER).containsKey(TRIP));
    }
}
