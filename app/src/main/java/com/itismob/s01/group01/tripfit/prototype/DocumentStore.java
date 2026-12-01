package com.itismob.s01.group01.tripfit.prototype;

import com.google.gson.Gson;
import com.itismob.s01.group01.tripfit.backup.BackupLog;
import com.itismob.s01.group01.tripfit.backup.TripChangeListener;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Loads and saves the JSON documents over a {@link KeyValueStorage}, with a read cache. A missing,
 * corrupt or wrong-shaped document yields a fresh empty one and never throws; each trip is its own
 * document, so one bad trip cannot affect another. Callers synchronise externally.
 */
final class DocumentStore {

    private static final String TAG = "DocumentStore";
    private static final String TRIP_PREFIX = "trip.";
    private static final String GLOBAL_KEY = "global";
    private static final String CORRUPT_SUFFIX = ".corrupt";

    private final KeyValueStorage storage;
    private final Gson gson = new Gson();
    private final Map<String, TripDoc> trips = new HashMap<>();
    private GlobalDoc global;
    private volatile TripChangeListener listener;
    private volatile BackupLog log = BackupLog.NONE;

    DocumentStore(KeyValueStorage storage) {
        this.storage = storage;
    }

    void setChangeListener(TripChangeListener listener) {
        this.listener = listener;
    }

    void setBackupLog(BackupLog log) {
        this.log = log == null ? BackupLog.NONE : log;
    }

    TripDoc trip(String tripId) {
        TripDoc doc = trips.get(tripId);
        if (doc == null) {
            doc = read(TRIP_PREFIX + tripId, TripDoc.class);
            if (doc == null) {
                doc = new TripDoc();
            }
            trips.put(tripId, doc);
            if (normalise(doc)) {
                saveTripQuiet(tripId); // a repair on read, not a user change
            }
        }
        return doc;
    }

    /**
     * Deep copy of a known trip's document, or null when neither the cache nor storage has it.
     * Unlike {@link #trip}, never creates or caches an empty document for an unknown id. For a
     * known id it loads the document like any read: it joins the read cache, and a repair on read
     * (backfilled ids) is saved quietly, without telling the change listener.
     */
    TripDoc copyTrip(String tripId) {
        if (tripId == null) {
            return null;
        }
        if (!trips.containsKey(tripId)) {
            String raw = storage.getString(TRIP_PREFIX + tripId);
            if (raw == null || raw.isEmpty()) {
                return null;
            }
        }
        return gson.fromJson(gson.toJson(trip(tripId)), TripDoc.class);
    }

    /** Independent copy of the given item details; absent ids are omitted. */
    Map<String, ItemDetails> copyItemDetails(Collection<String> itemIds) {
        Map<String, ItemDetails> copy = new HashMap<>();
        if (itemIds == null) {
            return copy;
        }
        Map<String, ItemDetails> all = global().itemDetails;
        for (String id : itemIds) {
            ItemDetails details = all.get(id);
            if (details != null) {
                copy.put(id, gson.fromJson(gson.toJson(details), ItemDetails.class));
            }
        }
        return copy;
    }

    GlobalDoc global() {
        if (global == null) {
            global = read(GLOBAL_KEY, GlobalDoc.class);
            if (global == null) {
                global = new GlobalDoc();
            }
            normalise(global);
        }
        return global;
    }

    /** Saves a user-driven change and tells the change listener. */
    void saveTrip(String tripId) {
        saveTripQuiet(tripId);
        TripChangeListener current = listener;
        if (current != null) {
            try {
                current.onTripChanged(tripId);
            } catch (RuntimeException e) {
                // the write is already durable; a listener fault must never fail or undo it
                log.warn(TAG, e);
            }
        }
    }

    /** Saves without telling the listener: lazy seeds, repairs on read, sample flag, automatic refresh. */
    void saveTripQuiet(String tripId) {
        storage.putString(TRIP_PREFIX + tripId, gson.toJson(trip(tripId)));
    }

    /** Replaces a trip's document wholesale and saves it, without telling the change listener. */
    void replaceTripQuiet(String tripId, TripDoc doc) {
        trips.put(tripId, doc);
        saveTripQuiet(tripId);
    }

    /** Tells the change listener that an item's details were saved (see {@link #saveGlobal()}). */
    void notifyItemDetailsChanged(String itemId) {
        TripChangeListener current = listener;
        if (current != null) {
            try {
                current.onItemDetailsChanged(itemId);
            } catch (RuntimeException e) {
                log.warn(TAG, e); // see saveTrip
            }
        }
    }

    void saveGlobal() {
        storage.putString(GLOBAL_KEY, gson.toJson(global()));
    }

    private <T> T read(String key, Class<T> type) {
        String json = storage.getString(key);
        if (json == null || json.isEmpty()) {
            return null;
        }
        T parsed;
        try {
            parsed = gson.fromJson(json, type);
        } catch (RuntimeException e) {
            parsed = null;
        }
        if (parsed == null) {
            quarantine(key, json);
        }
        return parsed;
    }

    /** Keeps the raw text of an unreadable document, never replacing an earlier quarantined copy. */
    private void quarantine(String key, String raw) {
        String copyKey = key + CORRUPT_SUFFIX;
        if (storage.getString(copyKey) == null) {
            storage.putString(copyKey, raw);
        }
    }

    /** Drops null list elements and backfills missing ids. Returns true when ids were added. */
    private static boolean normalise(TripDoc doc) {
        if (doc.votes == null) {
            doc.votes = new ArrayList<>();
        }
        if (doc.weather == null) {
            doc.weather = new ArrayList<>();
        }
        if (doc.weatherSource == null) {
            doc.weatherSource = new ArrayList<>();
        }
        stripNulls(doc.votes);
        stripNulls(doc.weather);
        // nulls become sample ('') rather than shifting later days' sources
        replaceNulls(doc.weatherSource);
        stripNulls(doc.members);
        stripNulls(doc.expenses);
        stripNulls(doc.journal);
        boolean changed = false;
        if (doc.expenses != null) {
            for (TripDoc.ExpenseRec rec : doc.expenses) {
                if (rec.id == null) {
                    rec.id = UUID.randomUUID().toString();
                    changed = true;
                }
            }
        }
        if (doc.journal != null) {
            for (TripDoc.JournalRec rec : doc.journal) {
                if (rec.id == null) {
                    rec.id = UUID.randomUUID().toString();
                    changed = true;
                }
            }
        }
        return changed;
    }

    private static void replaceNulls(List<String> list) {
        list.replaceAll(source -> source == null ? WeatherSource.SAMPLE : source);
    }

    private static void stripNulls(List<?> list) {
        if (list != null) {
            list.removeAll(Collections.singleton(null));
        }
    }

    /** Gson leaves a map null when the JSON omits it or sets it to null. */
    private static void normalise(GlobalDoc doc) {
        if (doc.legModes == null) {
            doc.legModes = new HashMap<>();
        }
        if (doc.stopBuffers == null) {
            doc.stopBuffers = new HashMap<>();
        }
        if (doc.itemDetails == null) {
            doc.itemDetails = new HashMap<>();
        }
    }
}
