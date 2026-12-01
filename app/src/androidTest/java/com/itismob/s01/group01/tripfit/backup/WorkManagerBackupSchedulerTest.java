package com.itismob.s01.group01.tripfit.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.annotation.SuppressLint;
import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.work.BackoffPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
import androidx.work.testing.WorkManagerTestInitHelper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

@RunWith(AndroidJUnit4.class)
@SuppressLint("RestrictedApi") // WorkSpec is the only place the backoff and input data can be read
public class WorkManagerBackupSchedulerTest {

    private static final String USER_A = "user-a";
    private static final String USER_B = "user-b";
    private static final String TRIP_1 = "11111111-1111-4111-8111-111111111111";
    private static final String TRIP_2 = "22222222-2222-4222-8222-222222222222";

    private WorkManager workManager;
    private WorkManagerBackupScheduler scheduler;

    @Before
    public void setUp() {
        Context context = ApplicationProvider.getApplicationContext();
        WorkManagerTestInitHelper.initializeTestWorkManager(context);
        workManager = WorkManager.getInstance(context);
        scheduler = new WorkManagerBackupScheduler(() -> workManager);
    }

    @After
    public void tearDown() throws Exception {
        workManager.cancelAllWork().getResult().get();
    }

    // The names and tags are spelled out on purpose: they are a contract with work already queued
    // on users' devices, so a change to the format must fail a test.
    private static String name(String userId, String tripId) {
        return "tripfit-backup/" + userId + "/" + tripId;
    }

    private static String userTag(String userId) {
        return "tripfit-backup-user/" + userId;
    }

    private static final String ALL_TAG = "tripfit-backup-all";

    private List<WorkInfo> unique(String userId, String tripId) throws ExecutionException, InterruptedException {
        return workManager.getWorkInfosForUniqueWork(name(userId, tripId)).get();
    }

    private List<WorkInfo> enqueuedFor(String userId) throws ExecutionException, InterruptedException {
        return enqueuedByTag(userTag(userId));
    }

    private List<WorkInfo> enqueuedByTag(String tag) throws ExecutionException, InterruptedException {
        List<WorkInfo> all = workManager.getWorkInfosByTag(tag).get();
        all.removeIf(info -> info.getState() != WorkInfo.State.ENQUEUED);
        return all;
    }

    private static List<WorkInfo> live(List<WorkInfo> infos) {
        List<WorkInfo> live = new ArrayList<>(infos);
        live.removeIf(info -> info.getState() == WorkInfo.State.CANCELLED);
        return live;
    }

    /**
     * Cancels are asynchronous. WorkManager runs its operations in order, so once a cancel by the
     * same tag has completed, every earlier cancel by that tag has too.
     */
    private void awaitCancelByTag(String tag) throws Exception {
        workManager.cancelAllWorkByTag(tag).getResult().get();
    }

    @Test
    public void usesUniqueNamePerUserAndTrip() throws Exception {
        scheduler.schedule(USER_A, TRIP_1);
        scheduler.schedule(USER_A, TRIP_2);
        scheduler.schedule(USER_B, TRIP_1);

        assertEquals(1, unique(USER_A, TRIP_1).size());
        assertEquals(1, unique(USER_A, TRIP_2).size());
        assertEquals(1, unique(USER_B, TRIP_1).size());
        assertEquals(0, unique(USER_B, TRIP_2).size());
    }

    @Test
    public void schedulingTwiceLeavesOneWork() throws Exception {
        scheduler.schedule(USER_A, TRIP_1);
        scheduler.schedule(USER_A, TRIP_1);

        assertEquals(1, enqueuedFor(USER_A).size());
        assertEquals(1, live(unique(USER_A, TRIP_1)).size());
    }

    @Test
    public void schedulingAgain_cancelsPreviousWorkAndEnqueuesFresh() throws Exception {
        scheduler.schedule(USER_A, TRIP_1);
        UUID first = unique(USER_A, TRIP_1).get(0).getId();

        scheduler.schedule(USER_A, TRIP_1);

        // WorkManager 2.12 cancels the replaced job and deletes its record, so by id it is either
        // CANCELLED (older versions) or gone; it is never live again.
        WorkInfo firstNow = workManager.getWorkInfoById(first).get();
        assertTrue("the first job must not survive the replace",
                firstNow == null || firstNow.getState() == WorkInfo.State.CANCELLED);
        List<WorkInfo> infos = unique(USER_A, TRIP_1);
        List<WorkInfo> live = live(infos);
        assertEquals(1, live.size());
        assertEquals(WorkInfo.State.ENQUEUED, live.get(0).getState());
        assertNotEquals(first, live.get(0).getId());
    }

    @Test
    public void schedulingAgain_restartsTheDebounceDelay() throws Exception {
        scheduler.schedule(USER_A, TRIP_1);
        WorkInfo first = unique(USER_A, TRIP_1).get(0);
        Thread.sleep(50); // so a restarted delay is measurably later than the first one

        scheduler.schedule(USER_A, TRIP_1);

        WorkInfo fresh = live(unique(USER_A, TRIP_1)).get(0);
        assertEquals("the new job carries the full delay again", 5_000L, fresh.getInitialDelayMillis());
        assertTrue("and so becomes due later than the replaced one",
                fresh.getNextScheduleTimeMillis() > first.getNextScheduleTimeMillis());
    }

    @Test
    public void scheduleFollowUp_waitsForTheRunningJobInsteadOfCancellingIt() throws Exception {
        scheduler.schedule(USER_A, TRIP_1);
        UUID running = unique(USER_A, TRIP_1).get(0).getId();

        scheduler.scheduleFollowUp(USER_A, TRIP_1);

        List<WorkInfo> infos = unique(USER_A, TRIP_1);
        assertEquals(2, infos.size());
        for (WorkInfo info : infos) {
            if (info.getId().equals(running)) {
                assertEquals("the first job is not cancelled", WorkInfo.State.ENQUEUED, info.getState());
            } else {
                assertEquals("the follow-up is chained behind it", WorkInfo.State.BLOCKED,
                        info.getState());
            }
        }
        assertEquals(0, infos.stream().filter(i -> i.getState() == WorkInfo.State.CANCELLED).count());
    }

    @Test
    public void scheduleFollowUp_withNothingQueued_justEnqueues() throws Exception {
        scheduler.scheduleFollowUp(USER_A, TRIP_1);

        List<WorkInfo> infos = unique(USER_A, TRIP_1);
        assertEquals(1, infos.size());
        assertEquals(WorkInfo.State.ENQUEUED, infos.get(0).getState());
    }

    @Test
    public void hasNetworkConnectedConstraint() throws Exception {
        scheduler.schedule(USER_A, TRIP_1);

        WorkInfo info = enqueuedFor(USER_A).get(0);

        assertEquals(NetworkType.CONNECTED, info.getConstraints().getRequiredNetworkType());
    }

    @Test
    public void hasInitialDelay5s() throws Exception {
        scheduler.schedule(USER_A, TRIP_1);

        WorkInfo info = enqueuedFor(USER_A).get(0);

        assertEquals(5_000L, info.getInitialDelayMillis());
    }

    @Test
    public void hasExponentialBackoff() {
        OneTimeWorkRequest request = WorkManagerBackupScheduler.buildRequest(USER_A, TRIP_1);

        assertEquals(BackoffPolicy.EXPONENTIAL, request.getWorkSpec().backoffPolicy);
        assertEquals(30_000L, request.getWorkSpec().backoffDelayDuration);
    }

    @Test
    public void everyJobCarriesTheUserTagAndTheAllBackupTag() {
        OneTimeWorkRequest request = WorkManagerBackupScheduler.buildRequest(USER_A, TRIP_1);

        assertTrue(request.getTags().contains("tripfit-backup-user/user-a"));
        assertTrue(request.getTags().contains("tripfit-backup-all"));
    }

    @Test
    public void cancelAll_removesOnlyThatUsersWork() throws Exception {
        scheduler.schedule(USER_A, TRIP_1);
        scheduler.schedule(USER_A, TRIP_2);
        scheduler.schedule(USER_B, TRIP_1);

        scheduler.cancelAll(USER_A);
        awaitCancelByTag(userTag(USER_A));

        assertTrue(enqueuedFor(USER_A).isEmpty());
        assertEquals(1, enqueuedFor(USER_B).size());
    }

    @Test
    public void cancelEverything_removesEveryUsersWork() throws Exception {
        scheduler.schedule(USER_A, TRIP_1);
        scheduler.schedule(USER_A, TRIP_2);
        scheduler.schedule(USER_B, TRIP_1);
        assertEquals(3, enqueuedByTag(ALL_TAG).size());

        scheduler.cancelEverything();
        awaitCancelByTag(ALL_TAG);

        assertTrue(enqueuedByTag(ALL_TAG).isEmpty());
        assertTrue(enqueuedFor(USER_A).isEmpty());
        assertTrue(enqueuedFor(USER_B).isEmpty());
    }

    @Test
    public void usesTheLiteralUniqueNameFormat() throws Exception {
        scheduler.schedule(USER_A, TRIP_1);

        List<WorkInfo> infos = workManager.getWorkInfosForUniqueWork(
                "tripfit-backup/user-a/11111111-1111-4111-8111-111111111111").get();

        assertEquals(1, infos.size());
    }

    @Test
    public void inputDataHasOnlyUserIdAndTripId() {
        OneTimeWorkRequest request = WorkManagerBackupScheduler.buildRequest(USER_A, TRIP_1);

        assertEquals(new HashSet<>(Arrays.asList("userId", "tripId")),
                request.getWorkSpec().input.getKeyValueMap().keySet());
        assertEquals(USER_A, request.getWorkSpec().input.getString("userId"));
        assertEquals(TRIP_1, request.getWorkSpec().input.getString("tripId"));
    }
}
