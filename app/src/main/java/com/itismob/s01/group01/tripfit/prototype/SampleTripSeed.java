package com.itismob.s01.group01.tripfit.prototype;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * What the bundled sample Tokyo trip is made of, in one place: the first-run seed
 * ({@code TripRepositoryImpl.ensureSeedData}) and the sign-out reset ({@link SampleTripReset}) both
 * build from this, so "seed state" cannot drift between them.
 */
public final class SampleTripSeed {

    /** Fixed id so the sample trip is idempotent across app restarts; it has no owner. */
    public static final String SEED_TRIP_ID = "seed-trip-tokyo";
    public static final String NAME = "Tokyo Trip";
    public static final String START_DATE = "2026-12-01";
    public static final int DAYS = 2;
    /**
     * The sample's own home currency. A constant on purpose: reading the device-wide default would
     * carry the previous user's currency choice into the next user's reset sample.
     */
    public static final String HOME_CURRENCY = "PHP";
    private static final String CITY = "Tokyo";

    /** One seeded stop: a catalog place on a day, with a fixed time when it is booked. */
    public static final class Stop {
        public final String placeId;
        public final int day;
        public final String time;

        Stop(String placeId, int day, String time) {
            this.placeId = placeId;
            this.day = day;
            this.time = time;
        }

        public boolean isBooked() {
            return time != null;
        }
    }

    public static final List<Stop> STOPS = Collections.unmodifiableList(Arrays.asList(
            new Stop("offline-senso-ji", 1, null),
            new Stop("offline-nakamise", 1, null),
            new Stop("offline-skytree", 1, "18:00"),
            new Stop("offline-meiji", 2, null),
            new Stop("offline-shibuya", 2, null),
            new Stop("offline-teamlab", 2, "15:30")));

    private SampleTripSeed() { }

    /** The sample trip's details: fixed, independent of any user's settings. */
    public static TripMeta meta() {
        return new TripMeta(CITY, TripDates.label(START_DATE, DAYS), DAYS, HOME_CURRENCY,
                START_DATE);
    }

    /** Gives the sample trip its details and sample flag in the store, once (keeps later edits). */
    public static void seedStoreState(PrototypeStore store) {
        if (!store.hasMeta(SEED_TRIP_ID)) {
            store.setMeta(SEED_TRIP_ID, meta());
            store.setSample(SEED_TRIP_ID, true);
        }
    }
}
