package com.freeutils.homeautomation.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.freeutils.homeautomation.R;
import com.freeutils.homeautomation.model.Device;

import java.util.ArrayList;
import java.util.List;

/** Simple list adapter for All Devices: name + edit/delete actions only. */
public class AllDevicesAdapter extends RecyclerView.Adapter<AllDevicesAdapter.DeviceViewHolder> {

    public interface DeviceActionListener {
        void onEdit(Device device);

        void onDelete(Device device);
    }

    private final List<Device> devices = new ArrayList<>();
    private final DeviceActionListener listener;

    public AllDevicesAdapter(DeviceActionListener listener) {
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
        final ImageButton editButton;
        final ImageButton deleteButton;

        DeviceViewHolder(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.textAllDeviceName);
            editButton = itemView.findViewById(R.id.btnEditDevice);
            deleteButton = itemView.findViewById(R.id.btnDeleteDevice);
        }

        void bind(Device device) {
            name.setText(device.getName());
            editButton.setOnClickListener(v -> listenerRef().onEdit(device));
            deleteButton.setOnClickListener(v -> listenerRef().onDelete(device));
        }

        private DeviceActionListener listenerRef() {
            return ((AllDevicesAdapter) getBindingAdapter()).listener;
        }
    }
}
