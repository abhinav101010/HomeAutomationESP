package com.freeutils.homeautomation.ui;

import com.freeutils.homeautomation.model.Device;

/** Navigation callbacks shared by the drawer fragments. */
public interface MainNavigationHost {
    void openAddDevice();

    void openEditDevice(Device device);

    void navigateToLogin();
}
