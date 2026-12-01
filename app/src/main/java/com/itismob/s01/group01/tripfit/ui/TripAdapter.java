package com.itismob.s01.group01.tripfit.ui;

import android.content.Context;
import android.content.res.Resources;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.TypefaceSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.itismob.s01.group01.tripfit.R;

import java.util.ArrayList;
import java.util.List;

/**
 * Renders the Home screen's trip list. The first trip renders as the hero ticket card (navy
 * band, perforation, barcode); the rest render as plainer stub cards. Tapping a card hands
 * back the tapped trip's id.
 */
public class TripAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private static final int VIEW_TYPE_HERO = 0;
    private static final int VIEW_TYPE_STUB = 1;

    /** Receives the id of the trip the user tapped. */
    public interface OnTripSelectedListener {
        void onTripSelected(String tripId);
    }

    /** Receives the id and name of the trip the user chose to archive from its card menu. */
    public interface OnTripArchiveListener {
        void onTripArchive(String tripId, String tripName);
    }

    private final List<HomeTripRow> trips = new ArrayList<>();
    private final OnTripSelectedListener listener;
    private final OnTripArchiveListener archiveListener;

    public TripAdapter(OnTripSelectedListener listener, OnTripArchiveListener archiveListener) {
        this.listener = listener;
        this.archiveListener = archiveListener;
    }

    public void submitTrips(List<HomeTripRow> newTrips) {
        trips.clear();
        trips.addAll(newTrips);
        notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) {
        return position == 0 ? VIEW_TYPE_HERO : VIEW_TYPE_STUB;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (viewType == VIEW_TYPE_HERO) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_trip_card_hero, parent, false);
            return new HeroViewHolder(view);
        }
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_trip_card_stub, parent, false);
        return new StubViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        HomeTripRow trip = trips.get(position);
        if (holder instanceof HeroViewHolder) {
            ((HeroViewHolder) holder).bind(trip, listener, archiveListener);
        } else {
            ((StubViewHolder) holder).bind(trip, listener, archiveListener);
        }
    }

    @Override
    public int getItemCount() {
        return trips.size();
    }

    static class HeroViewHolder extends RecyclerView.ViewHolder {
        private final TextView title;
        private final TextView counts;
        private final TextView status;
        private final BarcodeStripView barcode;
        private final TextView place;
        private final TextView details;
        private final View menu;

        HeroViewHolder(@NonNull View itemView) {
            super(itemView);
            place = itemView.findViewById(R.id.text_trip_place);
            details = itemView.findViewById(R.id.text_trip_details);
            title = itemView.findViewById(R.id.text_trip_title);
            counts = itemView.findViewById(R.id.text_trip_ticket_counts);
            status = itemView.findViewById(R.id.text_trip_status);
            barcode = itemView.findViewById(R.id.view_trip_barcode);
            menu = itemView.findViewById(R.id.button_trip_menu);
        }

        void bind(HomeTripRow trip, OnTripSelectedListener listener,
                  OnTripArchiveListener archiveListener) {
            title.setText(trip.getName());
            Context context = itemView.getContext();
            Resources res = context.getResources();
            counts.setText(context.getString(R.string.ticket_counts_joiner,
                    res.getQuantityString(R.plurals.ticket_days, trip.getDayCount(), trip.getDayCount()),
                    res.getQuantityString(R.plurals.ticket_stops, trip.getStopCount(), trip.getStopCount())));
            bindStatus(status, trip);
            place.setText(placeLine(context, trip));
            details.setText(detailsLine(context, trip));
            details.setVisibility(details.length() == 0 ? View.GONE : View.VISIBLE);
            barcode.setSeed(trip.getTripId());
            bindMenu(menu, trip, archiveListener);
            itemView.setOnClickListener(v -> listener.onTripSelected(trip.getTripId()));
        }
    }

    static class StubViewHolder extends RecyclerView.ViewHolder {
        private final TextView title;
        private final TextView status;
        private final TextView days;
        private final TextView stops;
        private final TextView place;
        private final TextView details;
        private final View menu;

        StubViewHolder(@NonNull View itemView) {
            super(itemView);
            place = itemView.findViewById(R.id.text_trip_place);
            details = itemView.findViewById(R.id.text_trip_details);
            title = itemView.findViewById(R.id.text_trip_title);
            status = itemView.findViewById(R.id.text_trip_status);
            days = itemView.findViewById(R.id.text_trip_days);
            stops = itemView.findViewById(R.id.text_trip_stops);
            menu = itemView.findViewById(R.id.button_trip_menu);
        }

        void bind(HomeTripRow trip, OnTripSelectedListener listener,
                  OnTripArchiveListener archiveListener) {
            title.setText(trip.getName());
            bindStatus(status, trip);
            Context context = itemView.getContext();
            Resources res = context.getResources();
            days.setText(res.getQuantityString(R.plurals.trip_days_count,
                    trip.getDayCount(), trip.getDayCount()));
            stops.setText(res.getQuantityString(R.plurals.trip_stops_count,
                    trip.getStopCount(), trip.getStopCount()));
            place.setText(placeLine(context, trip));
            details.setText(detailsLine(context, trip));
            details.setVisibility(details.length() == 0 ? View.GONE : View.VISIBLE);
            bindMenu(menu, trip, archiveListener);
            itemView.setOnClickListener(v -> listener.onTripSelected(trip.getTripId()));
        }
    }

    /** The card's overflow button; the sample trip cannot be archived, so it gets no menu at all. */
    private static void bindMenu(View button, HomeTripRow trip, OnTripArchiveListener archiveListener) {
        if (trip.isSample()) {
            button.setVisibility(View.GONE);
            button.setOnClickListener(null);
            return;
        }
        button.setVisibility(View.VISIBLE);
        button.setContentDescription(
                button.getContext().getString(R.string.cd_trip_menu, trip.getName()));
        button.setOnClickListener(v -> {
            PopupMenu popup = new PopupMenu(v.getContext(), v);
            popup.inflate(R.menu.menu_trip_card);
            popup.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == R.id.action_archive_trip) {
                    archiveListener.onTripArchive(trip.getTripId(), trip.getName());
                    return true;
                }
                return false;
            });
            popup.show();
        });
    }

    /** "Tokyo · Sample trip" or just the city; the city is prose, so it stays Roboto. */
    private static String placeLine(Context context, HomeTripRow trip) {
        if (trip.isSample()) {
            return TextUtils.isEmpty(trip.getCity())
                    ? context.getString(R.string.home_card_sample_only)
                    : context.getString(R.string.home_card_city_sample, trip.getCity());
        }
        return trip.getCity();
    }

    /** "Starts 2026-12-01 · Budget ₱15,000.00" with the date and amount set in monospace. */
    private static CharSequence detailsLine(Context context, HomeTripRow trip) {
        boolean hasStart = !TextUtils.isEmpty(trip.getStartDateIso());
        boolean hasBudget = !TextUtils.isEmpty(trip.getBudgetLabel());
        if (!hasStart && !hasBudget) {
            return "";
        }
        String start = trip.getStartDateIso();
        String budget = trip.getBudgetLabel();
        String line = hasStart && hasBudget
                ? context.getString(R.string.home_card_details, start, budget)
                : context.getString(R.string.home_card_budget_only, budget);
        SpannableString spanned = new SpannableString(line);
        monospace(spanned, line, hasStart ? start : "");
        monospace(spanned, line, hasBudget ? budget : "");
        return spanned;
    }

    private static void monospace(SpannableString text, String line, String value) {
        int at = value.isEmpty() ? -1 : line.indexOf(value);
        if (at >= 0) {
            text.setSpan(new TypefaceSpan("monospace"), at, at + value.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    private static void bindStatus(TextView status, HomeTripRow trip) {
        boolean isDraft = trip.getStopCount() == 0;
        status.setText(isDraft ? R.string.trip_status_draft : R.string.trip_status_planned);
        status.setBackgroundResource(isDraft ? R.drawable.bg_badge_draft : R.drawable.bg_badge_planned);
    }
}
