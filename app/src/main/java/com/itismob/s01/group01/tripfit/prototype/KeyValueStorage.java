package com.itismob.s01.group01.tripfit.prototype;

import androidx.annotation.Nullable;

/** Minimal string key/value seam behind {@link PrototypeStore} (SharedPreferences in the app). */
public interface KeyValueStorage {

    @Nullable
    String getString(String key);

    /** Asynchronous write; fine for data that can be rebuilt. */
    void putString(String key, String value);

    /**
     * Blocks until the value is on disk. Do not call from the main thread.
     *
     * @return true when the write was persisted; false when it was not (callers that need
     *         durability must treat false as a failure)
     */
    boolean putStringSync(String key, String value);

    /**
     * Removes the key and blocks until that is on disk. Do not call from the main thread.
     *
     * @return true when the removal was persisted
     */
    boolean removeSync(String key);
}
