package com.itismob.s01.group01.tripfit.data;

import com.itismob.s01.group01.tripfit.TripFitTestApp;
import com.itismob.s01.group01.tripfit.backup.BackupLog;
import com.itismob.s01.group01.tripfit.backup.TripChangeListener;
import com.itismob.s01.group01.tripfit.data.local.TripFitDatabase;

/**
 * Repositories for tests that need no session: every trip belongs to
 * {@link TripFitTestApp#FIXTURE_USER}. Production code has a single constructor that takes the real
 * current-user supplier; the fixture owner lives here, in test code only.
 */
public final class TestRepositories {

    private TestRepositories() {
    }

    public static TripRepositoryImpl withFixtureOwner(TripFitDatabase database) {
        return withFixtureOwner(database, null, null);
    }

    public static TripRepositoryImpl withFixtureOwner(TripFitDatabase database,
                                                      TripChangeListener listener) {
        return withFixtureOwner(database, listener, null);
    }

    public static TripRepositoryImpl withFixtureOwner(TripFitDatabase database,
                                                      TripChangeListener listener, BackupLog log) {
        return new TripRepositoryImpl(database, AppExecutors.getInstance(), new RemoteDataSource(),
                listener, log, () -> TripFitTestApp.FIXTURE_USER);
    }
}
