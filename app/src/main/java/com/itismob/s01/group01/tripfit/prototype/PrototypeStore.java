package com.itismob.s01.group01.tripfit.prototype;

import android.content.Context;

import androidx.annotation.Nullable;

import com.itismob.s01.group01.tripfit.backup.BackupLog;
import com.itismob.s01.group01.tripfit.backup.TripChangeListener;
import com.itismob.s01.group01.tripfit.data.CurrencyRates;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Persistent state for the prototype's not-yet-Room-backed features (expenses, budget setup, trip
 * meta, per-leg modes and buffers, journal, per-trip votes and members, weather, calendar sync,
 * per-item details). One JSON document per trip id plus one global document, kept in a
 * {@link KeyValueStorage} (SharedPreferences file {@code trippings_store_v2} in the app).
 *
 * <p>Call {@link #init(Context)} once from {@code Application.onCreate}. Without it {@link #get()}
 * falls back to non-persistent in-memory storage. Every public method is synchronized, so it is
 * safe from the main thread and from callbacks; writes use SharedPreferences {@code apply()}.
 * Collections returned are unmodifiable copies.
 */
public final class PrototypeStore {

    /** Vote scope used by the legacy trip-less vote methods. */
    public static final String DEFAULT_VOTE_SCOPE = "default";

    private static final String DEFAULT_CITY = "Tokyo";
    private static final String DEFAULT_HOME_CURRENCY = "PHP";
    private static final String SELF_MEMBER = "You";
    private static final String SAMPLE_MEMBER = "Alex (sample)";
    private static final int DEFAULT_BUFFER_MIN = 15;
    private static final int DEFAULT_TRIP_DAYS = 2;
    private static final double BASE_BUDGET_PHP = 15000;
    private static final String SEED_JOURNAL_ID = "seed-journal-1";

    private static volatile PrototypeStore instance;

    private final DocumentStore docs;
    private final boolean persistent;
    private final LongSupplier clock;

    private PrototypeStore(KeyValueStorage storage, boolean persistent, LongSupplier clock) {
        this.docs = new DocumentStore(storage);
        this.persistent = persistent;
        this.clock = clock;
    }

    /** Test seam: a store over the given storage; a second one over the same storage reloads. */
    static PrototypeStore forStorage(KeyValueStorage storage) {
        return forStorage(storage, System::currentTimeMillis);
    }

    /** Test seam with a controllable clock for the live forecast's fetch times. */
    static PrototypeStore forStorage(KeyValueStorage storage, LongSupplier clock) {
        return new PrototypeStore(storage, false, clock);
    }

    /**
     * Switches the app to persistent storage. Call before anything else uses the store. A no-op
     * when a persistent store already exists, so cached data is never discarded.
     */
    public static synchronized void init(Context context) {
        if (instance != null && instance.persistent) {
            return;
        }
        instance = new PrototypeStore(new PrefsKeyValueStorage(context), true, System::currentTimeMillis);
    }

    /** Test seam: drops the shared instance so the next {@link #get()} starts empty. */
    @androidx.annotation.VisibleForTesting
    public static synchronized void resetForTesting() {
        instance = null;
    }

    public static PrototypeStore get() {
        PrototypeStore current = instance;
        if (current == null) {
            synchronized (PrototypeStore.class) {
                if (instance == null) {
                    instance = new PrototypeStore(new InMemoryKeyValueStorage(), false, System::currentTimeMillis);
                }
                current = instance;
            }
        }
        return current;
    }

    /** Told after each user-driven trip change is saved; null removes it. See {@link TripChangeListener}. */
    public void setChangeListener(@Nullable TripChangeListener listener) {
        docs.setChangeListener(listener);
    }

    /** Where a failing change listener is reported (class name only). Null silences it. */
    public void setBackupLog(@Nullable BackupLog log) {
        docs.setBackupLog(log);
    }

    // ---- settings ----

    public synchronized String getDefaultHomeCurrency() {
        String code = docs.global().homeCurrency;
        return code != null ? code : DEFAULT_HOME_CURRENCY;
    }

    public synchronized void setDefaultHomeCurrency(String code) {
        docs.global().homeCurrency = code;
        docs.saveGlobal();
    }

    public synchronized int getBufferMin() {
        Integer minutes = docs.global().bufferMin;
        return minutes != null ? minutes : DEFAULT_BUFFER_MIN;
    }

    public synchronized void setBufferMin(int minutes) {
        docs.global().bufferMin = minutes;
        docs.saveGlobal();
    }

    // ---- trip meta, sample flag, members, weather ----

    public synchronized TripMeta meta(String tripId) {
        TripDoc.MetaRec rec = docs.trip(tripId).meta;
        if (rec == null) {
            return new TripMeta(DEFAULT_CITY, "", DEFAULT_TRIP_DAYS, getDefaultHomeCurrency());
        }
        return TripDocMapper.fromRec(rec, DEFAULT_CITY, DEFAULT_TRIP_DAYS, getDefaultHomeCurrency());
    }

    /** True once trip details were saved for this trip (as opposed to the defaults of {@link #meta}). */
    public synchronized boolean hasMeta(String tripId) {
        return hasDetails(docs.trip(tripId));
    }

    private static boolean hasDetails(TripDoc doc) {
        return doc.meta != null && doc.meta.hasDetails();
    }

    public synchronized void setMeta(String tripId, TripMeta meta) {
        TripDoc doc = docs.trip(tripId);
        boolean archived = doc.meta != null && doc.meta.archived; // editing details keeps the flag
        doc.meta = TripDocMapper.toRec(meta);
        doc.meta.archived = archived;
        docs.saveTrip(tripId);
    }

    /** True when the trip is archived. The sample trip is never archived, whatever a stored flag says. */
    public synchronized boolean isArchived(String tripId) {
        if (isBlank(tripId) || isSample(tripId)) {
            return false;
        }
        TripDoc.MetaRec rec = docs.trip(tripId).meta;
        return rec != null && rec.archived;
    }

    /**
     * Archives or restores a trip. This only flips a flag in the trip's meta: nothing is deleted,
     * and, being a normal user write, it reaches the backup. Returns true when the flag changed;
     * false for a blank id, the sample trip (which cannot be archived) or a flag already in place.
     */
    public synchronized boolean setArchived(String tripId, boolean archived) {
        if (isBlank(tripId) || isSample(tripId)) {
            return false;
        }
        TripDoc doc = docs.trip(tripId);
        if ((doc.meta != null && doc.meta.archived) == archived) {
            return false;
        }
        if (doc.meta == null) {
            doc.meta = new TripDoc.MetaRec();
        }
        doc.meta.archived = archived;
        docs.saveTrip(tripId);
        return true;
    }

    private static boolean isBlank(String text) {
        return text == null || text.trim().isEmpty();
    }

    /** True for the seeded demo trip or any trip flagged with {@link #setSample}. */
    public synchronized boolean isSample(String tripId) {
        return SampleTripSeed.SEED_TRIP_ID.equals(tripId) || docs.trip(tripId).sample;
    }

    public synchronized void setSample(String tripId, boolean sample) {
        docs.trip(tripId).sample = sample;
        docs.saveTripQuiet(tripId);
    }

    /** Member names; a new trip has just "You", the sample trip also has "Alex (sample)". */
    public synchronized List<String> members(String tripId) {
        List<String> saved = docs.trip(tripId).members;
        if (saved != null) {
            return Collections.unmodifiableList(normalizedMembers(saved));
        }
        return isSample(tripId)
                ? Collections.unmodifiableList(Arrays.asList(SELF_MEMBER, SAMPLE_MEMBER))
                : Collections.singletonList(SELF_MEMBER);
    }

    public synchronized void setMembers(String tripId, List<String> names) {
        docs.trip(tripId).members = normalizedMembers(names);
        docs.saveTrip(tripId);
    }

    public synchronized boolean addCompanion(String tripId, String name) {
        String cleaned = name.trim();
        List<String> names = new ArrayList<>(members(tripId));
        if (cleaned.isEmpty() || names.stream().anyMatch(cleaned::equalsIgnoreCase)) {
            return false;
        }
        names.add(cleaned);
        setMembers(tripId, names);
        return true;
    }

    public synchronized boolean removeCompanion(String tripId, String name) {
        String cleaned = name.trim();
        List<String> names = new ArrayList<>(members(tripId));
        if (SELF_MEMBER.equalsIgnoreCase(cleaned) || !names.removeIf(cleaned::equalsIgnoreCase)) {
            return false;
        }
        setMembers(tripId, names);
        return true;
    }

    private static List<String> normalizedMembers(List<String> names) {
        List<String> normalized = new ArrayList<>();
        normalized.add(SELF_MEMBER);
        for (String name : names) {
            if (name != null) {
                String cleaned = name.trim();
                if (!cleaned.isEmpty() && normalized.stream().noneMatch(cleaned::equalsIgnoreCase)) {
                    normalized.add(cleaned);
                }
            }
        }
        return normalized;
    }

    /** Per-day weather labels; empty when none were set. */
    public synchronized List<String> weather(String tripId) {
        return Collections.unmodifiableList(new ArrayList<>(docs.trip(tripId).weather));
    }

    /** Source of each stored per-day label (see {@link WeatherSource}); same length as {@link #weather}. */
    public synchronized List<String> weatherSource(String tripId) {
        TripDoc doc = docs.trip(tripId);
        return WeatherSource.effective(doc.weather, doc.weatherSource);
    }

    /**
     * When each stored day was last fetched live, in epoch millis; same length as {@link #weather}.
     * {@link WeatherSource#UNKNOWN_TIME} for days that are not live or predate fetch times.
     */
    public synchronized List<Long> weatherFetchedAt(String tripId) {
        TripDoc doc = docs.trip(tripId);
        return alignedFetchTimes(doc.weatherFetchedAt, doc.weather.size());
    }

    private static List<Long> alignedFetchTimes(List<Long> stored, int count) {
        List<Long> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Long time = stored != null && i < stored.size() ? stored.get(i) : null;
            result.add(time == null ? WeatherSource.UNKNOWN_TIME : time);
        }
        return result;
    }

    /**
     * Merges live labels (0-based day index) in without touching manual picks and stamps every live
     * day with the fetch time. True if a label or source changed (a pure refresh returns false).
     */
    public synchronized boolean applyLiveForecast(String tripId,
                                                  Map<Integer, WeatherPlanning.Condition> live) {
        TripDoc doc = docs.trip(tripId);
        WeatherMerge.Merged merged = WeatherMerge.merge(doc.weather, doc.weatherSource, live);
        List<Long> times = alignedFetchTimes(doc.weatherFetchedAt, merged.labels().size());
        long now = clock.getAsLong();
        boolean refreshed = false;
        for (Integer index : live.keySet()) {
            if (index >= 0 && WeatherSource.LIVE.equals(merged.sources().get(index))) {
                times.set(index, now);
                refreshed = true;
            }
        }
        if (!merged.changed() && !refreshed) {
            return false;
        }
        saveWeather(tripId, merged.labels(), merged.sources(), times, false);
        return merged.changed();
    }

    /** Replaces the labels only; their sources are then inferred as for a document saved before sources existed. */
    public synchronized void setWeather(String tripId, List<String> perDay) {
        saveWeather(tripId, perDay, Collections.emptyList(), Collections.emptyList(), true);
    }

    /** Records the user's own pick for a 1-based day; earlier days that had no label stay sample. */
    public synchronized void setForecastCondition(String tripId, int day,
                                                   WeatherPlanning.Condition condition) {
        if (day < 1) {
            throw new IllegalArgumentException("Forecast day must be positive");
        }
        List<String> forecast = new ArrayList<>(weather(tripId));
        List<String> sources = new ArrayList<>(weatherSource(tripId));
        List<Long> times = new ArrayList<>(weatherFetchedAt(tripId));
        while (forecast.size() < day) {
            forecast.add(WeatherPlanning.conditionAt(forecast, forecast.size() + 1).storedLabel);
            sources.add(WeatherSource.SAMPLE);
            times.add(WeatherSource.UNKNOWN_TIME);
        }
        forecast.set(day - 1, condition.storedLabel);
        sources.set(day - 1, WeatherSource.MANUAL);
        times.set(day - 1, WeatherSource.UNKNOWN_TIME);
        saveWeather(tripId, forecast, sources, times, true);
    }

    /** {@code userChange} false for the automatic live refresh, which must not trigger a backup. */
    private void saveWeather(String tripId, List<String> labels, List<String> sources,
                             List<Long> fetchedAt, boolean userChange) {
        TripDoc doc = docs.trip(tripId);
        doc.weather = new ArrayList<>(labels);
        doc.weatherSource = new ArrayList<>(sources);
        doc.weatherFetchedAt = new ArrayList<>(fetchedAt);
        if (userChange) {
            docs.saveTrip(tripId);
        } else {
            docs.saveTripQuiet(tripId);
        }
    }

    // ---- budget & expenses ----

    public synchronized BudgetSettings budget(String tripId) {
        TripDoc.BudgetRec rec = docs.trip(tripId).budget;
        BudgetSettings saved = rec == null ? null : TripDocMapper.fromRec(rec);
        TripMeta meta = meta(tripId);
        if (saved != null) {
            return hasDetails(docs.trip(tripId)) ? withTripCurrencies(saved, meta) : saved;
        }
        return defaultBudget(meta.getHomeCurrency(), MockData.currencyFor(meta.getCity()));
    }

    /** Saves the budget; the trip's meta stays the single source of the home currency. */
    public synchronized void setBudget(String tripId, BudgetSettings settings) {
        TripDoc doc = docs.trip(tripId);
        doc.budget = TripDocMapper.toRec(settings);
        if (hasDetails(doc)) {
            doc.meta.homeCurrency = settings.getHomeCurrency();
        }
        docs.saveTrip(tripId);
    }

    /** Home currency from the trip's meta, local currency from its city. */
    private static BudgetSettings withTripCurrencies(BudgetSettings saved, TripMeta meta) {
        return new BudgetSettings(meta.getHomeCurrency(), MockData.currencyFor(meta.getCity()),
                saved.getAmount(), saved.isPerDay(), saved.getCategoryLimits());
    }

    /** Expenses newest-first, re-converted to the trip's current home currency. */
    public synchronized List<Expense> expenses(String tripId) {
        List<TripDoc.ExpenseRec> recs = seededExpenses(tripId);
        String home = budget(tripId).getHomeCurrency();
        List<Expense> converted = new ArrayList<>();
        for (TripDoc.ExpenseRec rec : recs) {
            converted.add(toExpense(rec, home));
        }
        return Collections.unmodifiableList(converted);
    }

    /** Logs an expense in the currency it was paid in, keeping that currency and converting to home. */
    public synchronized Expense addExpense(String tripId, String title, Category category,
                                           double amountLocal, String localCurrency) {
        String home = budget(tripId).getHomeCurrency();
        Expense expense = new Expense(title, category, amountLocal, localCurrency,
                CurrencyRates.convert(amountLocal, localCurrency, home));
        seededExpenses(tripId).add(0, TripDocMapper.toRec(expense));
        docs.saveTrip(tripId);
        return expense;
    }

    /** Deletes one expense by id; false when this trip has no such expense. */
    public synchronized boolean removeExpense(String tripId, String expenseId) {
        List<TripDoc.ExpenseRec> recs = seededExpenses(tripId);
        for (int i = 0; i < recs.size(); i++) {
            if (expenseId != null && expenseId.equals(recs.get(i).id)) {
                recs.remove(i);
                docs.saveTrip(tripId);
                return true;
            }
        }
        return false;
    }

    private static Expense toExpense(TripDoc.ExpenseRec rec, String home) {
        return new Expense(rec.id != null ? rec.id : UUID.randomUUID().toString(), rec.title,
                TripDocMapper.parseCategory(rec.category), rec.amountLocal, rec.localCurrency,
                CurrencyRates.convert(rec.amountLocal, rec.localCurrency, home));
    }

    /** The trip's live expense records, seeding (and saving) the sample trip on first access. */
    private List<TripDoc.ExpenseRec> seededExpenses(String tripId) {
        TripDoc doc = docs.trip(tripId);
        if (doc.expenses == null) {
            doc.expenses = new ArrayList<>();
            if (SampleTripSeed.SEED_TRIP_ID.equals(tripId)) {
                String home = budget(tripId).getHomeCurrency();
                doc.expenses.add(seedExpense("Suica top-up", Category.TRANSPORT, 2000, home));
                doc.expenses.add(seedExpense("teamLab Planets tickets", Category.ACTIVITIES, 3800, home));
                doc.expenses.add(seedExpense("Sushi lunch", Category.FOOD, 8500, home));
                doc.expenses.add(seedExpense("Ramen dinner", Category.FOOD, 3000, home));
            }
            docs.saveTripQuiet(tripId); // lazy seed, not a user change
        }
        return doc.expenses;
    }

    private static TripDoc.ExpenseRec seedExpense(String title, Category category, double jpy,
                                                  String home) {
        return TripDocMapper.toRec(new Expense(title, category, jpy, "JPY",
                CurrencyRates.convert(jpy, "JPY", home)));
    }

    /** Default budget: a round amount in the home currency with the 30/40/20/10 category split. */
    private BudgetSettings defaultBudget(String home, String local) {
        double amount = scale(BASE_BUDGET_PHP, home);
        return new BudgetSettings(home, local, amount, false, BudgetMath.defaultLimits(amount));
    }

    /** Converts a PHP-denominated demo figure into {@code home}, rounded to the nearest 100. */
    private static double scale(double php, String home) {
        double converted = CurrencyRates.convert(php, "PHP", home);
        return Math.max(100, Math.round(converted / 100.0) * 100.0);
    }

    // ---- per-item details ----

    /** Cost, currency, category and outdoor flag for an itinerary item, or null if never set. */
    @Nullable
    public synchronized ItemDetails itemDetails(String itemId) {
        return docs.global().itemDetails.get(itemId);
    }

    /**
     * Deep, independent copy of a trip's persisted document for background readers (backup), or
     * null for an unknown id (an unknown id never creates a document). For a known id this is a
     * normal read: the document joins the read cache and a repair on read (backfilled ids) is saved
     * quietly, without telling the change listener.
     */
    @Nullable
    public synchronized TripDoc tripDocCopy(String tripId) {
        return docs.copyTrip(tripId);
    }

    /** Independent copies of the details for the given item ids; ids with none are omitted. */
    public synchronized Map<String, ItemDetails> itemDetailsFor(Collection<String> itemIds) {
        return docs.copyItemDetails(itemIds);
    }

    public synchronized void setItemDetails(String itemId, ItemDetails details) {
        docs.global().itemDetails.put(itemId, details);
        docs.saveGlobal();
        docs.notifyItemDetailsChanged(itemId);
    }

    /** Stores details without telling the change listener: a first-run seed is not a user change. */
    public synchronized void putItemDetailsQuietly(Map<String, ItemDetails> details) {
        docs.global().itemDetails.putAll(details);
        docs.saveGlobal();
    }

    /**
     * First half of the sample-trip reset, silent (no change listener): the trip's document becomes
     * a fresh one holding only the seed details. Other trips' documents are not touched. Lazily
     * seeded parts (expenses, journal) reappear on first read, as on a first run.
     */
    public synchronized void resetSampleDocQuietly(String tripId, TripMeta seedMeta) {
        TripDoc fresh = new TripDoc();
        fresh.meta = TripDocMapper.toRec(seedMeta);
        fresh.sample = true;
        docs.replaceTripQuiet(tripId, fresh);
    }

    /**
     * Second half of the sample-trip reset, silent: the replaced stops' item details are dropped
     * and the fresh stops' details added. Other trips' details are not touched.
     */
    public synchronized void replaceItemDetailsQuietly(Collection<String> removedItemIds,
                                                       Map<String, ItemDetails> newDetails) {
        Map<String, ItemDetails> all = docs.global().itemDetails;
        all.keySet().removeAll(removedItemIds);
        all.putAll(newDetails);
        docs.saveGlobal();
    }

    public synchronized void removeItemDetails(String itemId) {
        if (docs.global().itemDetails.remove(itemId) != null) {
            docs.saveGlobal();
            docs.notifyItemDetailsChanged(itemId);
        }
    }

    // ---- journal ----

    /** Entries newest-first. */
    public synchronized List<JournalEntry> journal(String tripId) {
        List<JournalEntry> entries = new ArrayList<>();
        for (TripDoc.JournalRec rec : seededJournal(tripId)) {
            if (SEED_JOURNAL_ID.equals(rec.id) && rec.photoUri == null && rec.hasPhoto) {
                // Earlier installs shipped a sample note with a photo marker but no document.
                entries.add(new JournalEntry(rec.id, rec.day, rec.stopName, rec.stopId, rec.note, null));
            } else {
                entries.add(TripDocMapper.fromRec(rec));
            }
        }
        return Collections.unmodifiableList(entries);
    }

    public synchronized void addJournalEntry(String tripId, JournalEntry entry) {
        seededJournal(tripId).add(0, TripDocMapper.toRec(entry));
        docs.saveTrip(tripId);
    }

    public synchronized boolean updateJournalEntry(String tripId, JournalEntry entry) {
        List<TripDoc.JournalRec> entries = seededJournal(tripId);
        for (int i = 0; i < entries.size(); i++) {
            if (entry.getId().equals(entries.get(i).id)) {
                entries.set(i, TripDocMapper.toRec(entry));
                docs.saveTrip(tripId);
                return true;
            }
        }
        return false;
    }

    public synchronized boolean removeJournalEntry(String tripId, String id) {
        if (!seededJournal(tripId).removeIf(entry -> id.equals(entry.id))) {
            return false;
        }
        docs.saveTrip(tripId);
        return true;
    }

    private List<TripDoc.JournalRec> seededJournal(String tripId) {
        TripDoc doc = docs.trip(tripId);
        if (doc.journal == null) {
            doc.journal = new ArrayList<>();
            if (SampleTripSeed.SEED_TRIP_ID.equals(tripId)) {
                doc.journal.add(TripDocMapper.toRec(new JournalEntry(SEED_JOURNAL_ID, 1,
                        "Senso-ji Temple", null,
                        "Got there early — no crowds. Drew an omikuji fortune: small blessing.",
                        false, null)));
            }
            docs.saveTripQuiet(tripId); // lazy seed, not a user change
        }
        return doc.journal;
    }

    // ---- group votes (per trip) ----

    /** Local preview, with only the user's own vote. */
    public synchronized int voteCount(String tripId, String destination) {
        return hasVoted(tripId, destination) ? 1 : 0;
    }

    public synchronized boolean hasVoted(String tripId, String destination) {
        return docs.trip(tripId).votes.contains(destination);
    }

    public synchronized void toggleVote(String tripId, String destination) {
        List<String> votes = docs.trip(tripId).votes;
        if (!votes.remove(destination)) {
            votes.add(destination);
        }
        docs.saveTrip(tripId);
    }

    /** Legacy trip-less form; scoped to {@link #DEFAULT_VOTE_SCOPE}. */
    public int voteCount(String destination) {
        return voteCount(DEFAULT_VOTE_SCOPE, destination);
    }

    /** Legacy trip-less form; scoped to {@link #DEFAULT_VOTE_SCOPE}. */
    public boolean hasVoted(String destination) {
        return hasVoted(DEFAULT_VOTE_SCOPE, destination);
    }

    /** Legacy trip-less form; scoped to {@link #DEFAULT_VOTE_SCOPE}. */
    public void toggleVote(String destination) {
        toggleVote(DEFAULT_VOTE_SCOPE, destination);
    }

    // ---- calendar sync ----

    public synchronized boolean isSynced(String tripId) {
        return docs.trip(tripId).synced;
    }

    public synchronized void markSynced(String tripId) {
        docs.trip(tripId).synced = true;
        docs.saveTripQuiet(tripId); // calendar-sync state is stripped from backups: not a backup change
    }
}
