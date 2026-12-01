package com.itismob.s01.group01.tripfit.data.remote.dto;

import com.google.gson.JsonElement;
import com.google.gson.annotations.SerializedName;

/**
 * Request body for one {@code trip_documents} upsert. It deliberately has no {@code user_id} and
 * no {@code updated_at} field: the server sets both, so the client cannot send them. The document
 * is trip content: {@link #toString()} never prints it.
 */
public final class TripDocumentRow {

    @SerializedName("trip_id")
    private final String tripId;

    @SerializedName("doc")
    private final JsonElement doc;

    @SerializedName("schema")
    private final int schema;

    private TripDocumentRow(String tripId, JsonElement doc, int schema) {
        this.tripId = tripId;
        this.doc = doc;
        this.schema = schema;
    }

    public static TripDocumentRow of(String tripId, JsonElement doc, int schema) {
        return new TripDocumentRow(tripId, doc, schema);
    }

    @Override
    public String toString() {
        return "TripDocumentRow{schema=" + schema + ", doc=<redacted>}";
    }
}
