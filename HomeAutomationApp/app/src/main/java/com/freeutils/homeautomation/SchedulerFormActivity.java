package com.freeutils.homeautomation;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.freeutils.homeautomation.model.Device;
import com.freeutils.homeautomation.model.Scheduler;
import com.freeutils.homeautomation.model.SchedulerDevice;
import com.freeutils.homeautomation.network.ApiCallback;
import com.freeutils.homeautomation.network.dto.SchedulerRequest;
import com.freeutils.homeautomation.repository.DeviceRepository;
import com.freeutils.homeautomation.repository.SchedulerRepository;
import com.freeutils.homeautomation.util.EdgeToEdgeHelper;
import com.freeutils.homeautomation.util.SessionManager;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.textfield.TextInputEditText;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

import com.freeutils.homeautomation.util.AppTime;

/** Reusable add/edit scheduler form. */
public class SchedulerFormActivity extends AppCompatActivity {

    public static final String EXTRA_SCHEDULER = "extra_scheduler";

    private TextInputEditText inputName;
    private MaterialButton btnPickTime;
    private MaterialButton btnPickDate;
    private MaterialButton btnSelectDevices;
    private MaterialButton btnSave;
    private TextView textSelectedDevices;
    private TextView textTimezone;
    private TextView textTitle;
    private View progress;
    private ChipGroup chipGroupDays;
    private SwitchMaterial switchEnabled;
    private final SwitchMaterial[] relaySwitches = new SwitchMaterial[4];

    private SchedulerRepository schedulerRepository;
    private DeviceRepository deviceRepository;
    private Scheduler existingScheduler;

    private final Set<Long> selectedDeviceIds = new LinkedHashSet<>();
    private final java.util.Map<Long, String> deviceNameById = new java.util.HashMap<>();
    private String selectedDate;
    private String selectedTime = "07:00:00";
    private boolean dirty;
    private boolean loading;
    private OnBackPressedCallback backCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_scheduler_form);
        EdgeToEdgeHelper.apply(this, findViewById(R.id.schedulerFormRoot));

        SessionManager sessionManager = new SessionManager(this);
        schedulerRepository = new SchedulerRepository(sessionManager);
        deviceRepository = new DeviceRepository(sessionManager);

        textTitle = findViewById(R.id.textTitle);
        inputName = findViewById(R.id.inputSchedulerName);
        btnPickTime = findViewById(R.id.btnPickTime);
        btnPickDate = findViewById(R.id.btnPickDate);
        btnSelectDevices = findViewById(R.id.btnSelectDevices);
        btnSave = findViewById(R.id.btnSave);
        textSelectedDevices = findViewById(R.id.textSelectedDevices);
        textTimezone = findViewById(R.id.textTimezone);
        progress = findViewById(R.id.progress);
        chipGroupDays = findViewById(R.id.chipGroupDays);
        switchEnabled = findViewById(R.id.switchEnabled);
        relaySwitches[0] = findViewById(R.id.switchRelay1);
        relaySwitches[1] = findViewById(R.id.switchRelay2);
        relaySwitches[2] = findViewById(R.id.switchRelay3);
        relaySwitches[3] = findViewById(R.id.switchRelay4);

        setupDayChips();

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            existingScheduler = getIntent().getSerializableExtra(EXTRA_SCHEDULER, Scheduler.class);
        } else {
            Object extra = getIntent().getSerializableExtra(EXTRA_SCHEDULER);
            if (extra instanceof Scheduler) {
                existingScheduler = (Scheduler) extra;
            }
        }

        prefill();
        bindListeners();

        // Populate device names so selected devices render by name (edit + create).
        deviceRepository.getDevices(new ApiCallback<List<Device>>() {
            @Override
            public void onSuccess(List<Device> result) {
                if (isFinishing()) return;
                if (result == null) return;
                for (Device d : result) {
                    deviceNameById.put(d.getId(), d.getName() == null ? "Device " + d.getId() : d.getName());
                }
                updateSelectedDevicesLabel();
            }

            @Override
            public void onError(String message) {
                // Non-fatal: labels fall back to "Device <id>".
            }
        });

        backCallback = new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (dirty && !loading) {
                    new MaterialAlertDialogBuilder(SchedulerFormActivity.this)
                            .setTitle(R.string.discard_changes_title)
                            .setMessage(R.string.discard_changes_message)
                            .setNegativeButton(R.string.cancel, null)
                            .setPositiveButton(R.string.discard, (d, w) -> finish())
                            .show();
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                    setEnabled(true);
                }
            }
        };
        getOnBackPressedDispatcher().addCallback(this, backCallback);
    }

    @Override
    protected void onDestroy() {
        if (backCallback != null) {
            backCallback.setEnabled(false);
        }
        super.onDestroy();
    }

    private void prefill() {
        if (existingScheduler != null) {
            textTitle.setText(R.string.edit_scheduler);
            btnSave.setText(R.string.save_scheduler);
            inputName.setText(existingScheduler.getName());
            selectedTime = existingScheduler.getTime() != null ? existingScheduler.getTime() : "07:00:00";
            selectedDate = existingScheduler.getDate();
            updateTimeButton();
            updateDateButtonVisibility();

            String repeat = existingScheduler.getRepeatType();
            if ("WEEKLY".equals(repeat)) {
                ((android.widget.RadioButton) findViewById(R.id.rbRepeatWeekly)).setChecked(true);
            } else if ("CUSTOM".equals(repeat)) {
                ((android.widget.RadioButton) findViewById(R.id.rbRepeatCustom)).setChecked(true);
            } else if ("ONCE".equals(repeat)) {
                ((android.widget.RadioButton) findViewById(R.id.rbRepeatOnce)).setChecked(true);
            } else {
                ((android.widget.RadioButton) findViewById(R.id.rbRepeatDaily)).setChecked(true);
            }
            for (Integer day : existingScheduler.getRepeatDays()) {
                if (day != null && day >= 1 && day <= 7) {
                    checkDayChip(day);
                }
            }
            String states = existingScheduler.getRelayStates();
            if (states != null && states.length() == 4) {
                for (int i = 0; i < 4; i++) {
                    relaySwitches[i].setChecked(states.charAt(i) == '1');
                }
            }
            switchEnabled.setChecked(existingScheduler.isEnabled());

            String tz = existingScheduler.getTimezone();
            textTimezone.setText(getString(R.string.timezone_label,
                    (tz != null && !tz.isEmpty()) ? tz : AppTime.ZONE_ID));

            if (existingScheduler.getDevices() != null) {
                for (SchedulerDevice device : existingScheduler.getDevices()) {
                    selectedDeviceIds.add(device.getId());
                }
            }
            updateSelectedDevicesLabel();
        } else {
            textTitle.setText(R.string.add_scheduler);
            btnSave.setText(R.string.save_scheduler);
            ((android.widget.RadioButton) findViewById(R.id.rbRepeatDaily)).setChecked(true);
            Calendar calendar = AppTime.nowIst();
            calendar.add(Calendar.DAY_OF_MONTH, 1);
            selectedDate = formatIsoDate(calendar);
            selectedTime = "07:00:00";
            updateTimeButton();
            updateDateButtonVisibility();
            textTimezone.setText(getString(R.string.timezone_label, AppTime.ZONE_ID));
            updateSelectedDevicesLabel();
        }

        updateTimeButton();
        updateDateButtonVisibility();
    }

    private void bindListeners() {
        inputName.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                dirty = true;
            }

            @Override
            public void afterTextChanged(Editable s) { }
        });

        ((android.widget.RadioGroup) findViewById(R.id.radioRepeat)).setOnCheckedChangeListener((group, checkedId) -> {
            dirty = true;
            updateDateButtonVisibility();
            if (checkedId == R.id.rbRepeatOnce) {
                ensureDateForOnce();
                btnPickDate.setText(formatDateDisplay(selectedDate));
            }
        });

        btnPickTime.setOnClickListener(v -> {
            Calendar nowIst = AppTime.nowIst();
            int hour = nowIst.get(Calendar.HOUR_OF_DAY);
            int minute = nowIst.get(Calendar.MINUTE);
            if (selectedTime != null && selectedTime.length() >= 5) {
                String[] parts = selectedTime.split(":");
                try {
                    hour = Integer.parseInt(parts[0]);
                    minute = Integer.parseInt(parts[1]);
                } catch (NumberFormatException ignored) { }
            }
            new TimePickerDialog(this, (view, h, m) -> {
                selectedTime = String.format(Locale.US, "%02d:%02d:00", h, m);
                updateTimeButton();
                dirty = true;
            }, hour, minute, false).show(); // 12-hour picker with AM/PM
        });

        btnPickDate.setOnClickListener(v -> {
            Calendar calendar = AppTime.nowIst();
            int year = calendar.get(Calendar.YEAR);
            int month = calendar.get(Calendar.MONTH);
            int day = calendar.get(Calendar.DAY_OF_MONTH);
            if (selectedDate != null && selectedDate.length() >= 10) {
                String[] parts = selectedDate.split("-");
                try {
                    year = Integer.parseInt(parts[0]);
                    month = Integer.parseInt(parts[1]) - 1;
                    day = Integer.parseInt(parts[2]);
                } catch (NumberFormatException ignored) { }
            }
            new DatePickerDialog(this, (view, y, m, d) -> {
                selectedDate = String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d);
                btnPickDate.setText(formatDateDisplay(selectedDate));
                dirty = true;
            }, year, month, day).show();
        });

        btnSelectDevices.setOnClickListener(v -> showDeviceSelector());

        switchEnabled.setOnCheckedChangeListener((buttonView, isChecked) -> dirty = true);
        for (SwitchMaterial relay : relaySwitches) {
            relay.setOnCheckedChangeListener((buttonView, isChecked) -> dirty = true);
        }

        btnSave.setOnClickListener(v -> submit());
    }

    private LinearLayout repeatDaysContainer() {
        return findViewById(R.id.repeatDaysContainer);
    }

    private void setupDayChips() {
        String[] names = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
        chipGroupDays.removeAllViews();
        for (int i = 0; i < names.length; i++) {
            Chip chip = new Chip(this);
            chip.setText(names[i]);
            chip.setCheckable(true);
            chip.setChecked(false);
            chip.setClickable(true);
            chip.setCloseIconVisible(false);
            chipGroupDays.addView(chip);
        }
    }

    private void checkDayChip(int day) {
        for (int i = 0; i < chipGroupDays.getChildCount(); i++) {
            View child = chipGroupDays.getChildAt(i);
            if (child instanceof Chip) {
                ((Chip) child).setChecked(day == i + 1);
            }
        }
    }

    private List<Integer> getSelectedDays() {
        List<Integer> days = new ArrayList<>();
        for (int i = 0; i < chipGroupDays.getChildCount(); i++) {
            View child = chipGroupDays.getChildAt(i);
            if (child instanceof Chip && ((Chip) child).isChecked()) {
                days.add(i + 1);
            }
        }
        return days;
    }

    private void updateTimeButton() {
        btnPickTime.setText(AppTime.formatTimeDisplay(selectedTime));
    }

    private void updateDateButtonVisibility() {
        boolean once = isRepeatOnce();
        boolean custom = isWeeklyOrCustom();
        btnPickDate.setVisibility(once ? View.VISIBLE : View.GONE);
        repeatDaysContainer().setVisibility(custom ? View.VISIBLE : View.GONE);
        if (once) {
            btnPickDate.setText(formatDateDisplay(selectedDate));
        }
    }

    private boolean isWeeklyOrCustom() {
        int id = ((android.widget.RadioGroup) findViewById(R.id.radioRepeat)).getCheckedRadioButtonId();
        return id == R.id.rbRepeatWeekly || id == R.id.rbRepeatCustom;
    }

    private void ensureDateForOnce() {
        if (selectedDate == null || selectedDate.isEmpty()) {
            Calendar calendar = AppTime.nowIst();
            // Default to today in IST; if time already passed, backend/create validation will catch it.
            // Use today so "8:00 AM" means today 8:00 AM IST unless already past.
            selectedDate = formatIsoDate(calendar);
        }
    }

    private boolean isRepeatOnce() {
        return ((RadioButton) findViewById(R.id.rbRepeatOnce)).isChecked();
    }

    private void updateSelectedDevicesLabel() {
        if (selectedDeviceIds.isEmpty()) {
            textSelectedDevices.setText(R.string.no_devices_selected);
            return;
        }
        List<String> names = new ArrayList<>();
        for (Long id : selectedDeviceIds) {
            String name = deviceNameById.get(id);
            names.add(name != null ? name : ("Device " + id));
        }
        textSelectedDevices.setText(android.text.TextUtils.join(", ", names));
    }

    private void showDeviceSelector() {
        View view = getLayoutInflater().inflate(R.layout.dialog_device_selector, null, false);
        LinearLayout container = view.findViewById(R.id.containerDeviceChecks);
        TextView emptyText = view.findViewById(R.id.textDeviceEmpty);
        View deviceProgress = view.findViewById(R.id.dialogDeviceProgress);
        MaterialButton btnSelectAll = view.findViewById(R.id.btnSelectAll);
        MaterialButton btnDeselectAll = view.findViewById(R.id.btnDeselectAll);

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.select_devices)
                .setView(view)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.done, (dialog, which) -> {
                    selectedDeviceIds.clear();
                    for (int i = 0; i < container.getChildCount(); i++) {
                        View child = container.getChildAt(i);
                        if (child instanceof CheckBox && ((CheckBox) child).isChecked()) {
                            Object tag = child.getTag();
                            if (tag instanceof Long) {
                                selectedDeviceIds.add((Long) tag);
                            }
                        }
                    }
                    updateSelectedDevicesLabel();
                    dirty = true;
                });

        builder.show();

        btnSelectAll.setOnClickListener(v -> checkAll(container, true));
        btnDeselectAll.setOnClickListener(v -> checkAll(container, false));

        // Loading state: show spinner, hide list/empty until the API responds.
        container.setVisibility(View.GONE);
        emptyText.setVisibility(View.GONE);
        deviceProgress.setVisibility(View.VISIBLE);

        deviceRepository.getDevices(new ApiCallback<List<Device>>() {
            @Override
            public void onSuccess(List<Device> result) {
                if (isFinishing()) return;
                deviceProgress.setVisibility(View.GONE);
                container.setVisibility(View.VISIBLE);
                container.removeAllViews();
                if (result == null) result = new ArrayList<>();
                for (Device device : result) {
                    deviceNameById.put(device.getId(),
                            device.getName() == null ? "Device " + device.getId() : device.getName());
                }
                boolean any = !result.isEmpty();
                emptyText.setVisibility(any ? View.GONE : View.VISIBLE);
                if (!any) {
                    emptyText.setText(R.string.no_devices_available);
                }
                for (Device device : result) {
                    CheckBox checkBox = new CheckBox(SchedulerFormActivity.this);
                    checkBox.setTag(device.getId());
                    String label = device.getName() == null ? "Device " + device.getId() : device.getName();
                    if (device.getUniqueId() != null) {
                        label += " (" + device.getUniqueId() + ")";
                    }
                    if (!device.isOnline()) {
                        label += " \u2014 offline";
                    }
                    checkBox.setText(label);
                    checkBox.setChecked(selectedDeviceIds.contains(device.getId()));
                    container.addView(checkBox);
                }
                updateSelectedDevicesLabel();
            }

            @Override
            public void onError(String message) {
                if (isFinishing()) return;
                deviceProgress.setVisibility(View.GONE);
                container.setVisibility(View.GONE);
                emptyText.setText(message);
                emptyText.setVisibility(View.VISIBLE);
            }
        });
    }

    private void checkAll(LinearLayout container, boolean checked) {
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child instanceof CheckBox) {
                ((CheckBox) child).setChecked(checked);
            }
        }
    }

    private void submit() {
        if (loading) return;

        String name = inputName.getText() == null ? "" : inputName.getText().toString().trim();
        if (name.isEmpty()) {
            inputName.setError(getString(R.string.scheduler_name_required));
            inputName.requestFocus();
            return;
        }
        if (isRepeatOnce() && (selectedDate == null || selectedDate.isEmpty())) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.add_scheduler)
                    .setMessage(R.string.date_required)
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return;
        }
        String type = repeatType();
        if (!"ONCE".equals(type) && !"DAILY".equals(type) && getSelectedDays().isEmpty()) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.add_scheduler)
                    .setMessage(R.string.repeat_days_required)
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return;
        }
        if (selectedDeviceIds.isEmpty()) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.add_scheduler)
                    .setMessage(R.string.devices_required)
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return;
        }

        if ("ONCE".equals(type) && AppTime.isPastInIst(selectedDate, selectedTime)) {
            Toast.makeText(this, R.string.one_time_past_error, Toast.LENGTH_SHORT).show();
            return;
        }

        SchedulerRequest request = new SchedulerRequest();
        request.setName(name);
        request.setTime(selectedTime);
        request.setTimezone(currentTimezone());
        request.setRepeatType(repeatType());
        request.setRelayStates(buildRelayStates());
        request.setDeviceIds(new ArrayList<>(selectedDeviceIds));
        request.setEnabled(switchEnabled.isChecked());
        if ("ONCE".equals(request.getRepeatType())) {
            request.setDate(selectedDate);
            request.setRepeatDays(null);
        } else if ("WEEKLY".equals(request.getRepeatType()) || "CUSTOM".equals(request.getRepeatType())) {
            request.setDate(null);
            request.setRepeatDays(getSelectedDays());
        } else {
            request.setDate(null);
            request.setRepeatDays(null);
        }

        loading = true;
        setSavingEnabled(false);
        progress.setVisibility(View.VISIBLE);

        if (existingScheduler != null) {
            schedulerRepository.updateScheduler(existingScheduler.getId(), request,
                    new ApiCallback<Scheduler>() {
                        @Override
                        public void onSuccess(Scheduler result) {
                            finishWithSave();
                        }

                        @Override
                        public void onError(String message) {
                            loading = false;
                            setSavingEnabled(true);
                            progress.setVisibility(View.GONE);
                            showLongToast(message);
                        }
                    });
        } else {
            schedulerRepository.createScheduler(request, new ApiCallback<Scheduler>() {
                @Override
                public void onSuccess(Scheduler result) {
                    finishWithSave();
                }

                @Override
                public void onError(String message) {
                    loading = false;
                    setSavingEnabled(true);
                    progress.setVisibility(View.GONE);
                    showLongToast(message);
                }
            });
        }
    }

    private String currentTimezone() {
        if (existingScheduler != null && existingScheduler.getTimezone() != null
                && !existingScheduler.getTimezone().isEmpty()) {
            return existingScheduler.getTimezone();
        }
        return AppTime.ZONE_ID;
    }

    private String repeatType() {
        if (isRepeatOnce()) return "ONCE";
        if (((RadioButton) findViewById(R.id.rbRepeatWeekly)).isChecked()) return "WEEKLY";
        if (((RadioButton) findViewById(R.id.rbRepeatCustom)).isChecked()) return "CUSTOM";
        return "DAILY";
    }

    private String buildRelayStates() {
        StringBuilder sb = new StringBuilder(4);
        for (SwitchMaterial relay : relaySwitches) {
            sb.append(relay.isChecked() ? '1' : '0');
        }
        return sb.toString();
    }

    private void finishWithSave() {
        loading = false;
        Toast.makeText(this, R.string.scheduler_saved, Toast.LENGTH_SHORT).show();
        setResult(RESULT_OK);
        finish();
    }

    private void setSavingEnabled(boolean enabled) {
        btnSave.setEnabled(enabled);
    }

    private void showLongToast(String message) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show();
    }

    private String formatIsoDate(Calendar calendar) {
        return AppTime.formatIsoDate(calendar);
    }

    private String formatDateDisplay(String isoDate) {
        return AppTime.formatDateDisplay(isoDate);
    }
}