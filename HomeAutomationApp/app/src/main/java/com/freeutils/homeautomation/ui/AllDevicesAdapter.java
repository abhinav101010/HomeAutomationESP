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
import com.freeutils.homeautomation.model.Device;
import com.freeutils.homeautomation.util.PinManager;

import java.util.ArrayList;
import java.util.List;

/** List adapter for All Devices: name + pin + edit/delete actions. */
public class AllDevicesAdapter extends RecyclerView.Adapter<AllDevicesAdapter.DeviceViewHolder> {

    public interface DeviceActionListener {
        void onEdit(Device device);

        void onDelete(Device device);

        void onPinToggle(Device device);
    }

    private final List<Device> devices = new ArrayList<>();
    private final DeviceActionListener listener;
    private final PinManager pinManager;

    public AllDevicesAdapter(DeviceActionListener listener, PinManager pinManager) {
        this.listener = listener;
        this.pinManager = pinManager;
    }

    public void setDevices(List<Device> newDevices) {
        devices.clear();
        if (newDevices != null) {
            devices.addAll(newDevices);
        }
        notifyDataSetChanged();
    }

    /** Returns a defensive copy of the current device list (for re-sorting). */
    public List<Device> getDevicesSnapshot() {
        return new ArrayList<>(devices);
    }

    @NonNull
    @Override
    public DeviceViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_all_device, parent, false);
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

    static class DeviceViewHolder extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView onlineStatus;
        final View onlineDot;
        final ImageButton btnPin;
        final ImageButton editButton;
        final ImageButton deleteButton;

        DeviceViewHolder(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.textAllDeviceName);
            onlineStatus = itemView.findViewById(R.id.textOnlineStatus);
            onlineDot = itemView.findViewById(R.id.viewOnlineDot);
            btnPin = itemView.findViewById(R.id.btnPinDevice);
            editButton = itemView.findViewById(R.id.btnEditDevice);
            deleteButton = itemView.findViewById(R.id.btnDeleteDevice);
        }

        void bind(Device device) {
            name.setText(device.getName());
            onlineStatus.setText(device.isOnline() ? R.string.device_online : R.string.device_offline);
            int colorRes = device.isOnline() ? R.color.status_online : R.color.status_offline;
            onlineDot.setBackgroundTintList(ContextCompat.getColorStateList(itemView.getContext(), colorRes));
            onlineStatus.setTextColor(ContextCompat.getColorStateList(itemView.getContext(), colorRes));

            // Pin indicator.
            boolean pinned = device.isPinned();
            btnPin.setImageResource(pinned ? R.drawable.ic_pin_fill_24 : R.drawable.ic_pin_24);
            int tint = pinned ? R.color.primary : R.color.text_secondary;
            btnPin.setImageTintList(ContextCompat.getColorStateList(itemView.getContext(), tint));
            btnPin.setContentDescription(
                    pinned ? itemView.getContext().getString(R.string.unpin_device)
                            : itemView.getContext().getString(R.string.pin_device));
            btnPin.setOnClickListener(v -> listenerRef().onPinToggle(device));

            editButton.setOnClickListener(v -> listenerRef().onEdit(device));
            deleteButton.setOnClickListener(v -> listenerRef().onDelete(device));
        }

        private DeviceActionListener listenerRef() {
            return ((AllDevicesAdapter) getBindingAdapter()).listener;
        }
    }
}
