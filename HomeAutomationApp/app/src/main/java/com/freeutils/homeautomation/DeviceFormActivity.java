package com.freeutils.homeautomation;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.freeutils.homeautomation.model.Device;
import com.freeutils.homeautomation.network.ApiCallback;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.util.EdgeToEdgeHelper;
import com.freeutils.homeautomation.util.SessionManager;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;

public class DeviceFormActivity extends AppCompatActivity {

    public static final String EXTRA_DEVICE = "extra_device";

    private TextInputEditText inputName;
    private TextInputEditText inputUniqueId;
    private TextInputEditText inputSsid;
    private TextInputEditText inputWifiPassword;
    private View progress;
    private MaterialButton btnSave;

    private DeviceRepository deviceRepository;
    private Device existingDevice;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_device_form);
        EdgeToEdgeHelper.apply(this, findViewById(R.id.deviceFormRoot));

        SessionManager sessionManager = new SessionManager(this);
        deviceRepository = new DeviceRepository(sessionManager);

        TextView title = findViewById(R.id.textTitle);
        inputName = findViewById(R.id.inputDeviceName);
        inputUniqueId = findViewById(R.id.inputDeviceId);
        inputSsid = findViewById(R.id.inputSsid);
        inputWifiPassword = findViewById(R.id.inputWifiPassword);
        progress = findViewById(R.id.progress);
        btnSave = findViewById(R.id.btnSave);

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            existingDevice = getIntent().getSerializableExtra(EXTRA_DEVICE, Device.class);
        } else {
            Object extra = getIntent().getSerializableExtra(EXTRA_DEVICE);
            if (extra instanceof Device) {
                existingDevice = (Device) extra;
            }
        }

        if (existingDevice != null) {
            title.setText(R.string.edit_device);
            btnSave.setText(R.string.save_changes);
            inputName.setText(existingDevice.getName());
            inputUniqueId.setText(existingDevice.getUniqueId());
            inputSsid.setText(existingDevice.getSsid());
            // Prefill existing Wi-Fi password (masked by default; eye icon can reveal).
            if (existingDevice.getWifiPassword() != null) {
                inputWifiPassword.setText(existingDevice.getWifiPassword());
            }
            inputUniqueId.setEnabled(true);
        } else {
            title.setText(R.string.add_device);
            btnSave.setText(R.string.add_device);
        }

        btnSave.setOnClickListener(v -> submit());
    }

    private void submit() {
        String name = textOf(inputName);
        String uniqueId = textOf(inputUniqueId);
        String ssid = textOf(inputSsid);
        String wifiPassword = textOf(inputWifiPassword);

        if (TextUtils.isEmpty(name)) { inputName.setError("Device name is required"); inputName.requestFocus(); return; }
        if (TextUtils.isEmpty(uniqueId)) { inputUniqueId.setError("Device ID is required"); inputUniqueId.requestFocus(); return; }
        if (TextUtils.isEmpty(ssid)) { inputSsid.setError("Wi-Fi SSID is required"); inputSsid.requestFocus(); return; }
        if (TextUtils.isEmpty(wifiPassword)) { inputWifiPassword.setError("Wi-Fi password is required"); inputWifiPassword.requestFocus(); return; }

        setLoading(true);
        if (existingDevice == null) {
            deviceRepository.addDevice(name, uniqueId, ssid, wifiPassword, new ApiCallback<Device>() {
                @Override
                public void onSuccess(Device result) {
                    setLoading(false);
                    Toast.makeText(DeviceFormActivity.this, "Device added", Toast.LENGTH_SHORT).show();
                    finish();
                }

                @Override
                public void onError(String message) {
                    setLoading(false);
                    Toast.makeText(DeviceFormActivity.this, message, Toast.LENGTH_LONG).show();
                }
            });
        } else {
            deviceRepository.updateDevice(existingDevice.getId(), name, uniqueId, ssid, wifiPassword, new ApiCallback<Device>() {
                @Override
                public void onSuccess(Device result) {
                    setLoading(false);
                    Toast.makeText(DeviceFormActivity.this, "Device updated", Toast.LENGTH_SHORT).show();
                    finish();
                }

                @Override
                public void onError(String message) {
                    setLoading(false);
                    Toast.makeText(DeviceFormActivity.this, message, Toast.LENGTH_LONG).show();
                }
            });
        }
    }

    private void setLoading(boolean loading) {
        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        btnSave.setEnabled(!loading);
    }

    private String textOf(TextInputEditText editText) {
        return editText.getText() == null ? "" : editText.getText().toString().trim();
    }
}
