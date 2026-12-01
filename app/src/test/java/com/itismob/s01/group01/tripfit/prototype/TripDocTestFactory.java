package com.itismob.s01.group01.tripfit.prototype;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Test-only builder for {@link TripDoc}, whose members are package-private. */
public final class TripDocTestFactory {

    private TripDocTestFactory() { }

    public static TripDoc fullDoc() {
        TripDoc doc = new TripDoc();
        TripDoc.MetaRec meta = new TripDoc.MetaRec();
        meta.city = "Tokyo";
        meta.dates = "Dec 1-3";
        meta.startDate = "2026-12-01";
        meta.days = 3;
        meta.homeCurrency = "PHP";
        doc.meta = meta;

        TripDoc.BudgetRec budget = new TripDoc.BudgetRec();
        budget.homeCurrency = "PHP";
        budget.localCurrency = "JPY";
        budget.amount = 15000.5;
        budget.perDay = true;
        budget.limits = new LinkedHashMap<>();
        budget.limits.put("FOOD", 4500.0);
        budget.limits.put("ACTIVITY", 6000.0);
        budget.limits.put("TRANSPORT", 3000.0);
        doc.budget = budget;

        TripDoc.ExpenseRec expense = new TripDoc.ExpenseRec();
        expense.id = "exp-1";
        expense.title = "Ramen";
        expense.category = "FOOD";
        expense.localCurrency = "JPY";
        expense.amountLocal = 980.0;
        doc.expenses = new ArrayList<>(Arrays.asList(expense));

        doc.journal = new ArrayList<>(Arrays.asList(journal("j-1", "content://media/picker/1/photo")));
        doc.members = new ArrayList<>(Arrays.asList("Ana", "Ben"));
        doc.votes = new ArrayList<>(Arrays.asList("item-a"));
        doc.weather = new ArrayList<>(Arrays.asList("Sunny", "Rain", "Cloudy"));
        doc.weatherSource = new ArrayList<>(Arrays.asList("api", "api", "estimate"));
        doc.weatherFetchedAt = new ArrayList<>(Arrays.asList(1L, 2L, 3L));
        // Local-only flags: set so tests can prove they never reach a backup.
        doc.synced = true;
        doc.sample = true;
        return doc;
    }

    public static TripDoc.JournalRec journal(String id, String photoUri) {
        TripDoc.JournalRec rec = new TripDoc.JournalRec();
        rec.id = id;
        rec.day = 1;
        rec.stopName = "Senso-ji";
        rec.stopId = "item-a";
        rec.note = "Lovely morning";
        rec.hasPhoto = photoUri != null;
        rec.photoUri = photoUri;
        return rec;
    }

    public static TripDoc emptyDoc() {
        return new TripDoc();
    }

    public static TripDoc docWithManyJournalEntries(int count) {
        List<TripDoc.JournalRec> entries = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            TripDoc.JournalRec rec = journal("j-" + i, "content://media/picker/0/" + i);
            rec.note = "Note number " + i + " with some descriptive text about the day.";
            entries.add(rec);
        }
        TripDoc doc = fullDoc();
        doc.journal = entries;
        return doc;
    }

    public static TripDoc docWithHugeNote(int chars, char fill) {
        TripDoc.JournalRec rec = journal("big", null);
        StringBuilder note = new StringBuilder();
        for (int i = 0; i < chars; i++) {
            note.append(fill);
        }
        rec.note = note.toString();
        TripDoc doc = fullDoc();
        doc.journal = new ArrayList<>(Arrays.asList(rec));
        return doc;
    }

    /** Same limits, inserted in the opposite order, to prove serialization order is canonical. */
    public static void reverseLimitInsertionOrder(TripDoc doc) {
        Map<String, Double> reversed = new LinkedHashMap<>();
        reversed.put("TRANSPORT", 3000.0);
        reversed.put("ACTIVITY", 6000.0);
        reversed.put("FOOD", 4500.0);
        doc.budget.limits = reversed;
    }

    /** Many minimal expenses: lots of ':' and ',' separators per byte. */
    public static TripDoc docWithTinyExpenses(int count) {
        List<TripDoc.ExpenseRec> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            TripDoc.ExpenseRec rec = new TripDoc.ExpenseRec();
            rec.id = "e";
            rec.title = "t";
            rec.category = "F";
            rec.localCurrency = "J";
            list.add(rec);
        }
        TripDoc doc = fullDoc();
        doc.expenses = list;
        return doc;
    }

    public static TripDoc withBudgetAmount(double amount) {
        TripDoc doc = fullDoc();
        doc.budget.amount = amount;
        return doc;
    }

    public static TripDoc withExpenseAmount(double amount) {
        TripDoc doc = fullDoc();
        doc.expenses.get(0).amountLocal = amount;
        return doc;
    }

    public static TripDoc withJournalNote(String note) {
        TripDoc doc = fullDoc();
        doc.journal.get(0).note = note;
        return doc;
    }

    public static TripDoc withMember(String name) {
        TripDoc doc = fullDoc();
        doc.members.set(0, name);
        return doc;
    }

    public static TripDoc withLimitKey(String key) {
        TripDoc doc = fullDoc();
        doc.budget.limits.put(key, 1.0);
        return doc;
    }

    public static List<String> limitKeys(TripDoc doc) {
        return new ArrayList<>(doc.budget.limits.keySet());
    }
}
