package com.freeutils.homeautomation;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBarDrawerToggle;
import androidx.appcompat.app.AppCompatActivity;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.freeutils.homeautomation.model.Device;
import com.freeutils.homeautomation.repository.AuthRepository;
import com.freeutils.homeautomation.ui.AllDevicesFragment;
import com.freeutils.homeautomation.ui.HomeFragment;
import com.freeutils.homeautomation.ui.MainNavigationHost;
import com.freeutils.homeautomation.ui.SchedulerFragment;
import com.freeutils.homeautomation.util.EdgeToEdgeHelper;
import com.freeutils.homeautomation.util.SessionManager;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.navigation.NavigationView;

/** Single host for the drawer, Home and All Devices screens. */
public class HomeActivity extends AppCompatActivity implements MainNavigationHost,
        NavigationView.OnNavigationItemSelectedListener {

    private static final String TAG_HOME = "home";
    private static final String TAG_ALL_DEVICES = "all_devices";
    private static final String TAG_SCHEDULERS = "schedulers";

    private SessionManager sessionManager;
    private AuthRepository authRepository;
    private DrawerLayout drawerLayout;
    private NavigationView navigationView;
    private MaterialToolbar toolbar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sessionManager = new SessionManager(this);
        if (!sessionManager.isLoggedIn()) {
            navigateToLogin();
            return;
        }

        setContentView(R.layout.activity_home);

        drawerLayout = findViewById(R.id.drawerLayout);
        navigationView = findViewById(R.id.navigationView);
        toolbar = findViewById(R.id.toolbar);
        EdgeToEdgeHelper.applyWithToolbar(this, findViewById(R.id.homeRoot), toolbar);
        setSupportActionBar(toolbar);

        authRepository = new AuthRepository(sessionManager);

        ActionBarDrawerToggle toggle = new ActionBarDrawerToggle(
                this, drawerLayout, toolbar,
                R.string.navigation_drawer_open, R.string.navigation_drawer_close);
        drawerLayout.addDrawerListener(toggle);
        toggle.syncState();
        navigationView.setNavigationItemSelectedListener(this);

        // Style the destructive Delete Account drawer item distinctly.
        android.view.MenuItem deleteAccountItem = navigationView.getMenu().findItem(R.id.nav_delete_account);
        if (deleteAccountItem != null) {
            int destructiveRed = androidx.core.content.ContextCompat.getColor(this, R.color.chip_offline_bg);
            android.text.SpannableString redTitle =
                    new android.text.SpannableString(getString(R.string.delete_account));
            redTitle.setSpan(new android.text.style.ForegroundColorSpan(destructiveRed),
                    0, redTitle.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            deleteAccountItem.setTitle(redTitle);
        }

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (drawerLayout.isDrawerOpen(Gravity.START)) {
                    drawerLayout.closeDrawer(Gravity.START);
                    return;
                }
                // Let the FragmentManager back stack / default back handling run.
                setEnabled(false);
                getOnBackPressedDispatcher().onBackPressed();
                setEnabled(true);
            }
        });

        getSupportFragmentManager().addOnBackStackChangedListener(this::syncDrawerSelection);

        if (getSupportFragmentManager().findFragmentById(R.id.contentFrame) == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.contentFrame, new HomeFragment(), TAG_HOME)
                    .commitNow();
        }
        toolbar.setTitle(R.string.home);
        navigationView.setCheckedItem(R.id.nav_home);
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull android.view.MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.nav_home) {
            showHome();
        } else if (id == R.id.nav_all_devices) {
            showAllDevices();
        } else if (id == R.id.nav_schedulers) {
            showSchedulers();
        } else if (id == R.id.nav_add_device) {
            openAddDevice();
        } else if (id == R.id.nav_change_password) {
            startActivity(new Intent(this, ChangePasswordActivity.class));
        } else if (id == R.id.nav_delete_account) {
            startActivity(new Intent(this, DeleteAccountActivity.class));
        } else if (id == R.id.nav_logout) {
            authRepository.logout();
            navigateToLogin();
        }
        drawerLayout.closeDrawer(Gravity.START);
        return true;
    }

    private void showHome() {
        FragmentManager fm = getSupportFragmentManager();
        Fragment current = fm.findFragmentById(R.id.contentFrame);
        if (!(current instanceof HomeFragment)) {
            fm.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
            fm.beginTransaction()
                    .replace(R.id.contentFrame, new HomeFragment(), TAG_HOME)
                    .commit();
        }
        toolbar.setTitle(R.string.home);
        navigationView.setCheckedItem(R.id.nav_home);
    }

    private void showAllDevices() {
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.contentFrame);
        if (current instanceof AllDevicesFragment) {
            return;
        }
        getSupportFragmentManager().beginTransaction()
                .replace(R.id.contentFrame, new AllDevicesFragment(), TAG_ALL_DEVICES)
                .addToBackStack(TAG_ALL_DEVICES)
                .commit();
        toolbar.setTitle(R.string.all_devices);
        navigationView.setCheckedItem(R.id.nav_all_devices);
    }

    private void showSchedulers() {
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.contentFrame);
        if (current instanceof SchedulerFragment) {
            return;
        }
        getSupportFragmentManager().beginTransaction()
                .replace(R.id.contentFrame, new SchedulerFragment(), TAG_SCHEDULERS)
                .addToBackStack(TAG_SCHEDULERS)
                .commit();
        toolbar.setTitle(R.string.schedulers);
        navigationView.setCheckedItem(R.id.nav_schedulers);
    }

    private void syncDrawerSelection() {
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.contentFrame);
        if (current instanceof AllDevicesFragment) {
            toolbar.setTitle(R.string.all_devices);
            navigationView.setCheckedItem(R.id.nav_all_devices);
        } else if (current instanceof SchedulerFragment) {
            toolbar.setTitle(R.string.schedulers);
            navigationView.setCheckedItem(R.id.nav_schedulers);
        } else {
            toolbar.setTitle(R.string.home);
            navigationView.setCheckedItem(R.id.nav_home);
        }
    }

    @Override
    public void openAddDevice() {
        startActivity(new Intent(this, DeviceFormActivity.class));
    }

    @Override
    public void openEditDevice(Device device) {
        Intent intent = new Intent(this, DeviceFormActivity.class);
        intent.putExtra(DeviceFormActivity.EXTRA_DEVICE, device);
        startActivity(intent);
    }

    @Override
    public void navigateToLogin() {
        Intent intent = new Intent(this, LoginActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
