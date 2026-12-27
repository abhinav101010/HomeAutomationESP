package com.freeutils.homeautomation.ui;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.freeutils.homeautomation.R;
import com.freeutils.homeautomation.SchedulerFormActivity;
import com.freeutils.homeautomation.model.Scheduler;
import com.freeutils.homeautomation.model.SchedulerExecutionHistory;
import com.freeutils.homeautomation.network.ApiCallback;
import com.freeutils.homeautomation.repository.SchedulerRepository;
import com.freeutils.homeautomation.util.SessionManager;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.FloatingActionButton;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** Schedulers screen: list, add/edit form, delete, enable/disable, reactivate and execution history. */
public class SchedulerFragment extends Fragment implements SchedulerAdapter.SchedulerActionListener {

    private SchedulerRepository schedulerRepository;
    private SchedulerAdapter adapter;
    private TextView emptyView;
    private TextView errorView;
    private View progress;
    private SwipeRefreshLayout swipeRefresh;
    private final java.util.Set<Long> togglingSchedulers = new java.util.HashSet<>();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_scheduler, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        SessionManager sessionManager = new SessionManager(requireContext());
        schedulerRepository = new SchedulerRepository(sessionManager);

        emptyView = view.findViewById(R.id.textEmpty);
        errorView = view.findViewById(R.id.textError);
        progress = view.findViewById(R.id.progress);
        swipeRefresh = view.findViewById(R.id.swipeRefresh);

        RecyclerView recyclerView = view.findViewById(R.id.recyclerSchedulers);
        recyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new SchedulerAdapter(this);
        recyclerView.setAdapter(adapter);

        FloatingActionButton fabAdd = view.findViewById(R.id.fabAddScheduler);
        fabAdd.setOnClickListener(v ->
                startActivity(new android.content.Intent(requireContext(), SchedulerFormActivity.class)));

        swipeRefresh.setOnRefreshListener(this::loadSchedules);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (new SessionManager(requireContext()).isLoggedIn()) {
            loadSchedules();
        } else {
            navigateToLogin();
        }
    }

    private void loadSchedules() {
        showLoading(true);
        errorView.setVisibility(View.GONE);
        schedulerRepository.getSchedules(new ApiCallback<List<Scheduler>>() {
            @Override
            public void onSuccess(List<Scheduler> result) {
                if (!isAdded()) return;
                showLoading(false);
                if (result == null) result = new ArrayList<>();
                adapter.setSchedulers(result);
                errorView.setVisibility(View.GONE);
                emptyView.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
            }

            @Override
            public void onError(String message) {
                if (!isAdded()) return;
                showLoading(false);
                emptyView.setVisibility(View.GONE);
                errorView.setText(message);
                errorView.setVisibility(View.VISIBLE);
                if (isUnauthorized(message)) {
                    navigateToLogin();
                }
            }
        });
    }

    private void showLoading(boolean loading) {
        if (swipeRefresh.isRefreshing()) {
            if (!loading) swipeRefresh.setRefreshing(false);
            progress.setVisibility(View.GONE);
        } else {
            progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        }
    }

    // ------------------------------------------------------------------
    // Actions
    // ------------------------------------------------------------------

    @Override
    public void onEdit(Scheduler scheduler) {
        android.content.Intent intent = new android.content.Intent(requireContext(), SchedulerFormActivity.class);
        intent.putExtra(SchedulerFormActivity.EXTRA_SCHEDULER, scheduler);
        startActivity(intent);
    }

    @Override
    public void onDelete(Scheduler scheduler) {
        String name = scheduler.getName() == null ? "schedule" : scheduler.getName();
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.delete_scheduler_title)
                .setMessage(getString(R.string.delete_scheduler_message, name))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, which) -> deleteScheduler(scheduler))
                .show();
    }

    private void deleteScheduler(Scheduler scheduler) {
        showLoading(true);
        schedulerRepository.deleteScheduler(scheduler.getId(), new ApiCallback<Void>() {
            @Override
            public void onSuccess(Void result) {
                if (!isAdded()) return;
                Toast.makeText(requireContext(), R.string.scheduler_deleted, Toast.LENGTH_SHORT).show();
                loadSchedules();
            }

            @Override
            public void onError(String message) {
                if (!isAdded()) return;
                showLoading(false);
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                if (isUnauthorized(message)) navigateToLogin();
            }
        });
    }

    @Override
    public void onHistory(Scheduler scheduler) {
        showHistoryDialog(scheduler);
    }

    @Override
    public void onReactivate(Scheduler scheduler) {
        showReactivateDialog(scheduler);
    }

    @Override
    public void onToggleEnabled(Scheduler scheduler, boolean enabled) {
        if (togglingSchedulers.contains(scheduler.getId())) {
            return; // prevent duplicate requests from rapid tapping
        }
        togglingSchedulers.add(scheduler.getId());
        schedulerRepository.setSchedulerEnabled(scheduler.getId(), enabled,
                new ApiCallback<Scheduler>() {
                    @Override
                    public void onSuccess(Scheduler result) {
                        if (!isAdded()) return;
                        togglingSchedulers.remove(scheduler.getId());
                        loadSchedules();
                    }

                    @Override
                    public void onError(String message) {
                        if (!isAdded()) return;
                        togglingSchedulers.remove(scheduler.getId());
                        // Revert the switch to the server-side state.
                        loadSchedules();
                        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                        if (isUnauthorized(message)) navigateToLogin();
                    }
                });
    }

    // ------------------------------------------------------------------
    // Execution history
    // ------------------------------------------------------------------

    private void showHistoryDialog(Scheduler scheduler) {
        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_scheduler_history, null, false);
        TextView text = view.findViewById(R.id.textHistoryBody);
        View historyProgress = view.findViewById(R.id.historyProgress);

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.scheduler_history_title)
                .setView(view)
                .setNegativeButton(R.string.close, null);

        builder.show();
        text.setVisibility(View.GONE);
        historyProgress.setVisibility(View.VISIBLE);

        schedulerRepository.getSchedulerHistory(scheduler.getId(),
                new ApiCallback<List<SchedulerExecutionHistory>>() {
                    @Override
                    public void onSuccess(List<SchedulerExecutionHistory> result) {
                        if (!isAdded()) return;
                        historyProgress.setVisibility(View.GONE);
                        text.setVisibility(View.VISIBLE);
                        if (result == null) result = new ArrayList<>();
                        StringBuilder sb = new StringBuilder();
                        if (result.isEmpty()) {
                            sb.append(getString(R.string.no_history));
                        } else {
                            for (SchedulerExecutionHistory h : result) {
                                sb.append(formatTimestamp(h.getOccurrenceAt()))
                                        .append(" \u2014 ")
                                        .append(displayStatus(h.getStatus()));
                                if (h.getFailureReason() != null && !h.getFailureReason().isEmpty()) {
                                    sb.append("\n").append(h.getFailureReason());
                                }
                                List<com.freeutils.homeautomation.model.SchedulerDeviceResult> results =
                                        h.getDeviceResults();
                                if (results != null) {
                                    for (com.freeutils.homeautomation.model.SchedulerDeviceResult r : results) {
                                        String device = r.getDeviceName() == null
                                                ? "Device " + r.getDeviceId() : r.getDeviceName();
                                        sb.append("\n  \u2022 ").append(device)
                                                .append(": ").append(displayStatus(r.getStatus()));
                                        if (r.getMessage() != null && !r.getMessage().isEmpty()) {
                                            sb.append(" — ").append(r.getMessage());
                                        }
                                    }
                                }
                                sb.append("\n\n");
                            }
                        }
                        text.setText(sb.toString());
                    }

                    @Override
                    public void onError(String message) {
                        if (!isAdded()) return;
                        historyProgress.setVisibility(View.GONE);
                        text.setVisibility(View.VISIBLE);
                        text.setText(message);
                    }
                });
    }

    // ------------------------------------------------------------------
    // Reactivate a completed one-time schedule
    // ------------------------------------------------------------------

    private void showReactivateDialog(Scheduler scheduler) {
        final String[] date = {scheduler.getDate()};
        final String[] time = {scheduler.getTime()};

        TextView summary = new TextView(requireContext());
        summary.setTextSize(16);
        summary.setPadding(0, 16, 0, 8);
        updateReactivateSummary(summary, scheduler, date[0], time[0]);

        Button btnDate = new Button(requireContext());
        btnDate.setText(R.string.choose_date);
        btnDate.setOnClickListener(v -> new DatePickerDialog(requireContext(),
                (view, year, month, day) -> {
                    date[0] = String.format("%04d-%02d-%02d", year, month + 1, day);
                    updateReactivateSummary(summary, scheduler, date[0], time[0]);
                }, yearOf(date[0]), monthOf(date[0]), dayOf(date[0])).show());

        Button btnTime = new Button(requireContext());
        btnTime.setText(R.string.choose_time);
        btnTime.setOnClickListener(v -> {
            int[] current = parseTime(time[0]);
            new TimePickerDialog(requireContext(),
                    (view, hour, minute) -> time[0] = String.format("%02d:%02d:00", hour, minute),
                    current[0], current[1], is24HourFormat())
                    .show();
        });

        LinearLayout content = new LinearLayout(requireContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(40, 8, 40, 8);
        TextView info = new TextView(requireContext());
        info.setTextSize(16);
        info.setText(getString(R.string.reactivate_message, scheduler.getName()));
        content.addView(info);
        content.addView(summary);
        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER);
        row.addView(btnDate);
        row.addView(btnTime);
        content.addView(row);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.reactivate_title)
                .setView(content)
                .setPositiveButton(R.string.reactivate, (dialog, which) ->
                        reactivate(scheduler, date[0], time[0]))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void updateReactivateSummary(TextView summary, Scheduler scheduler, String date, String time) {
        summary.setText(getString(R.string.reactivate_summary,
                scheduler.getName(), formatDate(date), formatTime(time), scheduler.getTimezone()));
    }

    private void reactivate(Scheduler scheduler, String date, String time) {
        showLoading(true);
        schedulerRepository.reactivateScheduler(scheduler.getId(), date, time,
                scheduler.getTimezone() != null ? scheduler.getTimezone()
                        : java.util.TimeZone.getDefault().getID(),
                new ApiCallback<Scheduler>() {
                    @Override
                    public void onSuccess(Scheduler result) {
                        if (!isAdded()) return;
                        showLoading(false);
                        Toast.makeText(requireContext(), R.string.scheduler_reactivated, Toast.LENGTH_SHORT).show();
                        loadSchedules();
                    }

                    @Override
                    public void onError(String message) {
                        if (!isAdded()) return;
                        showLoading(false);
                        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                        if (isUnauthorized(message)) navigateToLogin();
                    }
                });
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private int yearOf(String isoDate) {
        try {
            return Integer.parseInt(isoDate.substring(0, 4));
        } catch (Exception e) {
            return Calendar.getInstance().get(Calendar.YEAR);
        }
    }

    private int monthOf(String isoDate) {
        try {
            return Integer.parseInt(isoDate.substring(5, 7)) - 1;
        } catch (Exception e) {
            return Calendar.getInstance().get(Calendar.MONTH);
        }
    }

    private int dayOf(String isoDate) {
        try {
            return Integer.parseInt(isoDate.substring(8, 10));
        } catch (Exception e) {
            return Calendar.getInstance().get(Calendar.DAY_OF_MONTH);
        }
    }

    private int[] parseTime(String value) {
        if (value == null || value.length() < 5) return new int[]{0, 0};
        try {
            return new int[]{Integer.parseInt(value.substring(0, 2)),
                    Integer.parseInt(value.substring(3, 5))};
        } catch (Exception e) {
            return new int[]{0, 0};
        }
    }

    private boolean is24HourFormat() {
        return android.text.format.DateFormat.is24HourFormat(requireContext());
    }

    private String formatDate(String isoDate) {
        if (isoDate == null || isoDate.length() < 10) return isoDate == null ? "-" : isoDate;
        try {
            java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("EEE, MMM d, yyyy", java.util.Locale.getDefault());
            return fmt.format(new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                    .parse(isoDate.substring(0, 10)));
        } catch (Exception e) {
            return isoDate;
        }
    }

    private String formatTime(String value) {
        if (value == null || value.length() < 5) return "--:--";
        return value.substring(0, 2) + ":" + value.substring(3, 5);
    }

    private String formatTimestamp(String iso) {
        if (iso == null || iso.isEmpty()) return "-";
        String head = iso.length() >= 19 ? iso.substring(0, 19) : iso;
        String replaced = head.replace('T', ' ');
        try {
            java.text.SimpleDateFormat in = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US);
            in.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            java.util.Date parsed = in.parse(replaced);
            java.text.SimpleDateFormat out = new java.text.SimpleDateFormat("MMM d, yyyy HH:mm", java.util.Locale.getDefault());
            out.setTimeZone(java.util.TimeZone.getDefault());
            return out.format(parsed) + " (local)";
        } catch (Exception e) {
            return replaced + " UTC";
        }
    }

    private String displayStatus(String status) {
        if (status == null) return "UNKNOWN";
        switch (status) {
            case "SUCCESS": return "SUCCESS";
            case "PARTIAL": return "PARTIAL";
            case "FAILED": return "FAILED";
            case "SKIPPED": return "SKIPPED";
            default: return status.toUpperCase();
        }
    }

    private boolean isUnauthorized(String message) {
        return message != null && message.toLowerCase().contains("unauthorized");
    }

    private void navigateToLogin() {
        if (getActivity() instanceof MainNavigationHost) {
            ((MainNavigationHost) getActivity()).navigateToLogin();
        }
    }
}