package com.itismob.s01.group01.tripfit.backup;

import com.itismob.s01.group01.tripfit.prototype.KeyValueStorage;

import java.util.HashMap;
import java.util.Map;

/** In-memory storage a test application can empty between tests. */
public final class ClearableStorage implements KeyValueStorage {

    private final Map<String, String> values = new HashMap<>();
    private volatile boolean refuseWrites;

    /** While true, durable writes report that they did not reach disk. */
    public void setRefuseWrites(boolean refuse) {
        refuseWrites = refuse;
    }

    @Override
    public synchronized String getString(String key) {
        return values.get(key);
    }

    @Override
    public synchronized void putString(String key, String value) {
        values.put(key, value);
    }

    @Override
    public synchronized boolean putStringSync(String key, String value) {
        if (refuseWrites) {
            return false;
        }
        values.put(key, value);
        return true;
    }

    @Override
    public synchronized boolean removeSync(String key) {
        if (refuseWrites) {
            return false;
        }
        values.remove(key);
        return true;
    }

    public synchronized void clear() {
        refuseWrites = false;
        values.clear();
    }
}
