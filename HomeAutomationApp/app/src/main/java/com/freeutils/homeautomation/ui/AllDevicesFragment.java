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
import com.freeutils.homeautomation.util.SessionManager;

import java.util.List;

/** All Devices screen: name-only rows with edit/delete actions. */
public class AllDevicesFragment extends Fragment implements AllDevicesAdapter.DeviceActionListener {

    private SessionManager sessionManager;
    private DeviceRepository deviceRepository;
    private AuthRepository authRepository;
    private AllDevicesAdapter adapter;
    private TextView emptyView;
    private TextView errorView;
    private View progress;
    private SwipeRefreshLayout swipeRefresh;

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

        emptyView = view.findViewById(R.id.textEmpty);
        errorView = view.findViewById(R.id.textError);
        progress = view.findViewById(R.id.progress);
        swipeRefresh = view.findViewById(R.id.swipeRefresh);
        swipeRefresh.setColorSchemeColors(
                ContextCompat.getColor(requireContext(), R.color.primary));

        RecyclerView recyclerView = view.findViewById(R.id.recyclerAllDevices);
        recyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new AllDevicesAdapter(this);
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
                adapter.setDevices(result);
                errorView.setVisibility(View.GONE);
                boolean empty = result == null || result.isEmpty();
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
