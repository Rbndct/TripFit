package com.itismob.s01.group01.tripfit.backup;

/**
 * A backup state write did not reach disk. Thrown so the caller knows the change is not durable
 * (and therefore must not schedule an upload for it). The message never carries ids.
 */
public final class BackupStorageException extends RuntimeException {

    public BackupStorageException(String message) {
        super(message);
    }
}
