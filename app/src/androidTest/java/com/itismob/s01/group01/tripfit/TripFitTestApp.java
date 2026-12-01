package com.itismob.s01.group01.tripfit;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.test.espresso.IdlingRegistry;
import androidx.test.espresso.IdlingResource;
import androidx.test.platform.app.InstrumentationRegistry;

import com.itismob.s01.group01.tripfit.auth.AuthResult;
import com.itismob.s01.group01.tripfit.auth.AuthService;
import com.itismob.s01.group01.tripfit.auth.GoogleIdTokenProvider;
import com.itismob.s01.group01.tripfit.auth.PrefsGuestClaimStore;
import com.itismob.s01.group01.tripfit.auth.PrefsSampleUserStore;
import com.itismob.s01.group01.tripfit.auth.Session;
import com.itismob.s01.group01.tripfit.auth.SessionStore;
import com.itismob.s01.group01.tripfit.auth.SignOutCoordinator;
import com.itismob.s01.group01.tripfit.backup.BackupLog;
import com.itismob.s01.group01.tripfit.backup.BackupModule;
import com.itismob.s01.group01.tripfit.backup.BackupStateStore;
import com.itismob.s01.group01.tripfit.backup.BackupStatusStore;
import com.itismob.s01.group01.tripfit.backup.MutableBackupSettings;
import com.itismob.s01.group01.tripfit.backup.PrefsBackupSettings;
import com.itismob.s01.group01.tripfit.backup.PrefsBackupStateStore;
import com.itismob.s01.group01.tripfit.backup.PrefsBackupStatusStore;
import com.itismob.s01.group01.tripfit.backup.ClearableStorage;
import com.itismob.s01.group01.tripfit.backup.RecordingBackupScheduler;
import com.itismob.s01.group01.tripfit.backup.UploadOutcome;
import com.itismob.s01.group01.tripfit.backup.BackupScheduler;
import com.itismob.s01.group01.tripfit.backup.BackupUploader;
import com.itismob.s01.group01.tripfit.prototype.InMemoryKeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The Application instrumented tests run against (installed by {@link TripFitTestRunner}). It lets
 * a test control the session (an in-memory store, signed out by default), swap in a fake
 * {@link AuthService}, and keeps Espresso in step with the work on the dedicated auth executor,
 * by overriding the protected seams of {@link TripFitApp}.
 */
public class TripFitTestApp extends TripFitApp {

    /** Non-persistent, Keystore-free store so a test can preload a session or leave it empty. */
    private static final class MemoryStore implements SessionStore {
        private Session session;

        @Nullable
        @Override
        public synchronized Session get() {
            return session;
        }

        @Override
        public synchronized void save(Session session) {
            this.session = session;
        }

        @Override
        public synchronized void clear() {
            session = null;
        }
    }

    private final MemoryStore memoryStore = new MemoryStore();
    /** Same in-memory seam for the guest-claim flag and the sample-user marker: no prefs on disk. */
    private final InMemoryKeyValueStorage claimStorage = new InMemoryKeyValueStorage();
    private final InMemoryKeyValueStorage sampleUserStorage = new InMemoryKeyValueStorage();
    private final ClearableStorage backupSettingsStorage = new ClearableStorage();
    private final ClearableStorage backupStateStorage = new ClearableStorage();
    private final PrefsBackupSettings backupSettings = new PrefsBackupSettings(backupSettingsStorage);
    private final PrefsBackupStateStore backupState = new PrefsBackupStateStore(backupStateStorage);
    private final PrefsBackupStatusStore backupStatus = new PrefsBackupStatusStore(backupStateStorage);
    private final RecordingBackupScheduler recordedScheduler = new RecordingBackupScheduler();
    private final AtomicInteger inFlight = new AtomicInteger();
    private final Object idleLock = new Object();
    private volatile IdlingResource.ResourceCallback idleCallback;
    private volatile CountDownLatch ioGate;
    private volatile boolean idlingEnabled = true;
    private final AtomicInteger logoutCalls = new AtomicInteger();
    private final Executor gatedAuthIo = gatedAuthIo();

    @Nullable
    private volatile AuthService authServiceOverride;
    @Nullable
    private volatile GoogleIdTokenProvider googleProviderOverride;
    @Nullable
    private volatile BackupUploader backupUploaderOverride;
    @Nullable
    private volatile BackupScheduler backupSchedulerOverride;
    @Nullable
    private volatile BackupLog backupLogOverride;

    /** The seam: the real module, but with in-memory prefs, a recording scheduler and a fake upload. */
    @Override
    protected BackupModule backupModule(BackupModule.Inputs inputs) {
        BackupScheduler scheduler = new BackupScheduler() {
            private BackupScheduler target() {
                BackupScheduler override = backupSchedulerOverride;
                return override != null ? override : recordedScheduler;
            }

            @Override
            public void schedule(String userId, String tripId) {
                target().schedule(userId, tripId);
            }

            @Override
            public void scheduleFollowUp(String userId, String tripId) {
                target().scheduleFollowUp(userId, tripId);
            }

            @Override
            public void cancelAll(String userId) {
                target().cancelAll(userId);
            }

            @Override
            public void cancelEverything() {
                target().cancelEverything();
            }
        };
        BackupModule.Edges edges = new BackupModule.Edges()
                .settingsStorage(backupSettingsStorage)
                .stateStorage(backupStateStorage)
                .scheduler(scheduler)
                .upload((userId, snapshot) -> UploadOutcome.SUCCESS);
        return new BackupModule(inputs, edges) {
            @Override
            public BackupUploader backupUploader() {
                BackupUploader override = backupUploaderOverride;
                return override != null ? override : super.backupUploader();
            }

            @Override
            public BackupScheduler backupScheduler() {
                BackupScheduler override = backupSchedulerOverride;
                return override != null ? override : super.backupScheduler();
            }

            @Override
            public BackupLog backupLog() {
                BackupLog override = backupLogOverride;
                return override != null ? override : super.backupLog();
            }
        };
    }

    /** The test's own handles on the in-memory backup prefs the module was built over. */
    public MutableBackupSettings backupSettingsForTest() {
        return backupSettings;
    }

    public BackupStateStore backupStateForTest() {
        return backupState;
    }

    public BackupStatusStore backupStatusForTest() {
        return backupStatus;
    }

    /** Lets a test make the consent write fail, to exercise the "could not turn it on/off" path. */
    public ClearableStorage backupSettingsStorageForTest() {
        return backupSettingsStorage;
    }

    /** Every scheduler call the app made (unless a test installed its own), for assertions. */
    public RecordingBackupScheduler recordedScheduler() {
        return recordedScheduler;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        IdlingRegistry.getInstance().register(new IdlingResource() {
            @Override
            public String getName() {
                return "TripFitTestApp.io";
            }

            @Override
            public boolean isIdleNow() {
                return !idlingEnabled || inFlight.get() == 0;
            }

            @Override
            public void registerIdleTransitionCallback(ResourceCallback callback) {
                idleCallback = callback;
            }
        });
    }

    /** Null restores the real service. Tests must reset it in an {@code @After}. */
    public void setAuthServiceOverride(@Nullable AuthService service) {
        authServiceOverride = service;
    }

    /** The seam for the backup worker: null restores the real uploader. Reset in an {@code @After}. */
    public void setBackupUploaderOverride(@Nullable BackupUploader uploader) {
        backupUploaderOverride = uploader;
    }

    /** The scheduler the worker re-queues through: null restores the real one. Reset in an {@code @After}. */
    public void setBackupSchedulerOverride(@Nullable BackupScheduler scheduler) {
        backupSchedulerOverride = scheduler;
    }

    /** The log the worker reports faults to: null restores the real one. Reset in an {@code @After}. */
    public void setBackupLogOverride(@Nullable BackupLog log) {
        backupLogOverride = log;
    }

    /** Null restores the real Credential Manager provider. Tests must reset it in an {@code @After}. */
    public void setGoogleProviderOverride(@Nullable GoogleIdTokenProvider provider) {
        googleProviderOverride = provider;
    }

    /** The test build has no web client id of its own; the button is always shown here. */
    @Override
    public boolean isGoogleSignInConfigured() {
        return true;
    }

    @Override
    public GoogleIdTokenProvider googleIdTokenProvider(Context activityContext) {
        GoogleIdTokenProvider override = googleProviderOverride;
        return override != null ? override : super.googleIdTokenProvider(activityContext);
    }

    @Override
    public AuthService authService() {
        AuthService override = authServiceOverride;
        return override != null ? override : super.authService();
    }

    /**
     * Isolation between tests: the handler and the signing-out flag are process-wide. Re-arming goes
     * through the same "session established" event AuthRepository fires in production. Call from
     * a non-main thread (it waits for the main thread).
     */
    public void resetForTest() {
        openIoGate();
        idlingEnabled = true;
        logoutCalls.set(0); // per-test count: the app instance outlives every test
        setAuthServiceOverride(null);
        setGoogleProviderOverride(null);
        awaitAuthIdle(IDLE_TIMEOUT_MS); // the previous test's tasks, before the state they read changes
        setSession(null);
        backupSettingsStorage.clear();
        backupStateStorage.clear();
        recordedScheduler.clear();
        clearInMemoryPrefs(); // the claim and sample markers must not carry over from the last test
        sessionEvents().notifySessionEstablished();
        // The established listeners queue work on the auth executor: it must not outlive this call.
        if (!awaitAuthIdle(IDLE_TIMEOUT_MS)) {
            throw new IllegalStateException("auth work did not finish while resetting for a test");
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            setSigningOut(false);
            backupUi().reset(null);
        });
    }

    private void clearInMemoryPrefs() {
        claimStorage.removeSync(PrefsGuestClaimStore.KEY_CLAIMED_BY);
        sampleUserStorage.removeSync(PrefsSampleUserStore.KEY_LAST_SAMPLE_USER);
    }

    /** The seam: the claim flag lives in memory, so a test controls it and nothing persists. */
    @Override
    protected KeyValueStorage guestClaimStorage() {
        return claimStorage;
    }

    @Override
    protected KeyValueStorage sampleUserStorage() {
        return sampleUserStorage;
    }

    /** The claim flag's storage, for tests that assert on it or preset it. */
    public KeyValueStorage claimStorageForTest() {
        return claimStorage;
    }

    /** The sample-user marker's storage, for tests that assert on it or preset it. */
    public KeyValueStorage sampleUserStorageForTest() {
        return sampleUserStorage;
    }

    /**
     * Blocks until every task handed to the auth executor has finished, including tasks those tasks
     * queued (the counter covers a task from enqueue to its last line, so it cannot touch zero in
     * between). Waits on a condition, never sleeps. A closed gate keeps tasks in flight, so open it
     * first. Work already handed to the main thread is not covered: follow with
     * {@code Instrumentation.waitForIdleSync()}.
     *
     * @return true when idle, false when the timeout elapsed first
     */
    public boolean awaitAuthIdle(long timeoutMs) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        synchronized (idleLock) {
            while (inFlight.get() != 0) {
                long remainingMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (remainingMs <= 0) {
                    return false;
                }
                try {
                    idleLock.wait(remainingMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return true;
        }
    }

    // ---- session control ----

    /** Also updates the in-memory current user: production does that from the session events. */
    public void setSession(@Nullable Session session) {
        if (session == null) {
            memoryStore.clear();
        } else {
            memoryStore.save(session);
        }
        currentUser().set(session == null ? null : session.userId);
    }

    private static final long IDLE_TIMEOUT_MS = 10_000;

    /**
     * Puts a session in the store but leaves the in-memory current user alone, so a test can prove
     * that the app's own session events (established, invalidated, sign-out) keep it current.
     */
    public void storeSessionWithoutUserUpdate(Session session) {
        memoryStore.save(session);
    }

    /** Owner of the trips that screen tests insert directly through the DAO. */
    public static final String FIXTURE_USER = "fixture-user";

    /**
     * Signs the fixture user in (in memory only) and returns its id. Local trips are scoped by
     * owner, so a fixture trip must be inserted with this id for its screen to show it. Pair with
     * {@link #setSession} (null) in an {@code @After}.
     */
    public String signInFixtureUser() {
        setSession(new Session("fixture-access", "fixture-refresh", 9_999_999_999L, FIXTURE_USER,
                "fixture@example.test"));
        return FIXTURE_USER;
    }

    @Nullable
    public Session currentTestSession() {
        return memoryStore.get();
    }

    public int logoutCalls() {
        return logoutCalls.get();
    }

    @Override
    protected SessionStore sessionStore() {
        return memoryStore;
    }

    /** No network: clears the in-memory session and answers on the main thread, as the real one does. */
    @Override
    protected SignOutCoordinator.Logout logout() {
        return callback -> {
            logoutCalls.incrementAndGet();
            memoryStore.clear();
            new Handler(Looper.getMainLooper()).post(() -> callback.onResult(AuthResult.<Void>success(null)));
        };
    }

    // ---- background work, visible to Espresso ----

    /**
     * When false the idling resource always reports idle, so a test can hold a task behind the
     * closed gate and still drive Espresso. Reset by {@link #resetForTest()}.
     */
    public void setIdlingEnabled(boolean enabled) {
        idlingEnabled = enabled;
    }

    /** While closed, background tasks wait. Tests must open it again (or call {@link #openIoGate}). */
    public void closeIoGate() {
        ioGate = new CountDownLatch(1);
    }

    public void openIoGate() {
        CountDownLatch gate = ioGate;
        if (gate != null) {
            gate.countDown();
        }
    }

    /**
     * The gate and the idling resource wrap ONLY the dedicated auth executor. The shared diskIO
     * executor (Room writes) is never parked, so a closed gate cannot starve unrelated tests.
     */
    @Override
    protected Executor authIo() {
        return gatedAuthIo;
    }

    private Executor gatedAuthIo() {
        Executor real = super.authIo();
        return task -> {
            inFlight.incrementAndGet();
            real.execute(() -> {
                try {
                    CountDownLatch gate = ioGate;
                    if (gate != null) {
                        gate.await(10, TimeUnit.SECONDS);
                    }
                    task.run();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    if (inFlight.decrementAndGet() == 0) {
                        synchronized (idleLock) {
                            idleLock.notifyAll();
                        }
                        IdlingResource.ResourceCallback callback = idleCallback;
                        if (callback != null) {
                            callback.onTransitionToIdle();
                        }
                    }
                }
            });
        };
    }
}
