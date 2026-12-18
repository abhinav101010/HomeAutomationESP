package com.freeutils.homeautomation.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.freeutils.homeautomation.R;
import com.freeutils.homeautomation.model.Device;
import com.freeutils.homeautomation.network.ApiCallback;
import com.freeutils.homeautomation.network.dto.OtaStatusResponse;
import com.freeutils.homeautomation.repository.AuthRepository;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.OtaRepository;
import com.freeutils.homeautomation.util.SessionManager;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Home screen: device cards with four switches, firmware version and OTA controls. */
public class HomeFragment extends Fragment implements DeviceAdapter.DeviceActionListener {

    private SessionManager sessionManager;
    private DeviceRepository deviceRepository;
    private AuthRepository authRepository;
    private OtaRepository otaRepository;
    private DeviceAdapter adapter;
    private TextView emptyView;
    private View progress;
    private SwipeRefreshLayout swipeRefresh;
    private final Map<Long, OtaStatusResponse> otaStatuses = new HashMap<>();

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
        otaRepository = new OtaRepository(sessionManager);

        emptyView = view.findViewById(R.id.textEmpty);
        progress = view.findViewById(R.id.progress);
        swipeRefresh = view.findViewById(R.id.swipeRefresh);

        RecyclerView recyclerView = view.findViewById(R.id.recyclerDevices);
        recyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new DeviceAdapter(this);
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
        deviceRepository.getDevices(new ApiCallback<List<Device>>() {
            @Override
            public void onSuccess(List<Device> result) {
                if (!isAdded()) return;
                showLoading(false);
                adapter.setDevices(result);
                boolean empty = result == null || result.isEmpty();
                emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
                loadOtaUpdates();
            }

            @Override
            public void onError(String message) {
                if (!isAdded()) return;
                showLoading(false);
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                // Keep existing list; show empty state only if we have nothing.
                emptyView.setVisibility(adapter.getItemCount() == 0 ? View.VISIBLE : View.GONE);
                loadOtaUpdates();
                if (isUnauthorized(message)) {
                    authRepository.logout();
                    navigateToLogin();
                }
            }
        });
    }

    private void loadOtaUpdates() {
        otaRepository.getUpdates(new ApiCallback<List<OtaStatusResponse>>() {
            @Override
            public void onSuccess(List<OtaStatusResponse> result) {
                if (!isAdded()) return;
                otaStatuses.clear();
                if (result != null) {
                    for (OtaStatusResponse status : result) {
                        otaStatuses.put(status.getDeviceDbId(), status);
                    }
                }
                adapter.setOtaStatuses(result);
            }

            @Override
            public void onError(String message) {
                if (!isAdded()) return;
                if (isUnauthorized(message)) {
                    authRepository.logout();
                    navigateToLogin();
                }
                // Device controls remain usable; OTA indicators simply stay hidden.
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

    @Override
    public void onToggle(Device device, int switchIndex, boolean isOn, DeviceAdapter.ToggleCallback callback) {
        String newStatus = device.statusWithSwitch(switchIndex, isOn);
        deviceRepository.updateStatus(device.getId(), newStatus, new ApiCallback<Device>() {
            @Override
            public void onSuccess(Device result) {
                callback.onComplete(true, result.getStatus());
            }

            @Override
            public void onError(String message) {
                if (isAdded()) {
                    Toast.makeText(requireContext(), "Failed to update switch: " + message, Toast.LENGTH_SHORT).show();
                }
                callback.onComplete(false, null);
                if (isUnauthorized(message)) {
                    authRepository.logout();
                    navigateToLogin();
                }
            }
        });
    }

    @Override
    public void onUpdate(Device device) {
        OtaStatusResponse status = otaStatuses.get(device.getId());
        if (status == null || status.getJobId() == null || !isAdded()) return;

        View dialogView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_ota_update, null);
        TextView installed = dialogView.findViewById(R.id.textOtaInstalledVersion);
        TextView available = dialogView.findViewById(R.id.textOtaAvailableVersion);
        TextView priority = dialogView.findViewById(R.id.textOtaPriority);
        TextView statusView = dialogView.findViewById(R.id.textOtaStatus);
        TextView failure = dialogView.findViewById(R.id.textOtaFailureReason);
        TextView notes = dialogView.findViewById(R.id.textOtaReleaseNotes);

        installed.setText(getString(R.string.ota_installed_version,
                valueOrUnknown(status.getInstalledFirmwareVersion(), device.getFirmwareVersion())));
        available.setText(getString(R.string.ota_available_version,
                valueOrUnknown(status.getAvailableVersion(), null)));
        priority.setText(getString(R.string.ota_priority,
                valueOrUnknown(status.getPriority(), null)));
        statusView.setText(getString(R.string.ota_status,
                valueOrUnknown(status.getStatus(), null)));
        notes.setText(status.getReleaseNotes() == null || status.getReleaseNotes().trim().isEmpty()
                ? getString(R.string.ota_no_notes)
                : status.getReleaseNotes());
        if (status.getFailureReason() == null || status.getFailureReason().trim().isEmpty()) {
            failure.setVisibility(View.GONE);
        } else {
            failure.setVisibility(View.VISIBLE);
            failure.setText(getString(R.string.ota_failure_reason, status.getFailureReason()));
        }

        String state = status.getStatus() == null ? "" : status.getStatus().toUpperCase(Locale.ROOT);
        boolean canApprove = "AVAILABLE".equals(state) || "CANCELLED".equals(state);
        boolean canPostpone = "AVAILABLE".equals(state);
        boolean canCancel = "AVAILABLE".equals(state) || "APPROVED".equals(state);

        AlertDialog.Builder builder = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.ota_dialog_title)
                .setView(dialogView)
                .setNeutralButton(R.string.ota_close, null);
        if (canCancel) {
            builder.setNegativeButton(R.string.cancel,
                    (dialog, which) -> sendOtaAction(device, status, null));
        }
        if (canPostpone) {
            builder.setNegativeButton(R.string.ota_later,
                    (dialog, which) -> sendOtaAction(device, status, false));
        }
        if (canApprove) {
            builder.setPositiveButton(R.string.ota_approve,
                    (dialog, which) -> sendOtaAction(device, status, true));
        }
        builder.show();
    }

    private void sendOtaAction(Device device, OtaStatusResponse status, Boolean approve) {
        ApiCallback<Void> callback = new ApiCallback<Void>() {
            @Override
            public void onSuccess(Void result) {
                if (!isAdded()) return;
                String toast;
                if (approve == null) {
                    toast = getString(R.string.ota_cancelled_toast);
                } else if (approve) {
                    toast = getString(R.string.ota_approved_toast);
                } else {
                    toast = getString(R.string.ota_postponed_toast);
                }
                Toast.makeText(requireContext(), toast, Toast.LENGTH_LONG).show();
                loadOtaUpdates();
            }

            @Override
            public void onError(String message) {
                if (!isAdded()) return;
                Toast.makeText(requireContext(), getString(R.string.ota_action_failed, message), Toast.LENGTH_LONG).show();
                if (isUnauthorized(message)) {
                    authRepository.logout();
                    navigateToLogin();
                }
                loadOtaUpdates();
            }
        };
        if (approve == null) {
            otaRepository.cancel(device.getId(), status.getJobId(), callback);
        } else if (approve) {
            otaRepository.approve(device.getId(), status.getJobId(), callback);
        } else {
            otaRepository.postpone(device.getId(), status.getJobId(), callback);
        }
    }

    private static String valueOrUnknown(String value, String fallback) {
        if (value != null && !value.trim().isEmpty()) return value;
        if (fallback != null && !fallback.trim().isEmpty()) return fallback;
        return "unknown";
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
