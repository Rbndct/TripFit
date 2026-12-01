package com.itismob.s01.group01.tripfit.prototype;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

/**
 * SharedPreferences-backed storage. Uses its own file, never Kevin's {@code trippings_prototype_v1}
 * (that file holds an incompatible {@code TripSnapshot} array).
 */
public final class PrefsKeyValueStorage implements KeyValueStorage {

    public static final String FILE_NAME = "trippings_store_v2";

    private final SharedPreferences preferences;

    public PrefsKeyValueStorage(Context context) {
        this(context, FILE_NAME);
    }

    public PrefsKeyValueStorage(Context context, String fileName) {
        preferences = context.getApplicationContext()
                .getSharedPreferences(fileName, Context.MODE_PRIVATE);
    }

    @Nullable
    @Override
    public String getString(String key) {
        return preferences.getString(key, null);
    }

    @Override
    public void putString(String key, String value) {
        preferences.edit().putString(key, value).apply();
    }

    @SuppressLint("ApplySharedPref") // commit() is intended: caller needs the write durable
    @Override
    public boolean putStringSync(String key, String value) {
        return preferences.edit().putString(key, value).commit();
    }

    @SuppressLint("ApplySharedPref") // commit() is intended: caller needs the write durable
    @Override
    public boolean removeSync(String key) {
        return preferences.edit().remove(key).commit();
    }
}
