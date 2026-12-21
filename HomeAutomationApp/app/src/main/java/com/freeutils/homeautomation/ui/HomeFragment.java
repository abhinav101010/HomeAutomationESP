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
import com.freeutils.homeautomation.repository.AuthRepository;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.util.SessionManager;

import java.util.List;

/** Home screen: device cards with four relay switches. */
public class HomeFragment extends Fragment implements DeviceAdapter.DeviceActionListener {

    private SessionManager sessionManager;
    private DeviceRepository deviceRepository;
    private AuthRepository authRepository;
    private DeviceAdapter adapter;
    private TextView emptyView;
    private View progress;
    private SwipeRefreshLayout swipeRefresh;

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
            }

            @Override
            public void onError(String message) {
                if (!isAdded()) return;
                showLoading(false);
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                // Keep existing list; show empty state only if we have nothing.
                emptyView.setVisibility(adapter.getItemCount() == 0 ? View.VISIBLE : View.GONE);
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
    public void onToggle(Device device, int switchIndex, boolean isOn, DeviceAdapter.ToggleCallback callback) {
        // Send relay command via backend -> Netty -> ESP. Do not mark state changed until device reports status.
        deviceRepository.sendRelayCommand(device.getId(), switchIndex + 1, isOn, new ApiCallback<String>() {
            @Override
            public void onSuccess(String result) {
                if (isAdded()) {
                    Toast.makeText(requireContext(),
                            result == null ? "Command sent." : result,
                            Toast.LENGTH_SHORT).show();
                }
                // Revert optimistic toggle; actual state will refresh from backend device status.
                callback.onComplete(false, null);
                loadDevices();
            }

            @Override
            public void onError(String message) {
                if (isAdded()) {
                    Toast.makeText(requireContext(), "Failed to send command: " + message, Toast.LENGTH_LONG).show();
                }
                callback.onComplete(false, null);
                if (isUnauthorized(message)) {
                    authRepository.logout();
                    navigateToLogin();
                } else {
                    loadDevices();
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