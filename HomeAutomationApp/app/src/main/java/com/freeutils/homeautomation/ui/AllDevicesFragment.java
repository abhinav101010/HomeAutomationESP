package com.freeutils.homeautomation.ui;

import android.app.AlertDialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.freeutils.homeautomation.R;
import com.freeutils.homeautomation.model.Device;
import com.freeutils.homeautomation.network.ApiCallback;
import com.freeutils.homeautomation.repository.AuthRepository;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.util.PinManager;
import com.freeutils.homeautomation.util.SessionManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** All Devices screen: name-only rows with pin/edit/delete actions. */
public class AllDevicesFragment extends Fragment implements AllDevicesAdapter.DeviceActionListener {

    private SessionManager sessionManager;
    private DeviceRepository deviceRepository;
    private AuthRepository authRepository;
    private PinManager pinManager;
    private AllDevicesAdapter adapter;
    private TextView emptyView;
    private TextView errorView;
    private View progress;
    private SwipeRefreshLayout swipeRefresh;

    // Current sort order for the pinned group; persisted via PinManager.
    private String sortOrder = PinManager.SORT_ASC;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_all_devices, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        sessionManager = new SessionManager(requireContext());
        deviceRepository = new DeviceRepository(sessionManager);
        authRepository = new AuthRepository(sessionManager);
        pinManager = new PinManager(requireContext());

        // Restore persisted sort order.
        sortOrder = pinManager.getSortOrder();

        emptyView = view.findViewById(R.id.textEmpty);
        errorView = view.findViewById(R.id.textError);
        progress = view.findViewById(R.id.progress);
        swipeRefresh = view.findViewById(R.id.swipeRefresh);
        swipeRefresh.setColorSchemeColors(
                ContextCompat.getColor(requireContext(), R.color.primary));

        RecyclerView recyclerView = view.findViewById(R.id.recyclerAllDevices);
        recyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new AllDevicesAdapter(this, pinManager);
        recyclerView.setAdapter(adapter);

        swipeRefresh.setOnRefreshListener(this::loadDevices);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (sessionManager.isLoggedIn()) {
            loadDevices();
        } else {
            navigateToLogin();
        }
    }

    private void loadDevices() {
        showLoading(true);
        errorView.setVisibility(View.GONE);
        deviceRepository.getDevices(new ApiCallback<List<Device>>() {
            @Override
            public void onSuccess(List<Device> result) {
                if (!isAdded()) return;
                showLoading(false);
                if (result == null) {
                    result = new ArrayList<>();
                }
                // Clean up stale pinned IDs, then apply pin/sort UI-side.
                pinManager.cleanupStaleIds(toDeviceIdSet(result));
                applyPinnedSorting(result);
                errorView.setVisibility(View.GONE);
                boolean empty = result.isEmpty();
                emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
            }

            @Override
            public void onError(String message) {
                if (!isAdded()) return;
                showLoading(false);
                // On failure show the error instead of a misleading empty state.
                emptyView.setVisibility(View.GONE);
                errorView.setText(message);
                errorView.setVisibility(View.VISIBLE);
                if (isUnauthorized(message)) {
                    authRepository.logout();
                    navigateToLogin();
                }
            }
        });
    }

    /**
     * Applies pinned status and sorting to the device list, then pushes it to the adapter.
     * Sorting is UI-side only: pinned first (sorted by name asc/desc), then unpinned in
     * original server order. Does not modify the server response or Device model fields.
     */
    private void applyPinnedSorting(List<Device> devices) {
        List<Device> pinned = new ArrayList<>();
        List<Device> unpinned = new ArrayList<>();
        for (Device d : devices) {
            d.setPinned(pinManager.isPinned(d.getId()));
            if (d.isPinned()) {
                pinned.add(d);
            } else {
                unpinned.add(d);
            }
        }

        Comparator<Device> nameComparator = Comparator.comparing(Device::getName,
                String.CASE_INSENSITIVE_ORDER);
        if (PinManager.SORT_DESC.equals(sortOrder)) {
            nameComparator = nameComparator.reversed();
        }
        Collections.sort(pinned, nameComparator);

        List<Device> sorted = new ArrayList<>();
        sorted.addAll(pinned);
        sorted.addAll(unpinned);

        adapter.setDevices(sorted);
    }

    private Set<Long> toDeviceIdSet(List<Device> devices) {
        Set<Long> ids = new HashSet<>();
        for (Device d : devices) {
            ids.add(d.getId());
        }
        return ids;
    }

    private void showLoading(boolean loading) {
        if (swipeRefresh.isRefreshing()) {
            if (!loading) swipeRefresh.setRefreshing(false);
            progress.setVisibility(View.GONE);
        } else {
            progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        }
    }

    @Override
    public void onEdit(Device device) {
        if (getActivity() instanceof MainNavigationHost) {
            ((MainNavigationHost) getActivity()).openEditDevice(device);
        }
    }

    @Override
    public void onDelete(Device device) {
        String name = device.getName() == null ? getString(R.string.device_name) : device.getName();
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.delete_device_title)
                .setMessage(getString(R.string.delete_device_message, name))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, which) -> deleteDevice(device))
                .show();
    }

    @Override
    public void onPinToggle(long deviceId) {
        Boolean nowPinned = pinManager.toggle(deviceId);
        if (nowPinned == null) {
            Toast.makeText(requireContext(), R.string.pin_update_failed, Toast.LENGTH_SHORT).show();
            applyPinnedSorting(adapter.getDevicesSnapshot());
            return;
        }
        applyPinnedSorting(adapter.getDevicesSnapshot());
        Toast.makeText(requireContext(),
                nowPinned ? R.string.unpin_device : R.string.pin_device,
                Toast.LENGTH_SHORT).show();
    }

    private void deleteDevice(Device device) {
        showLoading(true);
        deviceRepository.deleteDevice(device.getId(), new ApiCallback<Void>() {
            @Override
            public void onSuccess(Void result) {
                if (!isAdded()) return;
                Toast.makeText(requireContext(), R.string.device_deleted, Toast.LENGTH_SHORT).show();
                // Refresh so the list and the Home fragment both reflect the deletion.
                loadDevices();
            }

            @Override
            public void onError(String message) {
                if (!isAdded()) return;
                showLoading(false);
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                if (isUnauthorized(message)) {
                    authRepository.logout();
                    navigateToLogin();
                }
            }
        });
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
