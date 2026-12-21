package com.freeutils.homeautomation.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.freeutils.homeautomation.R;
import com.freeutils.homeautomation.model.Device;
import com.google.android.material.switchmaterial.SwitchMaterial;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class DeviceAdapter extends RecyclerView.Adapter<DeviceAdapter.DeviceViewHolder> {

    public interface DeviceActionListener {
        void onToggle(Device device, int switchIndex, boolean isOn, ToggleCallback callback);
    }

    public interface ToggleCallback {
        void onComplete(boolean success, String newStatus);
    }

    private final List<Device> devices = new ArrayList<>();
    private final DeviceActionListener listener;
    private final Set<String> pendingKeys = new HashSet<>();

    public DeviceAdapter(DeviceActionListener listener) {
        this.listener = listener;
    }

    public void setDevices(List<Device> newDevices) {
        devices.clear();
        if (newDevices != null) {
            devices.addAll(newDevices);
        }
        notifyDataSetChanged();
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
        final View switchesGrid;
        final SwitchMaterial[] switches = new SwitchMaterial[4];

        DeviceViewHolder(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.textDeviceName);
            deviceId = itemView.findViewById(R.id.textDeviceId);
            onlineStatus = itemView.findViewById(R.id.textOnlineStatus);
            onlineDot = itemView.findViewById(R.id.viewOnlineDot);
            switchesGrid = itemView.findViewById(R.id.layoutSwitches);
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
            switchesGrid.setAlpha(device.isOnline() ? 1f : 0.65f);

            for (int i = 0; i < switches.length; i++) {
                final int index = i;
                SwitchMaterial sw = switches[i];
                sw.setOnCheckedChangeListener(null);
                sw.setChecked(device.isSwitchOn(index));
                String key = device.getId() + ":" + index;
                sw.setEnabled(!pendingKeys.contains(key));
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
                        // Update model only on confirmed success; otherwise revert.
                        if (success && newStatus != null) {
                            device.setStatus(newStatus);
                        }
                        int pos = getBindingAdapterPosition();
                        if (pos != RecyclerView.NO_POSITION) {
                            // Rebind this row to ensure UI reflects the authoritative state.
                            bind(devices.get(pos));
                        } else {
                            notifyDataSetChanged();
                        }
                    });
                });
            }
        }
    }
}
