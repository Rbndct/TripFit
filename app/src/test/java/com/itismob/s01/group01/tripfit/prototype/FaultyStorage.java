package com.itismob.s01.group01.tripfit.prototype;

/** In-memory storage whose writes can be made to throw (async path) or be refused (durable path). */
final class FaultyStorage implements KeyValueStorage {

    private final InMemoryKeyValueStorage delegate = new InMemoryKeyValueStorage();
    volatile boolean throwOnPut;
    volatile boolean refuseSync;

    @Override
    public String getString(String key) {
        return delegate.getString(key);
    }

    @Override
    public void putString(String key, String value) {
        if (throwOnPut) {
            throw new IllegalStateException("disk full");
        }
        delegate.putString(key, value);
    }

    @Override
    public boolean putStringSync(String key, String value) {
        return !refuseSync && delegate.putStringSync(key, value);
    }

    @Override
    public boolean removeSync(String key) {
        return !refuseSync && delegate.removeSync(key);
    }
}
