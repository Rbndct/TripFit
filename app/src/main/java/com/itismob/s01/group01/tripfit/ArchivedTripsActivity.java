package com.itismob.s01.group01.tripfit;

import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.itismob.s01.group01.tripfit.ui.ArchivedTripAdapter;
import com.itismob.s01.group01.tripfit.ui.HomeTripRow;
import com.itismob.s01.group01.tripfit.viewmodel.HomeViewModel;

import java.util.List;

/** Lists the owner's archived trips, each with a Restore button that returns it to Home. */
public class ArchivedTripsActivity extends ScreenActivity {

    private HomeViewModel viewModel;
    private TextView summary;
    private TextView empty;

    @Override
    protected boolean requiresTrip() {
        return false;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!setScreen(R.layout.activity_archived_trips, R.string.archived_trips_title)) {
            return;
        }
        TripFitApp app = (TripFitApp) getApplication();
        viewModel = new ViewModelProvider(this,
                new HomeViewModel.Factory(app.getTripRepository())).get(HomeViewModel.class);

        summary = findViewById(R.id.text_archived_summary);
        empty = findViewById(R.id.text_archived_empty);
        RecyclerView list = findViewById(R.id.list_archived_trips);
        ArchivedTripAdapter adapter = new ArchivedTripAdapter(this::restore);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
        viewModel.getArchivedRows().observe(this, rows -> render(adapter, rows));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (viewModel != null) {
            viewModel.refresh(); // the store, not Room, holds the archive flag
        }
    }

    private void render(ArchivedTripAdapter adapter, List<HomeTripRow> rows) {
        adapter.submitList(rows);
        boolean none = rows.isEmpty();
        empty.setVisibility(none ? View.VISIBLE : View.GONE);
        summary.setVisibility(none ? View.GONE : View.VISIBLE);
        summary.setText(getResources().getQuantityString(R.plurals.archived_trips_summary,
                rows.size(), rows.size()));
    }

    private void restore(String tripId, String tripName) {
        if (viewModel.restore(tripId)) {
            toast(getString(R.string.trip_restored_message, tripName));
        }
    }
}
