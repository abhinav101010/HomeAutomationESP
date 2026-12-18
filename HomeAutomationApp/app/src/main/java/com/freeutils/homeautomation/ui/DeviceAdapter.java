package com.freeutils.homeautomation.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.freeutils.homeautomation.R;
import com.freeutils.homeautomation.model.Device;
import com.freeutils.homeautomation.network.dto.OtaStatusResponse;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.switchmaterial.SwitchMaterial;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class DeviceAdapter extends RecyclerView.Adapter<DeviceAdapter.DeviceViewHolder> {

    public interface DeviceActionListener {
        void onToggle(Device device, int switchIndex, boolean isOn, ToggleCallback callback);

        void onUpdate(Device device);
    }

    public interface ToggleCallback {
        void onComplete(boolean success, String newStatus);
    }

    private final List<Device> devices = new ArrayList<>();
    private final Map<Long, OtaStatusResponse> otaStatuses = new HashMap<>();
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

    public void setOtaStatuses(List<OtaStatusResponse> newStatuses) {
        otaStatuses.clear();
        if (newStatuses != null) {
            for (OtaStatusResponse status : newStatuses) {
                otaStatuses.put(status.getDeviceDbId(), status);
            }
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
        final TextView firmwareVersion;
        final MaterialButton otaButton;
        final SwitchMaterial[] switches = new SwitchMaterial[4];

        DeviceViewHolder(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.textDeviceName);
            deviceId = itemView.findViewById(R.id.textDeviceId);
            firmwareVersion = itemView.findViewById(R.id.textFirmwareVersion);
            otaButton = itemView.findViewById(R.id.buttonOtaUpdate);
            switches[0] = itemView.findViewById(R.id.switch1);
            switches[1] = itemView.findViewById(R.id.switch2);
            switches[2] = itemView.findViewById(R.id.switch3);
            switches[3] = itemView.findViewById(R.id.switch4);
        }

        void bind(Device device) {
            name.setText(device.getName());
            deviceId.setText("ID: " + device.getUniqueId());
            String installed = device.getFirmwareVersion();
            firmwareVersion.setText(installed == null || installed.trim().isEmpty()
                    ? itemView.getContext().getString(R.string.firmware_unknown)
                    : itemView.getContext().getString(R.string.firmware_version, installed));

            OtaStatusResponse status = otaStatuses.get(device.getId());
            if (status == null || status.getJobId() == null || "NONE".equals(status.getStatus())) {
                otaButton.setVisibility(View.GONE);
                otaButton.setOnClickListener(null);
            } else {
                otaButton.setVisibility(View.VISIBLE);
                otaButton.setText(labelForStatus(status));
                otaButton.setOnClickListener(v -> {
                    if (getBindingAdapterPosition() != RecyclerView.NO_POSITION) {
                        listener.onUpdate(device);
                    }
                });
            }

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

        private String labelForStatus(OtaStatusResponse status) {
            String state = status.getStatus() == null ? "" : status.getStatus().toUpperCase(Locale.ROOT);
            int resId;
            switch (state) {
                case "APPROVED": resId = R.string.ota_approved; break;
                case "DOWNLOADING": resId = R.string.ota_downloading; break;
                case "INSTALLING": resId = R.string.ota_installing; break;
                case "SUCCESS": resId = R.string.ota_success; break;
                case "FAILED": resId = R.string.ota_failed; break;
                case "CANCELLED": resId = R.string.ota_cancelled; break;
                default: resId = R.string.ota_update_available; break;
            }
            return itemView.getContext().getString(resId);
        }
    }
}
