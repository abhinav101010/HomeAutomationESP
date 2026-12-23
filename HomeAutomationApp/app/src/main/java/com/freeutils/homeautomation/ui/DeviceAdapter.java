package com.freeutils.homeautomation.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.freeutils.homeautomation.R;
import com.freeutils.homeautomation.model.Device;
import com.freeutils.homeautomation.util.PinManager;
import com.google.android.material.switchmaterial.SwitchMaterial;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class DeviceAdapter extends RecyclerView.Adapter<DeviceAdapter.DeviceViewHolder> {

    public interface DeviceActionListener {
        void onToggle(Device device, int switchIndex, boolean isOn, ToggleCallback callback);
    }

    /** Callback for pin/unpin actions. */
    public interface PinActionListener {
        void onPinToggle(Device device);
    }

    public interface ToggleCallback {
        void onComplete(boolean success, String newStatus);
    }

    private final List<Device> devices = new ArrayList<>();
    private final DeviceActionListener listener;
    private final PinActionListener pinListener;
    private final PinManager pinManager;
    private final Set<String> pendingKeys = new HashSet<>();

    public DeviceAdapter(DeviceActionListener listener, PinActionListener pinListener,
                         PinManager pinManager) {
        this.listener = listener;
        this.pinListener = pinListener;
        this.pinManager = pinManager;
    }

    public void setDevices(List<Device> newDevices) {
        List<Device> oldDevices = new ArrayList<>(devices);
        devices.clear();
        if (newDevices != null) {
            devices.addAll(newDevices);
        }
        // DiffUtil refreshes only changed rows — unrelated switches are not re-bound,
        // so they never replay checked-state animations.
        if (oldDevices.isEmpty() && devices.isEmpty()) {
            notifyDataSetChanged();
        } else {
            DiffUtil.DiffResult results = DiffUtil.calculateDiff(
                    new DeviceDiffCallback(oldDevices, devices), true);
            results.dispatchUpdatesTo(this);
        }
    }

    /** Returns a defensive copy of the current device list (for re-sorting). */
    public List<Device> getDevicesSnapshot() {
        return new ArrayList<>(devices);
    }

    private static class DeviceDiffCallback extends DiffUtil.Callback {
        private final List<Device> oldList;
        private final List<Device> newList;

        DeviceDiffCallback(List<Device> oldList, List<Device> newList) {
            this.oldList = oldList;
            this.newList = newList;
        }

        @Override
        public int getOldListSize() {
            return oldList.size();
        }

        @Override
        public int getNewListSize() {
            return newList.size();
        }

        @Override
        public boolean areItemsTheSame(int oldPosition, int newPosition) {
            return oldList.get(oldPosition).getId() == newList.get(newPosition).getId();
        }

        @Override
        public boolean areContentsTheSame(int oldPosition, int newPosition) {
            Device oldItem = oldList.get(oldPosition);
            Device newItem = newList.get(newPosition);
            return oldItem.getId() == newItem.getId()
                    && oldItem.getName().equals(newItem.getName())
                    && oldItem.getUniqueId().equals(newItem.getUniqueId())
                    && oldItem.getSsid().equals(newItem.getSsid())
                    && oldItem.getStatus().equals(newItem.getStatus())
                    && oldItem.isOnline() == newItem.isOnline()
                    && oldItem.isPinned() == newItem.isPinned();
        }
    }

    /**
     * Updates a single device's relay status in place without reloading the whole list.
     * Finds the row by device id, updates the model, and refreshes just that row via
     * notifyItemChanged. Only the changed switch animates; other switches/rows are untouched.
     */
    public void updateDeviceStatus(long deviceId, String newStatus) {
        for (int i = 0; i < devices.size(); i++) {
            if (devices.get(i).getId() == deviceId) {
                devices.get(i).setStatus(newStatus);
                notifyItemChanged(i);
                return;
            }
        }
    }

    @NonNull
    @Override
    public DeviceViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_device, parent, false);
        return new DeviceViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull DeviceViewHolder holder, int position) {
        holder.bind(devices.get(position));
    }

    @Override
    public int getItemCount() {
        return devices.size();
    }

    class DeviceViewHolder extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView deviceId;
        final TextView onlineStatus;
        final View onlineDot;
        final ImageButton btnPin;
        final SwitchMaterial[] switches = new SwitchMaterial[4];

        DeviceViewHolder(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.textDeviceName);
            deviceId = itemView.findViewById(R.id.textDeviceId);
            onlineStatus = itemView.findViewById(R.id.textOnlineStatus);
            onlineDot = itemView.findViewById(R.id.viewOnlineDot);
            btnPin = itemView.findViewById(R.id.btnPinDevice);
            switches[0] = itemView.findViewById(R.id.switch1);
            switches[1] = itemView.findViewById(R.id.switch2);
            switches[2] = itemView.findViewById(R.id.switch3);
            switches[3] = itemView.findViewById(R.id.switch4);
        }

        void bind(Device device) {
            name.setText(device.getName());
            deviceId.setText("ID: " + device.getUniqueId());
            onlineStatus.setText(device.isOnline() ? R.string.device_online : R.string.device_offline);
            int statusColor = device.isOnline() ? R.color.status_online : R.color.status_offline;
            onlineDot.setBackgroundTintList(ContextCompat.getColorStateList(itemView.getContext(), statusColor));
            onlineStatus.setTextColor(ContextCompat.getColorStateList(itemView.getContext(), statusColor));
            // Keep switches usable while offline (commands are queued); only de-emphasize them.
            float alpha = device.isOnline() ? 1f : 0.65f;
            for (SwitchMaterial sw : switches) {
                sw.setAlpha(alpha);
            }

            // Pin indicator: filled when pinned, outline when not.
            boolean pinned = pinManager.isPinned(device.getId());
            btnPin.setImageResource(pinned ? R.drawable.ic_pin_fill_24 : R.drawable.ic_pin_24);
            int tint = pinned ? R.color.primary : R.color.text_secondary;
            btnPin.setImageTintList(ContextCompat.getColorStateList(itemView.getContext(), tint));
            btnPin.setContentDescription(
                    pinned ? itemView.getContext().getString(R.string.unpin_device)
                            : itemView.getContext().getString(R.string.pin_device));
            btnPin.setOnClickListener(v -> {
                if (pinListener != null) {
                    pinListener.onPinToggle(device);
                }
            });

            for (int i = 0; i < switches.length; i++) {
                final int index = i;
                SwitchMaterial sw = switches[i];
                sw.setOnCheckedChangeListener(null);
                sw.setChecked(device.isSwitchOn(index));
                String key = device.getId() + ":" + index;
                sw.setEnabled(!pendingKeys.contains(key));
                attachSwitchListener(sw, device, index);
            }
        }

        /**
         * Attaches the per-switch toggle listener. Detaches first so re-attachment
         * (e.g. after a revert) never double-fires or leaves a stale listener.
         */
        private void attachSwitchListener(SwitchMaterial sw, Device device, int index) {
            sw.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (getBindingAdapterPosition() == RecyclerView.NO_POSITION) return;
                String pendingKey = device.getId() + ":" + index;
                // Guard against duplicate/rapid toggle requests for the same switch.
                if (pendingKeys.contains(pendingKey)) {
                    return;
                }
                pendingKeys.add(pendingKey);
                sw.setEnabled(false);

                listener.onToggle(device, index, isChecked, (success, newStatus) -> {
                    pendingKeys.remove(pendingKey);
                    if (success && newStatus != null) {
                        // Backend persisted the desired status. The switch is already
                        // showing the user's intended position, which now matches the
                        // confirmed state — just re-enable. No setChecked, so no extra
                        // animation and no listener re-fire.
                        device.setStatus(newStatus);
                    } else {
                        // Genuine failure: no authoritative status. Revert this one
                        // switch directly to its pre-toggle state without a full row rebind.
                        sw.setOnCheckedChangeListener(null);
                        sw.setChecked(device.isSwitchOn(index));
                        attachSwitchListener(sw, device, index);
                    }
                    sw.setEnabled(true);
                });
            });
        }
    }
}
