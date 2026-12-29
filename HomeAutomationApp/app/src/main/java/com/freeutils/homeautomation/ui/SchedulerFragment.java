package com.freeutils.homeautomation.ui;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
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
import java.util.List;

/** Schedulers screen: list, add/edit form, delete, enable/disable, reactivate and execution history. */
public class SchedulerFragment extends Fragment implements SchedulerAdapter.SchedulerActionListener {

    private static final long AUTO_REFRESH_MS = 30_000L;

    private SchedulerRepository schedulerRepository;
    private SchedulerAdapter adapter;
    private TextView emptyView;
    private TextView errorView;
    private View progress;
    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView recyclerView;
    private final java.util.Set<Long> togglingSchedulers = new java.util.HashSet<>();

    private final Handler refreshHandler = new Handler(Looper.getMainLooper());
    private boolean refreshInFlight = false;
    private boolean hasLoadedOnce = false;
    private final Runnable autoRefreshRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isAdded() || !isResumed()) return;
            loadSchedules(false);
            refreshHandler.postDelayed(this, AUTO_REFRESH_MS);
        }
    };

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

        recyclerView = view.findViewById(R.id.recyclerSchedulers);
        recyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new SchedulerAdapter(this);
        recyclerView.setAdapter(adapter);

        FloatingActionButton fabAdd = view.findViewById(R.id.fabAddScheduler);
        fabAdd.setOnClickListener(v ->
                startActivity(new android.content.Intent(requireContext(), SchedulerFormActivity.class)));

        swipeRefresh.setOnRefreshListener(() -> loadSchedules(true, true));
    }

    @Override
    public void onResume() {
        super.onResume();
        if (new SessionManager(requireContext()).isLoggedIn()) {
            loadSchedules(true, true);
            startAutoRefresh();
        } else {
            navigateToLogin();
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        stopAutoRefresh();
    }

    @Override
    public void onDestroyView() {
        stopAutoRefresh();
        super.onDestroyView();
    }

    private void startAutoRefresh() {
        stopAutoRefresh();
        refreshHandler.postDelayed(autoRefreshRunnable, AUTO_REFRESH_MS);
    }

    private void stopAutoRefresh() {
        refreshHandler.removeCallbacks(autoRefreshRunnable);
    }

    private void loadSchedules() {
        loadSchedules(true, true);
    }

    private void loadSchedules(boolean showLoadingUi) {
        loadSchedules(showLoadingUi, false);
    }

    /**
     * Loads schedules. When showLoadingUi is false (auto-refresh), keeps existing
     * cards visible and does not show a full-screen spinner.
     */
    private void loadSchedules(boolean showLoadingUi, boolean force) {
        if (refreshInFlight && !force) return;
        // Don't overwrite in-progress toggle with a background refresh.
        if (!force && !togglingSchedulers.isEmpty()) return;
        refreshInFlight = true;

        boolean showFullLoading = showLoadingUi && !hasLoadedOnce;
        if (showFullLoading) {
            progress.setVisibility(View.VISIBLE);
            errorView.setVisibility(View.GONE);
        } else if (showLoadingUi) {
            // Manual refresh (pull-to-refresh) uses SwipeRefreshLayout's own indicator.
            errorView.setVisibility(View.GONE);
        }
        // Silent auto-refresh: no loading UI, keep current content.

        schedulerRepository.getSchedules(new ApiCallback<List<Scheduler>>() {
            @Override
            public void onSuccess(List<Scheduler> result) {
                if (!isAdded()) return;
                refreshInFlight = false;
                showLoading(false);
                if (result == null) result = new ArrayList<>();

                // Preserve scroll position across refreshes.
                LinearLayoutManager lm = (LinearLayoutManager) recyclerView.getLayoutManager();
                int firstPos = lm != null ? lm.findFirstVisibleItemPosition() : RecyclerView.NO_POSITION;
                View firstView = (lm != null && firstPos != RecyclerView.NO_POSITION)
                        ? lm.findViewByPosition(firstPos) : null;
                int topOffset = firstView != null ? firstView.getTop() : 0;

                adapter.setSchedulers(result);
                hasLoadedOnce = true;
                errorView.setVisibility(View.GONE);
                emptyView.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);

                if (lm != null && firstPos != RecyclerView.NO_POSITION && firstPos < adapter.getItemCount()) {
                    lm.scrollToPositionWithOffset(firstPos, topOffset);
                }
            }

            @Override
            public void onError(String message) {
                if (!isAdded()) return;
                refreshInFlight = false;
                showLoading(false);
                if (isUnauthorized(message)) {
                    navigateToLogin();
                    return;
                }
                if (!hasLoadedOnce) {
                    emptyView.setVisibility(View.GONE);
                    errorView.setText(message);
                    errorView.setVisibility(View.VISIBLE);
                }
                // For auto-refresh failures after data is shown: keep existing data, retry next interval.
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
                loadSchedules(true, true);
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
    public void onToggleEnabled(Scheduler scheduler, boolean enabled) {
        if (togglingSchedulers.contains(scheduler.getId())) {
            return; // prevent duplicate requests from rapid tapping
        }

        // Completed one-time schedules require confirmation before reactivation.
        if (enabled && scheduler.isCompleted() && scheduler.isOnce()) {
            showReactivateConfirmation(scheduler);
            return;
        }

        togglingSchedulers.add(scheduler.getId());
        schedulerRepository.setSchedulerEnabled(scheduler.getId(), enabled,
                new ApiCallback<Scheduler>() {
                    @Override
                    public void onSuccess(Scheduler result) {
                        if (!isAdded()) return;
                        togglingSchedulers.remove(scheduler.getId());
                        loadSchedules(true, true);
                    }

                    @Override
                    public void onError(String message) {
                        if (!isAdded()) return;
                        togglingSchedulers.remove(scheduler.getId());
                        // Revert the switch to the server-side state.
                        loadSchedules(true, true);
                        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                        if (isUnauthorized(message)) navigateToLogin();
                    }
                });
    }

    @Override
    public void onHistory(Scheduler scheduler) {
        showHistoryDialog(scheduler);
    }

    /**
     * Shows a confirmation popup before reactivating a completed one-time schedule.
     * Confirming enables the schedule; the backend computes the next future occurrence.
     */
    private void showReactivateConfirmation(Scheduler scheduler) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.reactivate_title)
                .setMessage(getString(R.string.reactivate_confirm_message, scheduler.getName()))
                .setNegativeButton(R.string.cancel, (dialog, which) -> {
                    // Cancel: leave INACTIVE, reload to revert the switch.
                    loadSchedules(true, true);
                })
                .setPositiveButton(R.string.reactivate, (dialog, which) -> {
                    // Confirm: reactivate via the enable API (backend computes next occurrence).
                    togglingSchedulers.add(scheduler.getId());
                    schedulerRepository.setSchedulerEnabled(scheduler.getId(), true,
                            new ApiCallback<Scheduler>() {
                                @Override
                                public void onSuccess(Scheduler result) {
                                    if (!isAdded()) return;
                                    togglingSchedulers.remove(scheduler.getId());
                                    loadSchedules(true, true);
                                    Toast.makeText(requireContext(), R.string.scheduler_reactivated,
                                            Toast.LENGTH_SHORT).show();
                                }

                                @Override
                                public void onError(String message) {
                                    if (!isAdded()) return;
                                    togglingSchedulers.remove(scheduler.getId());
                                    loadSchedules(true, true);
                                    Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                                    if (isUnauthorized(message)) navigateToLogin();
                                }
                            });
                })
                .show();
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
    // Helpers
    // ------------------------------------------------------------------

    private String formatTimestamp(String iso) {
        return com.freeutils.homeautomation.util.AppTime.formatUtcInstantForDisplay(iso);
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