package com.itismob.s01.group01.tripfit.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.itismob.s01.group01.tripfit.data.local.entity.ItineraryItemEntity;
import com.itismob.s01.group01.tripfit.data.local.entity.TripEntity;
import com.itismob.s01.group01.tripfit.prototype.ItemDetails;
import com.itismob.s01.group01.tripfit.prototype.TripDoc;
import com.itismob.s01.group01.tripfit.prototype.TripDocTestFactory;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

public class TripSnapshotMapperTest {

    private static final String TRIP_ID = "123e4567-e89b-12d3-a456-426614174000";

    private static TripEntity trip() {
        return new TripEntity(TRIP_ID, "user-secret-id", "Tokyo Trip", "2026-12-01",
                "2026-12-03", "PHP", 15000.5);
    }

    private static List<ItineraryItemEntity> items() {
        return Arrays.asList(
                new ItineraryItemEntity("item-a", TRIP_ID, "place-2", null, 2, "10:00", 60, true,
                        "WALK", 10, 1),
                new ItineraryItemEntity("item-b", TRIP_ID, null, "Senso-ji", 1, "09:00", null,
                        false, null, null, 0));
    }

    private static Map<String, ItemDetails> details() {
        Map<String, ItemDetails> map = new LinkedHashMap<>();
        map.put("item-a", new ItemDetails(500, "JPY", "FOOD", false));
        map.put("item-b", new ItemDetails(0, "JPY", "ACTIVITY", true));
        map.put("other-trip-item", new ItemDetails(9, "USD", "OTHER", true));
        return map;
    }

    private static TripSnapshot build() {
        return TripSnapshotMapper.map(trip(), items(), TripDocTestFactory.fullDoc(), details());
    }

    private static JsonObject root(TripSnapshot snapshot) {
        return JsonParser.parseString(snapshot.getJson()).getAsJsonObject();
    }

    @Test
    public void hasSchemaVersion1() {
        TripSnapshot snapshot = build();
        assertEquals(TripSnapshot.Status.OK, snapshot.getStatus());
        assertEquals(1, snapshot.getSchema());
        assertEquals(1, root(snapshot).get("schema").getAsInt());
        assertEquals(TRIP_ID, snapshot.getTripId());
        assertEquals(snapshot.getJson().getBytes(StandardCharsets.UTF_8).length,
                snapshot.getByteSize());
    }

    @Test
    public void includesTripRowAndItineraryItems() {
        JsonObject root = root(build());
        JsonObject trip = root.getAsJsonObject("trip");
        assertEquals(TRIP_ID, trip.get("id").getAsString());
        assertEquals("Tokyo Trip", trip.get("name").getAsString());
        assertEquals("2026-12-01", trip.get("startDate").getAsString());
        assertEquals("2026-12-03", trip.get("endDate").getAsString());
        assertEquals("PHP", trip.get("homeCurrency").getAsString());
        assertEquals(15000.5, trip.get("budget").getAsDouble(), 0.0);

        JsonArray array = root.getAsJsonArray("items");
        assertEquals(2, array.size());
        // Ordered by day then position, regardless of input order.
        JsonObject first = array.get(0).getAsJsonObject();
        assertEquals("item-b", first.get("id").getAsString());
        assertEquals("Senso-ji", first.get("customName").getAsString());
        assertTrue(first.get("placeId").isJsonNull());
        assertTrue(first.get("durationMin").isJsonNull());
        assertFalse(first.get("isBooked").getAsBoolean());
        JsonObject second = array.get(1).getAsJsonObject();
        assertEquals("item-a", second.get("id").getAsString());
        assertEquals("place-2", second.get("placeId").getAsString());
        assertEquals(60, second.get("durationMin").getAsInt());
        assertTrue(second.get("isBooked").getAsBoolean());
        assertEquals("WALK", second.get("transportMode").getAsString());
        assertEquals(10, second.get("bufferMin").getAsInt());
        assertEquals(2, second.get("day").getAsInt());
        assertEquals(1, second.get("position").getAsInt());
        assertEquals("10:00", second.get("time").getAsString());
    }

    @Test
    public void joinsItemDetailsByThisTripsItemIdsOnly() {
        JsonObject d = root(build()).getAsJsonObject("itemDetails");
        assertEquals(2, d.size());
        assertFalse(d.has("other-trip-item"));
        JsonObject b = d.getAsJsonObject("item-a");
        assertEquals(500.0, b.get("cost").getAsDouble(), 0.0);
        assertEquals("JPY", b.get("costCurrency").getAsString());
        assertEquals("FOOD", b.get("category").getAsString());
        assertFalse(b.get("outdoor").getAsBoolean());
        assertTrue(d.getAsJsonObject("item-b").get("outdoor").getAsBoolean());
    }

    @Test
    public void includesBudgetExpensesJournalWeatherGroup() {
        JsonObject doc = root(build()).getAsJsonObject("doc");
        assertEquals("Tokyo", doc.getAsJsonObject("meta").get("city").getAsString());
        JsonObject budget = doc.getAsJsonObject("budget");
        assertEquals("JPY", budget.get("localCurrency").getAsString());
        assertTrue(budget.get("perDay").getAsBoolean());
        assertEquals(4500.0, budget.getAsJsonObject("limits").get("FOOD").getAsDouble(), 0.0);
        assertEquals("Ramen", doc.getAsJsonArray("expenses").get(0).getAsJsonObject()
                .get("title").getAsString());
        assertEquals("Lovely morning", doc.getAsJsonArray("journal").get(0).getAsJsonObject()
                .get("note").getAsString());
        assertEquals(3, doc.getAsJsonArray("weather").size());
        assertEquals("Ana", doc.getAsJsonArray("members").get(0).getAsString());
        assertEquals("item-a", doc.getAsJsonArray("votes").get(0).getAsString());
    }

    @Test
    public void omitsUserId() {
        String json = build().getJson();
        assertFalse(json.contains("user-secret-id"));
        assertFalse(json.toLowerCase().contains("userid"));
        assertFalse(json.toLowerCase().contains("user_id"));
    }

    @Test
    public void nullDatesSerializeAsNull() {
        TripEntity undated = new TripEntity(TRIP_ID, null, "No dates", null, null, null, null);
        TripSnapshot snapshot = TripSnapshotMapper.map(undated, Collections.emptyList(),
                TripDocTestFactory.emptyDoc(), Collections.emptyMap());
        JsonObject trip = root(snapshot).getAsJsonObject("trip");
        assertTrue(trip.has("startDate") && trip.get("startDate").isJsonNull());
        assertTrue(trip.has("endDate") && trip.get("endDate").isJsonNull());
        assertTrue(trip.has("budget") && trip.get("budget").isJsonNull());
        assertTrue(trip.has("homeCurrency") && trip.get("homeCurrency").isJsonNull());
        assertEquals(0, root(snapshot).getAsJsonArray("items").size());
    }

    @Test
    public void isDeterministic() {
        TripDoc docA = TripDocTestFactory.fullDoc();
        TripDoc docB = TripDocTestFactory.fullDoc();
        // Same limits, opposite insertion order (LinkedHashMap keeps it), so only key sorting
        // can make the two outputs equal.
        TripDocTestFactory.reverseLimitInsertionOrder(docB);
        assertEquals(Arrays.asList("FOOD", "ACTIVITY", "TRANSPORT"),
                new ArrayList<>(TripDocTestFactory.limitKeys(docA)));
        assertEquals(Arrays.asList("TRANSPORT", "ACTIVITY", "FOOD"),
                new ArrayList<>(TripDocTestFactory.limitKeys(docB)));
        List<ItineraryItemEntity> reversed = new ArrayList<>(items());
        Collections.reverse(reversed);
        Map<String, ItemDetails> reorderedDetails = new LinkedHashMap<>();
        List<String> keys = new ArrayList<>(details().keySet());
        Collections.reverse(keys);
        for (String key : keys) {
            reorderedDetails.put(key, details().get(key));
        }
        String one = TripSnapshotMapper.map(trip(), items(), docA, details()).getJson();
        String two = TripSnapshotMapper.map(trip(), reversed, docB, reorderedDetails).getJson();
        assertEquals(one, two);
        assertEquals(one, build().getJson());
        // Keys are in natural order even where the source order was not.
        assertTrue(one.indexOf("\"ACTIVITY\"") < one.indexOf("\"FOOD\""));
        assertTrue(one.indexOf("\"FOOD\"") < one.indexOf("\"TRANSPORT\""));
        assertTrue(one.indexOf("\"item-a\":{\"category") < one.indexOf("\"item-b\":{\"category"));
    }

    @Test
    public void docFieldsMatchSourceFieldByField() {
        JsonObject doc = root(build()).getAsJsonObject("doc");
        JsonObject meta = doc.getAsJsonObject("meta");
        assertEquals("Tokyo", meta.get("city").getAsString());
        assertEquals("Dec 1-3", meta.get("dates").getAsString());
        assertEquals("2026-12-01", meta.get("startDate").getAsString());
        assertEquals(3, meta.get("days").getAsInt());
        assertEquals("PHP", meta.get("homeCurrency").getAsString());

        JsonObject budget = doc.getAsJsonObject("budget");
        assertEquals("PHP", budget.get("homeCurrency").getAsString());
        assertEquals("JPY", budget.get("localCurrency").getAsString());
        assertEquals(15000.5, budget.get("amount").getAsDouble(), 0.0);
        assertTrue(budget.get("perDay").getAsBoolean());
        JsonObject limits = budget.getAsJsonObject("limits");
        assertEquals(3, limits.size());
        assertEquals(4500.0, limits.get("FOOD").getAsDouble(), 0.0);
        assertEquals(6000.0, limits.get("ACTIVITY").getAsDouble(), 0.0);
        assertEquals(3000.0, limits.get("TRANSPORT").getAsDouble(), 0.0);

        JsonObject expense = doc.getAsJsonArray("expenses").get(0).getAsJsonObject();
        assertEquals("exp-1", expense.get("id").getAsString());
        assertEquals("Ramen", expense.get("title").getAsString());
        assertEquals("FOOD", expense.get("category").getAsString());
        assertEquals("JPY", expense.get("localCurrency").getAsString());
        assertEquals(980.0, expense.get("amountLocal").getAsDouble(), 0.0);

        JsonObject journal = doc.getAsJsonArray("journal").get(0).getAsJsonObject();
        assertEquals("j-1", journal.get("id").getAsString());
        assertEquals(1, journal.get("day").getAsInt());
        assertEquals("Senso-ji", journal.get("stopName").getAsString());
        assertEquals("item-a", journal.get("stopId").getAsString());
        assertEquals("Lovely morning", journal.get("note").getAsString());

        assertEquals("[\"Ana\",\"Ben\"]", doc.getAsJsonArray("members").toString());
        assertEquals("[\"Sunny\",\"Rain\",\"Cloudy\"]", doc.getAsJsonArray("weather").toString());
        assertEquals("[\"api\",\"api\",\"estimate\"]",
                doc.getAsJsonArray("weatherSource").toString());
        assertEquals("[1,2,3]", doc.getAsJsonArray("weatherFetchedAt").toString());
    }

    @Test
    public void localOnlyFlagsAreDropped() {
        JsonObject doc = root(build()).getAsJsonObject("doc");
        assertFalse(doc.has("synced"));
        assertFalse(doc.has("sample"));
    }

    /**
     * Everything the backup uploads. The "Back up my trips" disclosure (strings_prototype.xml,
     * backup_disclosure_message; BackupDisclosureCopyTest) must name all of it: a new field
     * here means updating that copy in the same change.
     */
    private static final String[] EXPECTED_KEY_PATHS = {
            "doc", "doc.budget", "doc.budget.amount", "doc.budget.homeCurrency",
            "doc.budget.limits", "doc.budget.limits.*", "doc.budget.localCurrency",
            "doc.budget.perDay", "doc.expenses", "doc.expenses[].amountLocal",
            "doc.expenses[].category", "doc.expenses[].id", "doc.expenses[].localCurrency",
            "doc.expenses[].title", "doc.journal", "doc.journal[].day",
            "doc.journal[].hasPhoto", "doc.journal[].id", "doc.journal[].note",
            "doc.journal[].photoUri", "doc.journal[].stopId", "doc.journal[].stopName",
            "doc.members", "doc.meta", "doc.meta.archived", "doc.meta.city",
            "doc.meta.dates", "doc.meta.days", "doc.meta.homeCurrency", "doc.meta.startDate", "doc.votes", "doc.weather",
            "doc.weatherFetchedAt", "doc.weatherSource",
            "itemDetails", "itemDetails.*", "itemDetails.*.category", "itemDetails.*.cost",
            "itemDetails.*.costCurrency", "itemDetails.*.outdoor",
            "items", "items[].bufferMin", "items[].customName", "items[].day",
            "items[].durationMin", "items[].id", "items[].isBooked", "items[].placeId",
            "items[].position", "items[].time", "items[].transportMode",
            "schema", "trip", "trip.budget", "trip.endDate", "trip.homeCurrency", "trip.id",
            "trip.name", "trip.startDate"
    };

    /** Every key path; keys of data-keyed maps collapse to "*", array elements to "[]". */
    private static void collectPaths(String path, JsonElement element, Set<String> out) {
        if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                collectPaths(path + "[]", child, out);
            }
        } else if (element.isJsonObject()) {
            boolean dataKeyed = path.equals("itemDetails") || path.equals("doc.budget.limits");
            for (Map.Entry<String, JsonElement> e : element.getAsJsonObject().entrySet()) {
                String child = path.isEmpty() ? e.getKey()
                        : path + "." + (dataKeyed ? "*" : e.getKey());
                out.add(child);
                collectPaths(child, e.getValue(), out);
            }
        }
    }

    @Test
    public void serializedKeySetIsPinned_newFieldFailsTheBuild() {
        Set<String> actual = new TreeSet<>();
        collectPaths("", root(build()), actual);
        assertEquals(new TreeSet<>(Arrays.asList(EXPECTED_KEY_PATHS)), actual);
    }

    private static void collectAllKeys(JsonElement element, Set<String> out) {
        if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                collectAllKeys(child, out);
            }
        } else if (element.isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : element.getAsJsonObject().entrySet()) {
                out.add(e.getKey());
                collectAllKeys(e.getValue(), out);
            }
        }
    }

    @Test
    public void noKeyAnywhereLooksLikeAnIdentityOrSecret() {
        Set<String> keys = new TreeSet<>();
        collectAllKeys(root(build()), keys);
        assertFalse(keys.isEmpty());
        Pattern denied = Pattern.compile("user|token|key|session|email|password",
                Pattern.CASE_INSENSITIVE);
        for (String key : keys) {
            assertFalse("denied key: " + key, denied.matcher(key).find());
        }
    }

    @Test
    public void journalPhotosAreUriStringsNotBytes() {
        JsonObject entry = root(build()).getAsJsonObject("doc").getAsJsonArray("journal")
                .get(0).getAsJsonObject();
        assertTrue(entry.get("hasPhoto").getAsBoolean());
        assertEquals("content://media/picker/1/photo", entry.get("photoUri").getAsString());
    }

    @Test
    public void manyJournalEntries_staysUnderLimit() {
        TripSnapshot snapshot = TripSnapshotMapper.map(trip(), items(),
                TripDocTestFactory.docWithManyJournalEntries(2000), details());
        assertEquals(TripSnapshot.Status.OK, snapshot.getStatus());
        assertTrue(snapshot.getJsonbEstimate() <= TripSnapshotMapper.MAX_JSONB_TEXT_BYTES);
        assertTrue(snapshot.getByteSize() > 100_000);
    }

    @Test
    public void limitIs980kLeavingTwoPercentUnderTheDbCap() {
        assertEquals(980_000, TripSnapshotMapper.MAX_JSONB_TEXT_BYTES);
    }

    private static TripSnapshot mapNote(int chars, char fill) {
        return TripSnapshotMapper.map(trip(), items(),
                TripDocTestFactory.docWithHugeNote(chars, fill), details());
    }

    @Test
    public void estimateAtExactlyTheLimit_isOk() {
        int base = mapNote(0, 'a').getJsonbEstimate();
        TripSnapshot snapshot = mapNote(TripSnapshotMapper.MAX_JSONB_TEXT_BYTES - base, 'a');
        assertEquals(TripSnapshotMapper.MAX_JSONB_TEXT_BYTES, snapshot.getJsonbEstimate());
        assertEquals(TripSnapshot.Status.OK, snapshot.getStatus());
        assertEquals(snapshot.getJson().getBytes(StandardCharsets.UTF_8).length,
                snapshot.getByteSize());
        assertTrue(snapshot.getJsonbEstimate() > snapshot.getByteSize());
    }

    @Test
    public void estimateOneOverTheLimit_isTooLarge() {
        int base = mapNote(0, 'a').getJsonbEstimate();
        TripSnapshot snapshot = mapNote(TripSnapshotMapper.MAX_JSONB_TEXT_BYTES - base + 1, 'a');
        assertEquals(TripSnapshotMapper.MAX_JSONB_TEXT_BYTES + 1, snapshot.getJsonbEstimate());
        assertEquals(TripSnapshot.Status.TOO_LARGE, snapshot.getStatus());
        assertNull(snapshot.getJson());
    }

    /** Length of the text Postgres jsonb::text yields: one extra space after each ':' and ','. */
    private static int jsonbTextLength(String json) {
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
        return json.getBytes(StandardCharsets.UTF_8).length + extra;
    }

    @Test
    public void manyTinyObjects_neverExceedServerCapOnceSpacedForJsonb() {
        int base = TripSnapshotMapper.map(trip(), items(),
                TripDocTestFactory.docWithTinyExpenses(0), details()).getJsonbEstimate();
        int perRecord = TripSnapshotMapper.map(trip(), items(),
                TripDocTestFactory.docWithTinyExpenses(1000), details()).getJsonbEstimate() - base;
        perRecord = perRecord / 1000 + 1;
        int fits = (TripSnapshotMapper.MAX_JSONB_TEXT_BYTES - base) / perRecord;

        TripSnapshot ok = TripSnapshotMapper.map(trip(), items(),
                TripDocTestFactory.docWithTinyExpenses(fits - 5), details());
        assertEquals(TripSnapshot.Status.OK, ok.getStatus());
        assertTrue(ok.getJsonbEstimate() > TripSnapshotMapper.MAX_JSONB_TEXT_BYTES * 9 / 10);
        assertEquals(jsonbTextLength(ok.getJson()), ok.getJsonbEstimate());
        assertTrue(jsonbTextLength(ok.getJson()) <= 1_000_000);

        TripSnapshot big = TripSnapshotMapper.map(trip(), items(),
                TripDocTestFactory.docWithTinyExpenses(fits * 2), details());
        assertEquals(TripSnapshot.Status.TOO_LARGE, big.getStatus());
        assertNull(big.getJson());
    }

    @Test
    public void overLimit_returnsTooLarge() {
        // Multi-byte characters: the limit is measured in UTF-8 bytes, not chars.
        TripSnapshot snapshot = mapNote(500_000, '\u00e9');
        assertEquals(TripSnapshot.Status.TOO_LARGE, snapshot.getStatus());
        assertNull(snapshot.getJson());
        assertTrue(snapshot.getJsonbEstimate() > TripSnapshotMapper.MAX_JSONB_TEXT_BYTES);
        assertEquals(TRIP_ID, snapshot.getTripId());
    }

    @Test
    public void charCountUnderLimitButUtf8BytesOver_isTooLarge() {
        // 495k chars is under the limit as chars but ~990k as UTF-8 bytes.
        TripSnapshot snapshot = mapNote(495_000, '\u00e9');
        assertTrue(snapshot.getByteSize() > TripSnapshotMapper.MAX_JSONB_TEXT_BYTES);
        assertEquals(TripSnapshot.Status.TOO_LARGE, snapshot.getStatus());
    }

    private static void assertInvalid(TripSnapshot snapshot) {
        assertEquals(TripSnapshot.Status.INVALID, snapshot.getStatus());
        assertNull(snapshot.getJson());
        assertEquals(TRIP_ID, snapshot.getTripId());
    }

    private static TripSnapshot mapDoc(TripDoc doc) {
        return TripSnapshotMapper.map(trip(), items(), doc, details());
    }

    @Test
    public void nonFiniteDocDoubles_areInvalid() {
        assertInvalid(mapDoc(TripDocTestFactory.withBudgetAmount(Double.NaN)));
        assertInvalid(mapDoc(TripDocTestFactory.withBudgetAmount(Double.POSITIVE_INFINITY)));
        assertInvalid(mapDoc(TripDocTestFactory.withExpenseAmount(Double.NEGATIVE_INFINITY)));
        assertInvalid(mapDoc(TripDocTestFactory.withExpenseAmount(Double.NaN)));
    }

    @Test
    public void nonFiniteTripBudget_isInvalid() {
        TripEntity bad = new TripEntity(TRIP_ID, null, "T", null, null, "PHP", Double.NaN);
        assertInvalid(TripSnapshotMapper.map(bad, items(), TripDocTestFactory.fullDoc(),
                details()));
    }

    @Test
    public void nonFiniteItemDetailCost_isInvalid() {
        Map<String, ItemDetails> bad = details();
        bad.put("item-a", new ItemDetails(Double.POSITIVE_INFINITY, "JPY", "FOOD", false));
        assertInvalid(TripSnapshotMapper.map(trip(), items(), TripDocTestFactory.fullDoc(), bad));
    }

    @Test
    public void nulCharacterInAnyString_isInvalid() {
        assertInvalid(mapDoc(TripDocTestFactory.withJournalNote("a\u0000b")));
        assertInvalid(mapDoc(TripDocTestFactory.withMember("\u0000")));
        assertInvalid(mapDoc(TripDocTestFactory.withLimitKey("FO\u0000OD")));

        TripEntity badName = new TripEntity(TRIP_ID, null, "Bad\u0000Name", null, null, null, null);
        assertInvalid(TripSnapshotMapper.map(badName, items(), TripDocTestFactory.fullDoc(),
                details()));

        List<ItineraryItemEntity> badItems = Arrays.asList(new ItineraryItemEntity("item-a",
                TRIP_ID, null, "x\u0000", 1, "09:00", null, false, null, null, 0));
        assertInvalid(TripSnapshotMapper.map(trip(), badItems, TripDocTestFactory.fullDoc(),
                details()));

        Map<String, ItemDetails> badDetails = details();
        badDetails.put("item-a", new ItemDetails(1, "J\u0000", "FOOD", false));
        assertInvalid(TripSnapshotMapper.map(trip(), items(), TripDocTestFactory.fullDoc(),
                badDetails));
    }

    @Test
    public void escapedBackslashUBackslash0000Text_isNotMistakenForNul() {
        // The literal text "\\u0000" (backslash, u, 0000) is a legal string.
        TripSnapshot snapshot = mapDoc(TripDocTestFactory.withJournalNote("\\u0000"));
        assertEquals(TripSnapshot.Status.OK, snapshot.getStatus());
    }
}
