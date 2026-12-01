package com.itismob.s01.group01.tripfit.backup;

/** Test-only ownership checks. Production has no allow-all: its default is DENY_ALL until S7a. */
final class TestOwnership {

    static final BackupTrigger.OwnershipCheck ALLOW_ALL = (tripId, userId) -> true;

    private TestOwnership() {
    }
}
