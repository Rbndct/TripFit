package com.itismob.s01.group01.tripfit.backup;

/**
 * Immutable result of mapping one trip to its backup JSON. The WHOLE snapshot JSON (schema, trip,
 * items, itemDetails and doc) is what goes into the {@code trip_documents.doc} column, so the size
 * budget applies to all of it, not just the nested {@code doc} part.
 *
 * <p>{@link Status#TOO_LARGE} and {@link Status#INVALID} are terminal: retrying the same data
 * cannot succeed, so callers must not retry them until the trip changes.
 */
public final class TripSnapshot {

    public enum Status { OK, TOO_LARGE, INVALID }

    /** Version of the JSON shape, stored in the {@code schema} column and the document. */
    public static final int SCHEMA_VERSION = 1;

    private final String tripId;
    private final int schema;
    private final Status status;
    private final String json;
    private final int byteSize;
    private final int jsonbEstimate;

    private TripSnapshot(String tripId, int schema, Status status, String json, int byteSize,
                         int jsonbEstimate) {
        this.tripId = tripId;
        this.schema = schema;
        this.status = status;
        this.json = json;
        this.byteSize = byteSize;
        this.jsonbEstimate = jsonbEstimate;
    }

    static TripSnapshot ok(String tripId, String json, int byteSize, int jsonbEstimate) {
        return new TripSnapshot(tripId, SCHEMA_VERSION, Status.OK, json, byteSize,
                jsonbEstimate);
    }

    /** No JSON is kept: an oversized document must never be uploaded. */
    static TripSnapshot tooLarge(String tripId, int byteSize, int jsonbEstimate) {
        return new TripSnapshot(tripId, SCHEMA_VERSION, Status.TOO_LARGE, null, byteSize,
                jsonbEstimate);
    }

    /** NaN/Infinity or a NUL character: Postgres jsonb would reject it. No JSON is kept. */
    static TripSnapshot invalid(String tripId) {
        return new TripSnapshot(tripId, SCHEMA_VERSION, Status.INVALID, null, 0, 0);
    }

    public String getTripId() {
        return tripId;
    }

    public int getSchema() {
        return schema;
    }

    public Status getStatus() {
        return status;
    }

    /** Serialized document; null unless {@link #getStatus()} is {@link Status#OK}. */
    public String getJson() {
        return json;
    }

    /**
     * Estimated UTF-8 size of Postgres {@code doc::text} (compact size plus one byte per ':' and
     * ',' outside strings). This, not {@link #getByteSize()}, is what the size limit applies to.
     */
    public int getJsonbEstimate() {
        return jsonbEstimate;
    }

    /** UTF-8 size of the compact serialized document. */
    public int getByteSize() {
        return byteSize;
    }
}
