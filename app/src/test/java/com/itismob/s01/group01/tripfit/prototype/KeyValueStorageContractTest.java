package com.itismob.s01.group01.tripfit.prototype;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class KeyValueStorageContractTest {

    @Test
    public void inMemory_syncWritesReportSuccess() {
        InMemoryKeyValueStorage storage = new InMemoryKeyValueStorage();

        assertTrue(storage.putStringSync("k", "v"));
        assertEquals("v", storage.getString("k"));
        assertTrue(storage.removeSync("k"));
        assertNull(storage.getString("k"));
    }
}
