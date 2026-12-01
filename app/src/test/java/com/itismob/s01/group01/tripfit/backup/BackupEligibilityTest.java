package com.itismob.s01.group01.tripfit.backup;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.prototype.SampleTripSeed;

import org.junit.Test;

import java.util.UUID;

public class BackupEligibilityTest {

    @Test
    public void sampleTrip_notEligible() {
        assertFalse(BackupEligibility.isEligible(SampleTripSeed.SEED_TRIP_ID));
    }

    @Test
    public void uuidTrip_eligible() {
        assertTrue(BackupEligibility.isEligible(UUID.randomUUID().toString()));
        assertTrue(BackupEligibility.isEligible("123e4567-e89b-12d3-a456-426614174000"));
    }

    @Test
    public void nonUuidTrip_notEligible() {
        assertFalse(BackupEligibility.isEligible("trip-1"));
        assertFalse(BackupEligibility.isEligible("1-1-1-1-1"));
        assertFalse(BackupEligibility.isEligible(" 123e4567-e89b-12d3-a456-426614174000"));
        assertFalse(BackupEligibility.isEligible("123e4567e89b12d3a456426614174000"));
        assertFalse(BackupEligibility.isEligible("123e4567-e89b-12d3-a456-42661417400g"));
    }

    @Test
    public void uppercaseUuid_notEligible() {
        assertFalse(BackupEligibility.isEligible("123E4567-E89B-12D3-A456-426614174000"));
        assertFalse(BackupEligibility.isEligible("123e4567-e89b-12d3-a456-42661417400A"));
    }

    @Test
    public void nonCanonicalButParseableUuid_notEligible() {
        // UUID.fromString tolerates short groups; they must not pass.
        assertFalse(BackupEligibility.isEligible("123e4567-e89b-12d3-a456-4266141740000"));
    }

    @Test
    public void nullOrBlank_notEligible() {
        assertFalse(BackupEligibility.isEligible(null));
        assertFalse(BackupEligibility.isEligible(""));
    }
}
