package com.freeutils.homeautomation.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.freeutils.homeautomation.R;
import com.freeutils.homeautomation.model.Scheduler;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.ArrayList;
import java.util.List;

/** List adapter for Scheduler cards with enable toggle, history, edit and delete actions. */
public class SchedulerAdapter extends RecyclerView.Adapter<SchedulerAdapter.SchedulerViewHolder> {

    public interface SchedulerActionListener {
        void onEdit(Scheduler scheduler);

        void onDelete(Scheduler scheduler);

        void onHistory(Scheduler scheduler);

        void onReactivate(Scheduler scheduler);

        void onToggleEnabled(Scheduler scheduler, boolean enabled);
    }

    private final List<Scheduler> schedulers = new ArrayList<>();
    private final SchedulerActionListener listener;

    public SchedulerAdapter(SchedulerActionListener listener) {
        this.listener = listener;
    }

    public void setSchedulers(List<Scheduler> newSchedulers) {
        schedulers.clear();
        if (newSchedulers != null) {
            schedulers.addAll(newSchedulers);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public SchedulerViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_scheduler, parent, false);
        return new SchedulerViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull SchedulerViewHolder holder, int position) {
        holder.bind(schedulers.get(position));
    }

    @Override
    public int getItemCount() {
        return schedulers.size();
    }

    class SchedulerViewHolder extends RecyclerView.ViewHolder {
        final TextView textName;
        final TextView textStatus;
        final TextView textSchedule;
        final TextView textNextRun;
        final TextView textRelays;
        final MaterialSwitch switchEnabled;
        final ImageButton btnReactivate;
        final ImageButton btnHistory;
        final ImageButton btnEdit;
        final ImageButton btnDelete;

        SchedulerViewHolder(@NonNull View itemView) {
            super(itemView);
            textName = itemView.findViewById(R.id.textSchedulerName);
            textStatus = itemView.findViewById(R.id.textSchedulerStatus);
            textSchedule = itemView.findViewById(R.id.textSchedulerSchedule);
            textNextRun = itemView.findViewById(R.id.textSchedulerNextRun);
            textRelays = itemView.findViewById(R.id.textSchedulerRelays);
            switchEnabled = itemView.findViewById(R.id.switchSchedulerEnabled);
            btnReactivate = itemView.findViewById(R.id.btnReactivateScheduler);
            btnHistory = itemView.findViewById(R.id.btnHistoryScheduler);
            btnEdit = itemView.findViewById(R.id.btnEditScheduler);
            btnDelete = itemView.findViewById(R.id.btnDeleteScheduler);
        }

        void bind(final Scheduler scheduler) {
            textName.setText(scheduler.getName() == null ? "Schedule" : scheduler.getName());

            String status;
            int colorRes;
            if (scheduler.isCompleted()) {
                status = "Completed";
                colorRes = R.color.text_secondary;
            } else if (!scheduler.isEnabled()) {
                status = "Disabled";
                colorRes = R.color.text_secondary;
            } else {
                status = "Active";
                colorRes = R.color.status_online;
            }
            textStatus.setText(status);
            textStatus.setTextColor(ContextCompat.getColorStateList(itemView.getContext(), colorRes));

            textSchedule.setText(scheduleSummary(scheduler));
            textNextRun.setText(nextRunSummary(scheduler));
            textRelays.setText(relaySummary(scheduler));

            switchEnabled.setChecked(scheduler.isEnabled());
            switchEnabled.setEnabled(!scheduler.isCompleted());
            switchEnabled.setOnCheckedChangeListener(null);
            switchEnabled.setOnCheckedChangeListener((buttonView, isChecked) ->
                    listener.onToggleEnabled(scheduler, isChecked));

            boolean canReactivate = scheduler.isCompleted() && scheduler.isOnce();
            btnReactivate.setVisibility(canReactivate ? View.VISIBLE : View.GONE);
            btnEdit.setVisibility(canReactivate ? View.GONE : View.VISIBLE);
            btnReactivate.setOnClickListener(v -> listener.onReactivate(scheduler));
            btnHistory.setOnClickListener(v -> listener.onHistory(scheduler));
            btnEdit.setOnClickListener(v -> listener.onEdit(scheduler));
            btnDelete.setOnClickListener(v -> listener.onDelete(scheduler));
        }

        private String scheduleSummary(Scheduler scheduler) {
            String time = formatTime(scheduler.getTime());
            switch (scheduler.getRepeatType()) {
                case "ONCE":
                    return "Once on " + scheduler.getDate() + " at " + time;
                case "DAILY":
                    return "Daily at " + time;
                case "WEEKLY":
                    return "Weekly (" + dayNames(scheduler.getRepeatDays()) + ") at " + time;
                case "CUSTOM":
                    return "Custom (" + dayNames(scheduler.getRepeatDays()) + ") at " + time;
                default:
                    return "Repeats at " + time;
            }
        }

        private String nextRunSummary(Scheduler scheduler) {
            if (scheduler.isCompleted()) {
                return "Completed";
            }
            if (scheduler.getNextRunAt() == null) {
                return scheduler.isEnabled() ? "No upcoming run" : "Disabled";
            }
            return "Next: " + formatTimestamp(scheduler.getNextRunAt());
        }

        private String relaySummary(Scheduler scheduler) {
            String states = scheduler.getRelayStates();
            if (states == null || states.length() != 4) {
                return "Relays: -";
            }
            StringBuilder on = new StringBuilder();
            String[] labels = {"D1", "D4", "D6", "D7"};
            for (int i = 0; i < 4; i++) {
                if (states.charAt(i) == '1') {
                    if (on.length() > 0) on.append(" \u00b7 ");
                    on.append(labels[i]).append(" ON");
                }
            }
            if (on.length() == 0) {
                return "Relays: all off";
            }
            return "Relays: " + on;
        }

        private String dayNames(List<Integer> days) {
            String[] names = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
            StringBuilder sb = new StringBuilder();
            if (days != null) {
                for (Integer d : days) {
                    if (d != null && d >= 1 && d <= 7) {
                        if (sb.length() > 0) sb.append(", ");
                        sb.append(names[d - 1]);
                    }
                }
            }
            return sb.length() == 0 ? "selected days" : sb.toString();
        }

        private String formatTime(String value) {
            if (value == null || value.length() < 5) return "--:--";
            return value.substring(0, 5);
        }

        private String formatTimestamp(String iso) {
            if (iso == null || iso.isEmpty()) return "-";
            // Backend sends ISO-8601 UTC (e.g. 2026-01-05T03:30:00Z). Show the first
            // 19 chars in UTC with a clear suffix; avoids java.time on minSdk 24.
            String head = iso.length() >= 19 ? iso.substring(0, 19) : iso;
            return head.replace('T', ' ') + " UTC";
        }
    }
}