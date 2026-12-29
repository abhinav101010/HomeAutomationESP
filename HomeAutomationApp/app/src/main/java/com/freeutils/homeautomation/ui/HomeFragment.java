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
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.freeutils.homeautomation.R;
import com.freeutils.homeautomation.model.Device;
import com.freeutils.homeautomation.network.ApiCallback;
import com.freeutils.homeautomation.network.dto.RelayCommandResult;
import com.freeutils.homeautomation.repository.AuthRepository;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.util.DeviceSorter;
import com.freeutils.homeautomation.util.PinManager;
import com.freeutils.homeautomation.util.SessionManager;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.chip.Chip;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Home screen: device cards with four relay switches. */
public class HomeFragment extends Fragment implements DeviceAdapter.DeviceActionListener,
        DeviceAdapter.PinActionListener {

    private SessionManager sessionManager;
    private DeviceRepository deviceRepository;
    private AuthRepository authRepository;
    private PinManager pinManager;
    private DeviceAdapter adapter;
    private TextView emptyView;
    private View progress;
    private SwipeRefreshLayout swipeRefresh;
    private Chip chipTotalDevices;
    private Chip chipOnlineDevices;
    private Chip chipOfflineDevices;
    private MaterialButtonToggleGroup toggleSortPinned;

    // Selected alphabetical direction (A-Z / Z-A) for both pinned and unpinned groups;
    // persisted via PinManager.
    private String sortOrder = PinManager.SORT_ASC;

    // Automatic refresh: 10-second interval, single in-flight request at a time.
    private static final long REFRESH_INTERVAL_MS = 10_000L;
    private final Handler refreshHandler = new Handler(Looper.getMainLooper());
    private final Runnable periodicRefreshRunnable = this::performPeriodicRefresh;
    private boolean isRefreshing = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_home, container, false);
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
        progress = view.findViewById(R.id.progress);
        swipeRefresh = view.findViewById(R.id.swipeRefresh);
        swipeRefresh.setColorSchemeColors(
                ContextCompat.getColor(requireContext(), R.color.primary));
        chipTotalDevices = view.findViewById(R.id.chipTotalDevices);
        chipOnlineDevices = view.findViewById(R.id.chipOnlineDevices);
        chipOfflineDevices = view.findViewById(R.id.chipOfflineDevices);
        toggleSortPinned = view.findViewById(R.id.toggleSortPinned);

        // Set initial sort toggle state.
        if (PinManager.SORT_DESC.equals(sortOrder)) {
            toggleSortPinned.check(R.id.btnSortDesc);
        } else {
            toggleSortPinned.check(R.id.btnSortAsc);
        }

        RecyclerView recyclerView = view.findViewById(R.id.recyclerDevices);
        recyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new DeviceAdapter(this, this, pinManager);
        recyclerView.setAdapter(adapter);

        swipeRefresh.setOnRefreshListener(() -> loadDevices(true));

        toggleSortPinned.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            String next = checkedId == R.id.btnSortDesc ? PinManager.SORT_DESC : PinManager.SORT_ASC;
            if (!next.equals(sortOrder)) {
                sortOrder = next;
                pinManager.setSortOrder(sortOrder);
                applyPinnedSorting(adapter.getDevicesSnapshot());
            }
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        if (sessionManager.isLoggedIn()) {
            loadDevices(true);
            startPeriodicRefresh();
        } else {
            navigateToLogin();
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        stopPeriodicRefresh();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        stopPeriodicRefresh();
    }

    private void loadDevices(boolean manual) {
        if (isRefreshing) {
            // A refresh is already in flight; skip to avoid overlapping requests.
            return;
        }
        isRefreshing = true;

        if (manual) {
            showLoading(true);
        }

        deviceRepository.getDevices(new ApiCallback<List<Device>>() {
            @Override
            public void onSuccess(List<Device> result) {
                if (!isAdded()) return;
                isRefreshing = false;
                if (manual) {
                    showLoading(false);
                }
                if (result == null) {
                    result = new ArrayList<>();
                }
                // Clean up stale pinned IDs for deleted devices, then apply pin/sort UI-side.
                pinManager.cleanupStaleIds(toDeviceIdSet(result));
                applyPinnedSorting(result);
                updateDashboardStats(result);
                boolean empty = result.isEmpty();
                emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
                // Schedule next automatic refresh after a successful load.
                schedulePeriodicRefresh();
            }

            @Override
            public void onError(String message) {
                if (!isAdded()) return;
                isRefreshing = false;
                if (manual) {
                    showLoading(false);
                    Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                    if (isUnauthorized(message)) {
                        authRepository.logout();
                        navigateToLogin();
                    }
                }
                // Automatic refresh errors are silent: keep the last successfully fetched data.
                schedulePeriodicRefresh();
            }
        });
    }

    /**
     * Applies pinned status and sorting to the device list, then pushes it to the adapter.
     * Sorting is a UI-side transformation: pinned devices first, then unpinned devices.
     * The selected A-Z / Z-A direction applies independently to each group. This does not
     * modify the server response or the Device model's server-backed fields.
     */
    private void applyPinnedSorting(List<Device> devices) {
        adapter.setDevices(DeviceSorter.sort(
                devices, pinManager.getPinnedIds(), PinManager.SORT_DESC.equals(sortOrder)));
    }

    private Set<Long> toDeviceIdSet(List<Device> devices) {
        Set<Long> ids = new HashSet<>();
        for (Device d : devices) {
            ids.add(d.getId());
        }
        return ids;
    }

    /**
     * Updates device count chips from the owner-scoped device list.
     * {@code Device.isOnline()} is computed live by the backend from active TCP
     * sessions (DeviceConnectionManager), not merely from DB existence.
     * Deduplicates by device ID so no device is counted twice.
     */
    private void updateDashboardStats(List<Device> devices) {
        Set<Long> uniqueIds = new HashSet<>();
        int online = 0;
        if (devices != null) {
            for (Device d : devices) {
                if (d == null) continue;
                if (uniqueIds.add(d.getId()) && d.isOnline()) {
                    online++;
                }
            }
        }
        int total = uniqueIds.size();
        int offline = Math.max(0, total - online);
        if (chipTotalDevices != null) {
            chipTotalDevices.setText(getString(R.string.total_devices_label, total));
        }
        if (chipOnlineDevices != null) {
            chipOnlineDevices.setText(getString(R.string.online_devices_label, online));
        }
        if (chipOfflineDevices != null) {
            chipOfflineDevices.setText(getString(R.string.offline_devices_label, offline));
        }
    }

    /** Starts the 10-second periodic refresh timer. Safe to call multiple times. */
    private void startPeriodicRefresh() {
        stopPeriodicRefresh();
        refreshHandler.postDelayed(periodicRefreshRunnable, REFRESH_INTERVAL_MS);
    }

    /** Stops the periodic refresh timer. */
    private void stopPeriodicRefresh() {
        refreshHandler.removeCallbacks(periodicRefreshRunnable);
    }

    /** Schedules the next automatic refresh after the current one completes. */
    private void schedulePeriodicRefresh() {
        stopPeriodicRefresh();
        refreshHandler.postDelayed(periodicRefreshRunnable, REFRESH_INTERVAL_MS);
    }

    /** Performs a silent automatic refresh (no loading indicator, no error toast). */
    private void performPeriodicRefresh() {
        if (!isAdded() || !sessionManager.isLoggedIn()) {
            return;
        }
        loadDevices(false);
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
    public void onToggle(Device device, int switchIndex, boolean isOn, DeviceAdapter.ToggleCallback callback) {
        // Send relay command via backend -> Netty -> ESP. The backend persists the desired
        // status to the DB immediately regardless of TCP connectivity, so any response
        // carrying a 4-char status is authoritative for local UI state.
        deviceRepository.sendRelayCommand(device.getId(), switchIndex + 1, isOn, new ApiCallback<RelayCommandResult>() {
            @Override
            public void onSuccess(RelayCommandResult result) {
                if (!isAdded()) return;
                String status = result.getStatus();
                if (status != null) {
                    // Authoritative: reflect the confirmed status locally. The switch is
                    // already in the toggled position; just re-enable via the callback.
                    device.setStatus(status);
                    callback.onComplete(true, status);
                    Toast.makeText(requireContext(), result.getMessage(), Toast.LENGTH_SHORT).show();
                } else {
                    // No usable status in response: don't trust local state, fall back.
                    callback.onComplete(false, null);
                    Toast.makeText(requireContext(),
                            "Command status unknown — refreshing devices.", Toast.LENGTH_LONG).show();
                    loadDevices(true);
                }
            }

            @Override
            public void onError(String message) {
                if (!isAdded()) return;
                // Genuine failure (network error, 401, etc.): no authoritative status.
                // Revert the switch locally and re-sync from the server.
                callback.onComplete(false, null);
                Toast.makeText(requireContext(), "Failed to send command: " + message, Toast.LENGTH_LONG).show();
                if (isUnauthorized(message)) {
                    authRepository.logout();
                    navigateToLogin();
                } else {
                    loadDevices(true);
                }
            }
        });
    }

    @Override
    public void onPinToggle(long deviceId) {
        // PinManager (SharedPreferences) is the single source of truth.
        Boolean nowPinned = pinManager.toggle(deviceId);
        if (nowPinned == null) {
            // Persistence failed: restore UI from persisted state instead of drifting.
            Toast.makeText(requireContext(), R.string.pin_update_failed, Toast.LENGTH_SHORT).show();
            applyPinnedSorting(adapter.getDevicesSnapshot());
            return;
        }
        // 1) Immediate pin-icon-only rebind for this exact device ID (colour <-> grayscale).
        adapter.refreshPinIcon(deviceId);
        // 2) Re-submit freshly sorted snapshots so pinned-first ordering updates at once.
        applyPinnedSorting(adapter.getDevicesSnapshot());
        Toast.makeText(requireContext(),
                nowPinned ? R.string.unpin_device : R.string.pin_device,
                Toast.LENGTH_SHORT).show();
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
