package com.itismob.s01.group01.tripfit.ui;

import android.content.Context;
import android.content.res.Resources;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.itismob.s01.group01.tripfit.R;

import java.util.Objects;

/** The Archived trips list: one plain card per trip with a Restore button. */
public class ArchivedTripAdapter extends ListAdapter<HomeTripRow, ArchivedTripAdapter.ViewHolder> {

    /** Receives the id and name of the trip the user restored. */
    public interface OnTripRestoreListener {
        void onTripRestore(String tripId, String tripName);
    }

    private static final DiffUtil.ItemCallback<HomeTripRow> DIFF = new DiffUtil.ItemCallback<HomeTripRow>() {
        @Override
        public boolean areItemsTheSame(@NonNull HomeTripRow oldItem, @NonNull HomeTripRow newItem) {
            return oldItem.getTripId().equals(newItem.getTripId());
        }

        @Override
        public boolean areContentsTheSame(@NonNull HomeTripRow oldItem, @NonNull HomeTripRow newItem) {
            return Objects.equals(oldItem.getName(), newItem.getName())
                    && oldItem.getDayCount() == newItem.getDayCount()
                    && oldItem.getStopCount() == newItem.getStopCount()
                    && Objects.equals(oldItem.getCity(), newItem.getCity());
        }
    };

    private final OnTripRestoreListener listener;

    public ArchivedTripAdapter(OnTripRestoreListener listener) {
        super(DIFF);
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_archived_trip, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        holder.bind(getItem(position), listener);
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        private final TextView title;
        private final TextView summary;
        private final MaterialButton restore;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.text_trip_title);
            summary = itemView.findViewById(R.id.text_trip_summary);
            restore = itemView.findViewById(R.id.button_restore_trip);
        }

        void bind(HomeTripRow trip, OnTripRestoreListener listener) {
            Context context = itemView.getContext();
            Resources res = context.getResources();
            title.setText(trip.getName());
            String days = res.getQuantityString(R.plurals.trip_days_count,
                    trip.getDayCount(), trip.getDayCount());
            String stops = res.getQuantityString(R.plurals.trip_stops_count,
                    trip.getStopCount(), trip.getStopCount());
            String counts = context.getString(R.string.ticket_counts_joiner, days, stops);
            summary.setText(TextUtils.isEmpty(trip.getCity()) ? counts
                    : context.getString(R.string.ticket_counts_joiner, trip.getCity(), counts));
            restore.setContentDescription(context.getString(R.string.cd_restore_trip, trip.getName()));
            restore.setOnClickListener(v -> listener.onTripRestore(trip.getTripId(), trip.getName()));
        }
    }
}
