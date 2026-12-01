package com.itismob.s01.group01.tripfit.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.itismob.s01.group01.tripfit.data.local.entity.ItineraryItemEntity;
import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;

import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

public class RoomBackupSnapshotSourceTest {

    private static final String TRIP = "11111111-1111-4111-8111-111111111111";

    @Test
    public void build_missingTripReturnsNull() {
        RoomBackupSnapshotSource source = new RoomBackupSnapshotSource(id -> null,
                id -> Collections.emptyList(), id -> null, ids -> Collections.emptyMap());

        assertNull(source.build(TRIP));
        assertFalse(source.tripExists(TRIP));
    }

    @Test
    public void build_readsCurrentStateAndAsksDetailsForTheTripsStops() {
        TripEntity trip = new TripEntity(TRIP, "owner", "Tokyo", null, null, "PHP", null);
        List<ItineraryItemEntity> stops = Collections.singletonList(new ItineraryItemEntity(
                "item-a", TRIP, "place-1", null, 1, "09:00", 60, false, null, null, 0));
        AtomicReference<java.util.Collection<String>> asked = new AtomicReference<>();
        RoomBackupSnapshotSource source = new RoomBackupSnapshotSource(id -> trip, id -> stops,
                id -> null, ids -> {
                    asked.set(ids);
                    return Collections.emptyMap();
                });

        TripSnapshot snapshot = source.build(TRIP);

        assertTrue(source.tripExists(TRIP));
        assertEquals(TripSnapshot.Status.OK, snapshot.getStatus());
        assertEquals(Collections.singletonList("item-a"), List.copyOf(asked.get()));
        assertFalse(snapshot.getJson().contains("owner")); // the account id never leaves the device
    }
}
