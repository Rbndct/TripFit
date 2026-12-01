package com.itismob.s01.group01.tripfit.data.remote.dto;

import com.google.gson.annotations.SerializedName;

/** PATCH body that soft-deletes a backup row; the only column it can touch is {@code deleted_at}. */
public final class TripDocumentDeletion {

    @SerializedName("deleted_at")
    private final String deletedAt;

    /** @param deletedAt an ISO-8601 UTC instant, e.g. {@code 2026-11-30T01:02:03Z} */
    public TripDocumentDeletion(String deletedAt) {
        this.deletedAt = deletedAt;
    }

    @Override
    public String toString() {
        return "TripDocumentDeletion{deletedAt=" + deletedAt + "}";
    }
}
