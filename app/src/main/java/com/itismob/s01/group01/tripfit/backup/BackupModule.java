package com.itismob.s01.group01.tripfit.backup;

import android.content.Context;

import androidx.work.WorkManager;

import com.itismob.s01.group01.tripfit.auth.AuthRepository;
import com.itismob.s01.group01.tripfit.auth.LazyTokenRefresher;
import com.itismob.s01.group01.tripfit.auth.LocalOnlyPrefs;
import com.itismob.s01.group01.tripfit.auth.SessionEvents;
import com.itismob.s01.group01.tripfit.auth.SessionStore;
import com.itismob.s01.group01.tripfit.auth.SignOutHook;
import com.itismob.s01.group01.tripfit.data.local.TripFitDatabase;
import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.PrefsKeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.PrototypeStore;

import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * Everything trip backup needs, built in one place so {@code TripFitApp} only names the steps:
 * settings, state and status stores, repository, uploader, reconciler, scheduler, trigger and the
 * consent controller. It owns the registration helpers whose ORDER matters; the app still calls
 * them in this order (see {@link BackupWiring}): {@link #attachTo} before anything can change a
 * trip, {@link #registerOn} before any other "session established" listener,
 * {@link #registerReconcile} after the guest claimer (so claimed trips are included), and
 * {@link #discardOnSignOut()} as a sign-out hook ahead of the hooks that touch trips.
 *
 * <p>Construction touches no disk, no Keystore and no network: the preferences files and the HTTP
 * client are built on first use, which happens off the main thread. The three preferences-backed
 * stores are built behind ONE lock; the repository (Keystore, Retrofit) has its own, so a slow first
 * build never holds up the stores.
 *
 * <p>Not final so an instrumented test application can override the three worker-environment
 * accessors; production code never subclasses it.
 */
public class BackupModule implements BackupWorkerEnvironment {

    /** What the module is built from; all suppliers are called off the main thread only. */
    public static final class Inputs {
        final Context context;
        final TripFitDatabase database;
        final Supplier<String> currentUserId;
        final Supplier<SessionStore> sessionStore;
        final Supplier<AuthRepository> authRepository;
        final SessionEvents events;
        final BackupLog log;

        /**
         * @param currentUserId  the signed-in user's id or null (blocking session lookup)
         * @param sessionStore   the app-wide store, built on first call
         * @param authRepository the app-wide repository, built on first call (token refresh)
         */
        public Inputs(Context context, TripFitDatabase database, Supplier<String> currentUserId,
                      Supplier<SessionStore> sessionStore, Supplier<AuthRepository> authRepository,
                      SessionEvents events, BackupLog log) {
            this.context = context.getApplicationContext();
            this.database = database;
            this.currentUserId = currentUserId;
            this.sessionStore = sessionStore;
            this.authRepository = authRepository;
            this.events = events;
            this.log = log;
        }
    }

    /**
     * The module's edges with the outside world. A field left null is the production one (real
     * preferences files, WorkManager, the network upload); instrumented tests fill them with fakes.
     */
    public static final class Edges {
        KeyValueStorage settingsStorage;
        KeyValueStorage stateStorage;
        BackupScheduler scheduler;
        BackupUploader.Upload upload;

        public Edges settingsStorage(KeyValueStorage storage) {
            settingsStorage = storage;
            return this;
        }

        /** Backs both the upload queue and the per-trip status records, as the real file does. */
        public Edges stateStorage(KeyValueStorage storage) {
            stateStorage = storage;
            return this;
        }

        public Edges scheduler(BackupScheduler value) {
            scheduler = value;
            return this;
        }

        public Edges upload(BackupUploader.Upload value) {
            upload = value;
            return this;
        }
    }

    /** Builds its value on first use, under the lock shared by every memo built from the same lock. */
    private static final class Memo<T> {
        private final Object lock;
        private final Supplier<T> factory;
        private T value;

        Memo(Object lock, Supplier<T> factory) {
            this.lock = lock;
            this.factory = factory;
        }

        T get() {
            synchronized (lock) {
                if (value == null) {
                    value = factory.get();
                }
                return value;
            }
        }
    }

    private static final String TAG = "BackupModule";

    private final Inputs inputs;
    private final Edges edges;
    private final Object storeLock = new Object();
    private final Object repositoryLock = new Object();
    private final Memo<MutableBackupSettings> settingsMemo;
    private final Memo<BackupStateStore> stateMemo;
    private final Memo<BackupStatusStore> statusMemo;
    private final MutableBackupSettings settings;
    private final BackupStateStore state;
    private final BackupStatusStore status;
    private final BackupScheduler scheduler;
    private final BackupWiring wiring;
    private final BackupUploader uploader;
    private final BackupReconciler reconciler;
    private final BackupConsentController consent;
    private TripBackupRepository repository;

    protected BackupModule(Inputs inputs, Edges edges) {
        this.inputs = inputs;
        this.edges = edges;
        TripFitDatabase database = inputs.database;
        settingsMemo = new Memo<>(storeLock, () -> new PrefsBackupSettings(edges.settingsStorage != null
                ? edges.settingsStorage : filePrefs(LocalOnlyPrefs.BACKUP_SETTINGS_FILE)));
        stateMemo = new Memo<>(storeLock, () -> new PrefsBackupStateStore(stateStorage()));
        statusMemo = new Memo<>(storeLock, () -> new PrefsBackupStatusStore(stateStorage()));
        settings = new LazySettings(settingsMemo::get);
        state = new LazyBackupStateStore(stateMemo::get);
        status = new LazyBackupStatusStore(statusMemo::get);
        scheduler = edges.scheduler != null ? edges.scheduler
                : new WorkManagerBackupScheduler(() -> WorkManager.getInstance(inputs.context));
        wiring = BackupWiring.create(inputs.currentUserId, database.tripDao()::ownerOf,
                itemId -> database.itineraryItemDao().tripIdForItem(itemId),
                stateMemo::get, scheduler, inputs.log, settings);
        uploader = wiring.uploader(inputs.currentUserId, database.tripDao()::ownerOf, status,
                snapshotSource(database), this::upload);
        reconciler = wiring.reconciler(inputs.currentUserId,
                userId -> database.tripDao().tripIdsOwnedBy(userId), status);
        consent = new BackupConsentController(inputs.currentUserId, settings, reconciler::reconcile,
                scheduler, state, status, wiring.executor(), inputs.log);
    }

    /** The production module. */
    public static BackupModule create(Inputs inputs) {
        return new BackupModule(inputs, new Edges());
    }

    private KeyValueStorage stateStorage() {
        return edges.stateStorage != null ? edges.stateStorage
                : filePrefs(LocalOnlyPrefs.BACKUP_STATE_FILE);
    }

    private KeyValueStorage filePrefs(String fileName) {
        return new PrefsKeyValueStorage(inputs.context, fileName);
    }

    private static BackupSnapshotSource snapshotSource(TripFitDatabase database) {
        return new RoomBackupSnapshotSource(
                tripId -> database.tripDao().byIdSync(tripId),
                tripId -> database.itineraryItemDao().itemsForTripSync(tripId),
                tripId -> PrototypeStore.get().tripDocCopy(tripId),
                itemIds -> PrototypeStore.get().itemDetailsFor(itemIds));
    }

    private UploadOutcome upload(String userId, TripSnapshot snapshot) {
        BackupUploader.Upload fake = edges.upload;
        return fake != null ? fake.upload(userId, snapshot) : repository().uploadNow(userId, snapshot);
    }

    /** Built on first use: it needs the Keystore-backed session store and the Retrofit stack. */
    private TripBackupRepository repository() {
        synchronized (repositoryLock) {
            if (repository == null) {
                repository = TripBackupRepository.create(inputs.sessionStore.get(),
                        new LazyTokenRefresher(inputs.authRepository), inputs.events, () -> {
                            String userId = inputs.currentUserId.get();
                            return userId != null && settings.isBackupEnabled(userId);
                        });
            }
            return repository;
        }
    }

    // ---- registration steps (the app keeps the order) ----

    /** Tells the prototype store's writes to the trigger and its faults to the backup log. */
    public void attachTo(PrototypeStore store) {
        wiring.attachTo(store);
    }

    /** The listener for trip writes (the repository) and the store's own changes. */
    public TripChangeListener tripChanges() {
        return wiring.trigger();
    }

    /** On a session established: drops other accounts' queues and cancels every backup job by tag. */
    public void registerOn(SessionEvents events) {
        wiring.registerOn(events);
    }

    /**
     * Repairs the queue after launch and after every sign-in ({@code markAll = false}) on
     * {@code authExecutor}. Register after the guest claimer so claimed trips are included. A no-op
     * until the user has turned backup on.
     */
    public void registerReconcile(SessionEvents events, Executor authExecutor) {
        events.registerEstablished(() -> authExecutor.execute(this::reconcileAtLaunchOrSignIn));
        authExecutor.execute(this::reconcileAtLaunchOrSignIn);
    }

    private void reconcileAtLaunchOrSignIn() {
        try {
            String userId = inputs.currentUserId.get();
            if (userId != null) {
                reconciler.reconcile(userId, false);
            }
        } catch (RuntimeException e) {
            inputs.log.warn(TAG, e);
        }
    }

    /** Sign-out hook: stop queued uploads and forget every user's dirty queue. */
    public SignOutHook discardOnSignOut() {
        return wiring.discardOnSignOut();
    }

    // ---- for the settings screen ----

    /** Turns backup on and off for the signed-in user. Blocking: background threads only. */
    public BackupConsentController consent() {
        return consent;
    }

    /** The signed-in user's id or null. Blocking (session lookup): background threads only. */
    public String currentUserId() {
        return inputs.currentUserId.get();
    }

    /** What the status line says right now. Blocking (prefs and session reads): background threads only. */
    public BackupStatusSummary summary() {
        String userId = inputs.currentUserId.get();
        if (userId == null) {
            return BackupStatusSummary.of(false, false, null, null);
        }
        if (!settings.isBackupEnabled(userId)) {
            return BackupStatusSummary.of(true, false, null, null);
        }
        return BackupStatusSummary.of(true, true, state.pending(userId), status.forUser(userId));
    }

    // ---- BackupWorkerEnvironment ----

    @Override
    public BackupUploader backupUploader() {
        return uploader;
    }

    @Override
    public BackupScheduler backupScheduler() {
        return scheduler;
    }

    @Override
    public BackupLog backupLog() {
        return inputs.log;
    }

    @Override
    public boolean isBackupEnabled(String userId) {
        return settings.isBackupEnabled(userId);
    }

    /** Reads the real setting on first use, so building the module opens no preferences file. */
    private static final class LazySettings implements MutableBackupSettings {
        private final Supplier<MutableBackupSettings> source;

        LazySettings(Supplier<MutableBackupSettings> source) {
            this.source = source;
        }

        @Override
        public boolean isBackupEnabled(String userId) {
            return source.get().isBackupEnabled(userId);
        }

        @Override
        public boolean setBackupEnabled(String userId, boolean enabled) {
            return source.get().setBackupEnabled(userId, enabled);
        }
    }
}
