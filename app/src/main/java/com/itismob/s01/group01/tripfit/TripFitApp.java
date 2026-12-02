package com.itismob.s01.group01.tripfit;

import android.app.Application;
import android.content.Context;
import android.util.Log;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.itismob.s01.group01.tripfit.auth.AuthError;
import com.itismob.s01.group01.tripfit.auth.AuthRepository;
import com.itismob.s01.group01.tripfit.auth.AuthResult;
import com.itismob.s01.group01.tripfit.auth.AuthService;
import com.itismob.s01.group01.tripfit.auth.CredentialManagerGoogleIdTokenProvider;
import com.itismob.s01.group01.tripfit.auth.GoogleIdTokenProvider;
import com.itismob.s01.group01.tripfit.auth.CurrentUser;
import com.itismob.s01.group01.tripfit.auth.LocalOnlyPrefs;
import com.itismob.s01.group01.tripfit.calendar.CalendarAccount;
import com.itismob.s01.group01.tripfit.calendar.CalendarAuthorizer;
import com.itismob.s01.group01.tripfit.calendar.CalendarHttp;
import com.itismob.s01.group01.tripfit.calendar.CalendarSyncRunner;
import com.itismob.s01.group01.tripfit.calendar.CalendarSyncService;
import com.itismob.s01.group01.tripfit.calendar.CalendarSyncViewModel;
import com.itismob.s01.group01.tripfit.calendar.CalendarTokenHolder;
import com.itismob.s01.group01.tripfit.calendar.PlayCalendarAuthorizer;
import com.itismob.s01.group01.tripfit.calendar.PrefsCalendarSyncStore;
import com.itismob.s01.group01.tripfit.calendar.ProfileDisplayNameSource;
import com.itismob.s01.group01.tripfit.calendar.Sleeper;
import com.itismob.s01.group01.tripfit.calendar.SyncMarkingRunner;
import com.itismob.s01.group01.tripfit.auth.EncryptedPrefsSessionStore;
import com.itismob.s01.group01.tripfit.auth.GuestClaimer;
import com.itismob.s01.group01.tripfit.auth.LazyTokenRefresher;
import com.itismob.s01.group01.tripfit.auth.PrefsGuestClaimStore;
import com.itismob.s01.group01.tripfit.auth.PrefsSampleUserStore;
import com.itismob.s01.group01.tripfit.auth.Session;
import com.itismob.s01.group01.tripfit.auth.SessionEvents;
import com.itismob.s01.group01.tripfit.auth.SessionInvalidationHandler;
import com.itismob.s01.group01.tripfit.auth.SessionStore;
import com.itismob.s01.group01.tripfit.auth.SignOutCoordinator;
import com.itismob.s01.group01.tripfit.auth.SignOutHook;
import com.itismob.s01.group01.tripfit.backup.BackupLog;
import com.itismob.s01.group01.tripfit.backup.BackupModule;
import com.itismob.s01.group01.tripfit.backup.BackupScheduler;
import com.itismob.s01.group01.tripfit.backup.BackupUploader;
import com.itismob.s01.group01.tripfit.backup.BackupWorkerEnvironment;
import com.itismob.s01.group01.tripfit.data.AppExecutors;
import com.itismob.s01.group01.tripfit.data.CurrencyRepository;
import com.itismob.s01.group01.tripfit.data.RemoteDataSource;
import com.itismob.s01.group01.tripfit.data.SampleTripRows;
import com.itismob.s01.group01.tripfit.data.TripRepository;
import com.itismob.s01.group01.tripfit.data.TripRepositoryImpl;
import com.itismob.s01.group01.tripfit.data.local.TripFitDatabase;
import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.PrefsKeyValueStorage;
import com.itismob.s01.group01.tripfit.prototype.PrototypeStore;
import com.itismob.s01.group01.tripfit.prototype.SampleTripReset;
import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;
import com.itismob.s01.group01.tripfit.prototype.SampleTripUserSwitch;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Manual service locator: no DI framework is warranted at this app's size (YAGNI). */
public class TripFitApp extends Application implements BackupWorkerEnvironment {

    private static final String TAG = "TripFitApp";
    private static final long CALENDAR_REAUTH_TIMEOUT_MS = 30_000L;

    private TripRepository tripRepository;
    private final SessionEvents sessionEvents = new SessionEvents();
    private SessionStore sessionStore;
    private AuthRepository authRepository;
    private SignOutCoordinator signOutCoordinator;
    private SessionInvalidationHandler sessionInvalidationHandler;
    private final List<SignOutHook> signOutHooks = new ArrayList<>();
    private final MutableLiveData<Boolean> signingOut = new MutableLiveData<>(false);
    /**
     * Its own thread: routing, the session lookup behind {@link CurrentUser} and sign-out must never
     * queue behind (or park) Room's diskIO. It is the only thread that opens the encrypted session
     * store at launch: trip reads and {@code createTrip} (on diskIO) read the in-memory
     * {@link CurrentUser}, which is filled here once and kept current by the session events.
     */
    private final Executor authIo = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "tripfit-auth-io");
        thread.setDaemon(true);
        return thread;
    });

    /** Google Calendar syncs make several network calls, so they get their own thread too. */
    private final Executor calendarIo = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "tripfit-calendar-io");
        thread.setDaemon(true);
        return thread;
    });
    private CalendarAuthorizer calendarAuthorizer;
    private CalendarTokenHolder calendarTokens;
    private CalendarSyncService calendarSyncService;

    private CurrentUser currentUser;
    private BackupModule backupModule;
    private BackupUiState backupUiState;
    /** Logs only the exception's class name: never a message, a trip id or user content. */
    private final BackupLog backupLog = (tag, error) -> Log.w(tag, BackupLog.describe(error));

    @Override
    public void onCreate() {
        super.onCreate();
        PrototypeStore.init(this);
        TripFitDatabase database = TripFitDatabase.getInstance(this);
        // First on authIo: every later auth task (routing, claims) runs after the user is known.
        registerCurrentUser();
        backupModule = backupModule(new BackupModule.Inputs(this, database, this::currentUserIdOrNull,
                this::sessionStore, this::authRepository, sessionEvents, backupLog));
        backupUiState = new BackupUiState(backupModule, command -> authIo().execute(command));
        backupModule.attachTo(PrototypeStore.get());
        tripRepository = new TripRepositoryImpl(database, AppExecutors.getInstance(),
                buildRemoteDataSource(), backupModule.tripChanges(), backupLog, currentUser::get);
        // Before anything can schedule: drop other accounts' queues when a session is established.
        backupModule.registerOn(sessionEvents);
        registerGuestClaimer(database);
        // After the claim (same single auth thread, FIFO): claimed guest trips are queued too.
        backupModule.registerReconcile(sessionEvents, command -> authIo().execute(command));
        SampleTripReset sampleReset = new SampleTripReset(PrototypeStore.get(),
                new SampleTripRows(database), backupLog);
        registerSampleUserSwitch(sampleReset);
        // Hook order: the backup queue is dropped before anything else runs.
        registerSignOutHook(backupModule.discardOnSignOut());
        // Trips of a signed-out user stay on disk, hidden by owner scoping; only the shared sample
        // trip is reset, so one user's edits to it never reach the next account.
        registerSignOutHook(sampleReset);
        // The Google access token lives in memory only; the calendar id is kept (it is no secret).
        registerSignOutHook(calendarTokens()::signOut);
        startCurrencyRates();
        registerSessionInvalidationHandler();
    }

    /**
     * The seam for the backup module: production builds the real one, an instrumented test
     * application returns one with fake edges. Called once from {@code onCreate}.
     */
    protected BackupModule backupModule(BackupModule.Inputs inputs) {
        return BackupModule.create(inputs);
    }

    /** Seam for Google Calendar authorization; an instrumented test application returns a fake. */
    protected synchronized CalendarAuthorizer calendarAuthorizer() {
        if (calendarAuthorizer == null) {
            calendarAuthorizer = new PlayCalendarAuthorizer(this);
        }
        return calendarAuthorizer;
    }

    private synchronized CalendarTokenHolder calendarTokens() {
        if (calendarTokens == null) {
            calendarTokens = new CalendarTokenHolder(calendarAuthorizer(), CALENDAR_REAUTH_TIMEOUT_MS);
        }
        return calendarTokens;
    }

    /** Built on first sync, on the calendar thread: it reads prefs and the auth stack. */
    private synchronized CalendarSyncService calendarSyncService() {
        if (calendarSyncService == null) {
            calendarSyncService = new CalendarSyncService(CalendarHttp.create(),
                    new PrefsCalendarSyncStore(new PrefsKeyValueStorage(this,
                            LocalOnlyPrefs.CALENDAR_SYNC_FILE)),
                    calendarTokens(),
                    new ProfileDisplayNameSource(() -> authRepository().fetchUserBlocking()),
                    Sleeper.REAL);
        }
        return calendarSyncService;
    }

    /** The Calendar Sync screen's ViewModel factory. */
    public ViewModelProvider.Factory calendarSyncViewModelFactory() {
        return new ViewModelProvider.Factory() {
            @SuppressWarnings("unchecked")
            @Override
            public <T extends ViewModel> T create(Class<T> modelClass) {
                // Marks the trip synced here, not in the screen: it must survive the user leaving.
                CalendarSyncRunner runner = new SyncMarkingRunner(
                        (trip, userId, email) -> calendarSyncService().sync(trip, userId, email),
                        tripId -> PrototypeStore.get().markSynced(tripId));
                return (T) new CalendarSyncViewModel(TripFitApp.this::calendarAccountOrNull,
                        calendarAuthorizer(), calendarTokens(), runner, calendarIo,
                        AppExecutors.getInstance().mainThread());
            }
        };
    }

    /** Signed-in account for a sync, or null. Blocking: off the main thread only. */
    private CalendarAccount calendarAccountOrNull() {
        Session session = authRepository().currentSession();
        return session == null ? null : new CalendarAccount(session.userId, session.email);
    }

    /** The backup row's state (status, busy, last failure), kept here so it survives rotation. */
    public BackupUiState backupUi() {
        return backupUiState;
    }

    // Null while onCreate has not built the module yet: the worker then asks to be retried.
    @Override
    public BackupUploader backupUploader() {
        BackupModule module = backupModule;
        return module == null ? null : module.backupUploader();
    }

    @Override
    public BackupScheduler backupScheduler() {
        return backupModule.backupScheduler();
    }

    @Override
    public boolean isBackupEnabled(String userId) {
        BackupModule module = backupModule;
        return module != null && module.isBackupEnabled(userId); // not built yet: fail closed
    }

    @Override
    public BackupLog backupLog() {
        BackupModule module = backupModule;
        return module == null ? backupLog : module.backupLog();
    }

    /**
     * Fills the in-memory user from the session store on {@link #authIo}, once at launch, and keeps
     * it current: set the moment a session is established (synchronously, before the caller can open
     * a screen), cleared when a sign-out starts or the session dies. The established listener is
     * registered before every other one so nothing reacts to a stale user.
     */
    private void registerCurrentUser() {
        currentUser = new CurrentUser(this::resolveCurrentUser, CurrentUser.DEFAULT_WAIT_MS);
        sessionEvents.registerEstablished(this::refreshCurrentUser);
        sessionEvents.register(() -> currentUser.set(null));
        resolveCurrentUser();
    }

    /** Asks the auth thread to fill the user from the store, unless an event already did. */
    private void resolveCurrentUser() {
        authIo().execute(() -> {
            try {
                currentUser.fillIfUnknown(this::currentUserIdOrNull);
            } catch (RuntimeException e) {
                backupLog.warn(TAG, e); // stays unknown: reads fail closed
            }
        });
    }

    /** For the test application: the in-memory user must follow a session it sets directly. */
    protected final CurrentUser currentUser() {
        return currentUser;
    }

    /**
     * First sign-in on this device claims the guest trips, once. Runs on {@link #authIo}, never the
     * main thread; the executor is resolved per call so a test application can gate it.
     */
    private void registerGuestClaimer(TripFitDatabase database) {
        PrefsGuestClaimStore claimStore = new PrefsGuestClaimStore(guestClaimStorage());
        GuestClaimer claimer = new GuestClaimer(this::currentUserIdOrNull,
                userId -> database.tripDao().claimGuestTrips(userId, SampleTripSeed.SEED_TRIP_ID),
                claimStore, command -> authIo().execute(command), backupLog);
        sessionEvents.registerEstablished(claimer);
        claimer.claimIfSignedIn(); // an upgrade with a stored session gets no "established" event
    }

    /**
     * Resets the shared sample trip when a session is established for a different user than the
     * last one (a dead session runs no sign-out hook), and once at launch to retry a failed attempt.
     */
    private void registerSampleUserSwitch(SampleTripReset sampleReset) {
        SampleTripUserSwitch userSwitch = new SampleTripUserSwitch(this::currentUserIdOrNull,
                sampleReset, new PrefsSampleUserStore(sampleUserStorage()),
                command -> authIo().execute(command), backupLog);
        sessionEvents.registerEstablished(userSwitch);
        userSwitch.resetIfUserChanged();
    }

    /** Backing storage of the guest-claim flag; a test application swaps in memory. */
    protected KeyValueStorage guestClaimStorage() {
        return new PrefsKeyValueStorage(this, PrefsGuestClaimStore.PREFS_FILE);
    }

    /** Backing storage of the last-sample-user marker; a test application swaps in memory. */
    protected KeyValueStorage sampleUserStorage() {
        return new PrefsKeyValueStorage(this, PrefsSampleUserStore.PREFS_FILE);
    }

    /** Signed-in user id, or null when signed out. Blocking: off the main thread only. */
    private String currentUserIdOrNull() {
        Session session = sessionStore().get();
        return session == null ? null : session.userId;
    }

    /**
     * One listener for the app's lifetime: a dead refresh token sends the user to Login with the
     * back stack cleared. De-duplicated by {@link SessionInvalidationHandler}; the events arrive on
     * an OkHttp thread, so the navigation hops to the main thread.
     */
    private void registerSessionInvalidationHandler() {
        Context app = this;
        sessionInvalidationHandler = new SessionInvalidationHandler(() ->
                AppExecutors.getInstance().mainThread().execute(() ->
                        app.startActivity(LoginActivity.newClearTaskIntent(app, true))));
        sessionEvents.register(sessionInvalidationHandler);
        // Re-arm where a session is really established (AuthRepository), not from the UI.
        sessionEvents.registerEstablished(sessionInvalidationHandler);
    }

    /** Disarmed on sign-out, pending flag for blocked background starts, re-armed on sign-in. */
    public SessionInvalidationHandler sessionInvalidationHandler() {
        return sessionInvalidationHandler;
    }

    /**
     * Dedicated single-thread executor for launch routing, account lookups and sign-out (blocking
     * Keystore/prefs work). Deliberately NOT {@code AppExecutors.diskIO()}, which Room repository
     * writes use. Sign-out hooks run here too: they must call DAOs directly and never block on
     * {@code TripRepository} callbacks (those complete on diskIO).
     */
    protected Executor authIo() {
        return authIo;
    }

    /** True while a sign-out is running; survives rotation because it lives on the Application. */
    public LiveData<Boolean> signingOut() {
        return signingOut;
    }

    /** Main thread only. */
    void setSigningOut(boolean value) {
        signingOut.setValue(value);
    }

    /** Catalog reads share the app-wide session; the repository is resolved lazily, so launch touches no disk. */
    private RemoteDataSource buildRemoteDataSource() {
        return new RemoteDataSource(new LazyTokenRefresher(this::authRepository), sessionEvents);
    }

    /**
     * Use the last good exchange rates straight away (so an offline start still has the full
     * currency list), then refresh in the background when they are missing or over 12 hours old.
     */
    private void startCurrencyRates() {
        CurrencyRepository currencyRepository = CurrencyRepository.create(this);
        currencyRepository.loadCached();
        currencyRepository.refreshIfStale();
    }

    public TripRepository getTripRepository() {
        return tripRepository;
    }

    /** Created on first use, never at launch: it opens the Keystore and prefs, so call it off the main thread. */
    protected synchronized SessionStore sessionStore() {
        if (sessionStore == null) {
            sessionStore = EncryptedPrefsSessionStore.create(this);
        }
        return sessionStore;
    }

    /**
     * The one app-wide {@link AuthRepository}, built on first call. Building it reads the encrypted
     * session store (Keystore plus prefs), which is slow, so first call from a worker thread when
     * you can (LoginActivity warms it that way). Its blocking methods must also run off-main.
     */
    public synchronized AuthRepository authRepository() {
        if (authRepository == null) {
            authRepository = new AuthRepository(sessionStore(), sessionEvents);
        }
        return authRepository;
    }

    /**
     * What the login screen signs in with. This and the protected hooks ({@link #sessionStore()},
     * {@link #authIo()}, {@link #logout()}) are the seams instrumented tests override by subclassing
     * this application (see the androidTest TripFitTestRunner); nothing in production overrides them.
     */
    public AuthService authService() {
        return authRepository();
    }

    /**
     * Whether this build has a Google web client id. When false the login screen hides the Google
     * button and its divider. A test application overrides it to true.
     */
    public boolean isGoogleSignInConfigured() {
        return !BuildConfig.GOOGLE_WEB_CLIENT_ID.trim().isEmpty();
    }

    /**
     * Seam for Google sign-in: one provider per click, built over the Activity that shows the
     * account sheet. Instrumented tests override it with a fake.
     */
    public GoogleIdTokenProvider googleIdTokenProvider(Context activityContext) {
        return new CredentialManagerGoogleIdTokenProvider(activityContext,
                BuildConfig.GOOGLE_WEB_CLIENT_ID);
    }

    /**
     * Fires when a refresh proves the session dead. Listeners run on an OkHttp worker thread, must
     * be idempotent and must hop to the main thread (see {@link SessionEvents}). The app registers
     * {@link SessionInvalidationHandler} for Login navigation.
     */
    public SessionEvents sessionEvents() {
        return sessionEvents;
    }

    /**
     * Sign-out as one operation (disarm dead-session navigation, server logout, local clear, hooks).
     * The coordinator is built once; hooks must be registered before its first use, see
     * {@link #registerSignOutHook}.
     */
    public synchronized SignOutCoordinator signOutCoordinator() {
        if (signOutCoordinator == null) {
            signOutCoordinator = new SignOutCoordinator(logout(), signOutHooks, authIo(),
                    AppExecutors.getInstance().mainThread(), this::sessionStore,
                    new SignOutCoordinator.Observer() {
                        @Override
                        public void onSignOutStarted() {
                            currentUser.set(null); // fail closed from the first moment
                            sessionInvalidationHandler.disarm();
                        }

                        @Override
                        public void onSignOutFailed() {
                            sessionInvalidationHandler.onSessionEstablished(); // still signed in
                            refreshCurrentUser(); // still signed in: read the user back
                        }
                    });
        }
        return signOutCoordinator;
    }

    /**
     * Adds a {@link SignOutHook}; hooks run in registration order after the session is cleared. S7b
     * (sample-trip reset) and S8d (backup-queue cancel) call this from {@code onCreate}. Closed
     * after the coordinator is first used: a late registration would silently never run, so it throws.
     */
    protected final synchronized void registerSignOutHook(SignOutHook hook) {
        if (signOutCoordinator != null) {
            throw new IllegalStateException("sign-out hooks must be registered before first use");
        }
        signOutHooks.add(hook);
    }

    /**
     * Reads the user back from the session store. A failing read leaves "signed out" (fail closed):
     * never a stale user, which would show the previous account's trips.
     */
    private void refreshCurrentUser() {
        try {
            currentUser.set(currentUserIdOrNull());
        } catch (RuntimeException e) {
            currentUser.set(null);
            backupLog.warn(TAG, e);
        }
    }

    /** Builds the auth stack off the main thread (it opens the Keystore); any failure is delivered, never thrown. */
    protected SignOutCoordinator.Logout logout() {
        return callback -> authIo().execute(() -> {
            try {
                authRepository().signOut(callback);
            } catch (RuntimeException e) {
                callback.onResult(AuthResult.<Void>failure(AuthError.UNKNOWN));
            }
        });
    }
}
