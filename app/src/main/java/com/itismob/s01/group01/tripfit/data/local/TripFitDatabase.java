package com.itismob.s01.group01.tripfit.data.local;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.annotation.NonNull;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.itismob.s01.group01.tripfit.data.local.dao.CityDao;
import com.itismob.s01.group01.tripfit.data.local.dao.ItineraryItemDao;
import com.itismob.s01.group01.tripfit.data.local.dao.PlaceDao;
import com.itismob.s01.group01.tripfit.data.local.dao.TripDao;
import com.itismob.s01.group01.tripfit.data.local.entity.CityEntity;
import com.itismob.s01.group01.tripfit.data.local.entity.ItineraryItemEntity;
import com.itismob.s01.group01.tripfit.data.local.entity.PlaceEntity;
import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;

@Database(
        entities = {
                CityEntity.class,
                PlaceEntity.class,
                TripEntity.class,
                ItineraryItemEntity.class
        },
        version = 2,
        exportSchema = false
)
public abstract class TripFitDatabase extends RoomDatabase {

    private static final String DB_NAME = "tripfit.db";
    private static volatile TripFitDatabase instance;

    /** v2 drops the never-used expenses table; expenses live in PrototypeStore. */
    static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("DROP TABLE IF EXISTS `expenses`");
        }
    };

    public abstract CityDao cityDao();

    public abstract PlaceDao placeDao();

    public abstract TripDao tripDao();

    public abstract ItineraryItemDao itineraryItemDao();

    public static TripFitDatabase getInstance(Context context) {
        if (instance == null) {
            synchronized (TripFitDatabase.class) {
                if (instance == null) {
                    instance = Room.databaseBuilder(
                            context.getApplicationContext(),
                            TripFitDatabase.class,
                            DB_NAME
                    ).addMigrations(MIGRATION_1_2).build();
                }
            }
        }
        return instance;
    }
}
