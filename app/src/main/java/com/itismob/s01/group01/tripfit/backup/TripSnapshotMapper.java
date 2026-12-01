package com.itismob.s01.group01.tripfit.backup;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.itismob.s01.group01.tripfit.data.local.entity.ItineraryItemEntity;
import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;
import com.itismob.s01.group01.tripfit.prototype.ItemDetails;
import com.itismob.s01.group01.tripfit.prototype.TripDoc;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Pure mapper from a trip's Room rows plus its persisted document to the backup JSON. The shape
 * is {@code {schema, trip, items, itemDetails, doc}}. Output is canonical (sorted keys, sorted
 * items), so equal input always serializes to the same string. The account id never appears.
 */
public final class TripSnapshotMapper {

    /**
     * Limit on the estimated size of {@code doc::text}. The DB cap (1,000,000) is checked on
     * {@code octet_length(doc::text)}, and Postgres jsonb text adds one space after every ':' and
     * ',' outside strings, so it is longer than Gson's compact output by an amount that depends on
     * the shape (tiny objects add the most). The estimate models exactly that; 980,000 leaves a 2%
     * margin under the cap.
     */
    public static final int MAX_JSONB_TEXT_BYTES = 980_000;

    /** Local-only flags that have no meaning on a backup. */
    private static final String[] LOCAL_DOC_FLAGS = {"synced", "sample"};

    /** Lets NaN/Infinity into the tree so {@link #isInvalid} reports them instead of Gson throwing. */
    private static final Gson GSON = new GsonBuilder().serializeSpecialFloatingPointValues().create();

    private TripSnapshotMapper() { }

    public static TripSnapshot map(TripEntity trip, List<ItineraryItemEntity> items, TripDoc doc,
                                   Map<String, ItemDetails> globalItemDetails) {
        if (trip == null) {
            throw new IllegalArgumentException("trip is required");
        }
        List<ItineraryItemEntity> sorted = sortedItems(items);

        JsonObject root = new JsonObject();
        root.addProperty("schema", TripSnapshot.SCHEMA_VERSION);
        root.add("trip", tripJson(trip));
        root.add("items", itemsJson(sorted));
        root.add("itemDetails", detailsJson(sorted, globalItemDetails));
        root.add("doc", docJson(doc));

        if (isInvalid(root)) {
            return TripSnapshot.invalid(trip.getId());
        }
        String json = sortKeys(root).toString();
        int bytes = json.getBytes(StandardCharsets.UTF_8).length;
        int estimate = bytes + jsonbSpacing(json);
        return estimate > MAX_JSONB_TEXT_BYTES
                ? TripSnapshot.tooLarge(trip.getId(), bytes, estimate)
                : TripSnapshot.ok(trip.getId(), json, bytes, estimate);
    }

    private static List<ItineraryItemEntity> sortedItems(List<ItineraryItemEntity> items) {
        List<ItineraryItemEntity> copy = new ArrayList<>();
        if (items != null) {
            copy.addAll(items);
        }
        copy.sort(Comparator.comparingInt(ItineraryItemEntity::getDay)
                .thenComparingInt(ItineraryItemEntity::getPosition)
                .thenComparing(ItineraryItemEntity::getId));
        return copy;
    }

    /** Deliberately omits {@code userId}: the server assigns ownership. */
    private static JsonObject tripJson(TripEntity trip) {
        // S8c note: journal photoUri (doc.journal[].photoUri) is a device-local content:// URI,
        // meaningless on another device; restore must not try to open it.
        JsonObject json = new JsonObject();
        json.addProperty("id", trip.getId());
        json.addProperty("name", trip.getName());
        json.addProperty("startDate", trip.getStartDate());
        json.addProperty("endDate", trip.getEndDate());
        json.addProperty("homeCurrency", trip.getHomeCurrency());
        json.addProperty("budget", trip.getBudget());
        return json;
    }

    private static JsonArray itemsJson(List<ItineraryItemEntity> items) {
        JsonArray array = new JsonArray();
        for (ItineraryItemEntity item : items) {
            JsonObject json = new JsonObject();
            json.addProperty("id", item.getId());
            json.addProperty("placeId", item.getPlaceId());
            json.addProperty("customName", item.getCustomName());
            json.addProperty("day", item.getDay());
            json.addProperty("time", item.getTime());
            json.addProperty("durationMin", item.getDurationMin());
            json.addProperty("isBooked", item.isBooked());
            json.addProperty("transportMode", item.getTransportMode());
            json.addProperty("bufferMin", item.getBufferMin());
            json.addProperty("position", item.getPosition());
            array.add(json);
        }
        return array;
    }

    /** Only details whose key is one of this trip's item ids. */
    private static JsonObject detailsJson(List<ItineraryItemEntity> items,
                                          Map<String, ItemDetails> all) {
        JsonObject json = new JsonObject();
        if (all == null) {
            return json;
        }
        for (ItineraryItemEntity item : items) {
            ItemDetails details = all.get(item.getId());
            if (details != null) {
                json.add(item.getId(), GSON.toJsonTree(details));
            }
        }
        return json;
    }

    private static JsonElement docJson(TripDoc doc) {
        if (doc == null) {
            return new JsonObject();
        }
        JsonObject json = GSON.toJsonTree(doc).getAsJsonObject();
        for (String flag : LOCAL_DOC_FLAGS) {
            json.remove(flag);
        }
        return json;
    }

    /** Count of ':' and ',' outside string literals: one extra byte each in jsonb::text. */
    private static int jsonbSpacing(String json) {
        int extra = 0;
        boolean inString = false;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == ':' || c == ',') {
                extra++;
            }
        }
        return extra;
    }

    /** True for NaN/Infinity numbers or a NUL character in any string value or object key. */
    private static boolean isInvalid(JsonElement element) {
        if (element.isJsonPrimitive()) {
            JsonPrimitive primitive = element.getAsJsonPrimitive();
            if (primitive.isNumber()) {
                double value = primitive.getAsDouble();
                return Double.isNaN(value) || Double.isInfinite(value);
            }
            return primitive.isString() && primitive.getAsString().indexOf('\u0000') >= 0;
        }
        if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                if (isInvalid(child)) {
                    return true;
                }
            }
            return false;
        }
        if (element.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                if (entry.getKey().indexOf('\u0000') >= 0 || isInvalid(entry.getValue())) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Recursively rebuilds objects with keys in natural order. */
    private static JsonElement sortKeys(JsonElement element) {
        if (element.isJsonArray()) {
            JsonArray sorted = new JsonArray();
            for (JsonElement child : element.getAsJsonArray()) {
                sorted.add(sortKeys(child));
            }
            return sorted;
        }
        if (!element.isJsonObject()) {
            return element;
        }
        TreeMap<String, JsonElement> ordered = new TreeMap<>();
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            ordered.put(entry.getKey(), sortKeys(entry.getValue()));
        }
        JsonObject result = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : ordered.entrySet()) {
            result.add(entry.getKey(), entry.getValue());
        }
        return result;
    }
}
