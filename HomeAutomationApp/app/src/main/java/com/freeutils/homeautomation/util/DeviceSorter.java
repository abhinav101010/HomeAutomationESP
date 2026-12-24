package com.freeutils.homeautomation.util;

import com.freeutils.homeautomation.model.Device;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Local UI-side sorting for the Home device list.
 *
 * <p>Pinned devices always precede unpinned devices. The selected A-Z / Z-A direction
 * applies independently to each group, using a case-insensitive name comparison.
 * Null or empty names sort last. Sorting is stable: ties are broken by device ID so
 * equal names never jump around.
 */
public final class DeviceSorter {

    private DeviceSorter() {
    }

    public static List<Device> sort(List<Device> devices, Set<String> pinnedIds, boolean descending) {
        List<Device> pinned = new ArrayList<>();
        List<Device> unpinned = new ArrayList<>();
        if (devices != null) {
            for (Device device : devices) {
                if (device == null) continue;
                boolean isPinned = pinnedIds != null && pinnedIds.contains(String.valueOf(device.getId()));
                device.setPinned(isPinned);
                if (isPinned) {
                    pinned.add(device);
                } else {
                    unpinned.add(device);
                }
            }
        }

        Comparator<Device> comparator = comparator(descending);
        // List.sort uses TimSort (stable); ID tie-break keeps equal names deterministic.
        pinned.sort(comparator);
        unpinned.sort(comparator);

        List<Device> sorted = new ArrayList<>(pinned.size() + unpinned.size());
        sorted.addAll(pinned);
        sorted.addAll(unpinned);
        return sorted;
    }

    public static Comparator<Device> comparator(boolean descending) {
        Comparator<String> nameOrder = String.CASE_INSENSITIVE_ORDER;
        if (descending) {
            nameOrder = nameOrder.reversed();
        }
        return Comparator.<Device, Boolean>comparing(d -> safeName(d).isEmpty())
                .thenComparing(DeviceSorter::safeName, nameOrder)
                .thenComparingLong(Device::getId);
    }

    private static String safeName(Device device) {
        String name = device == null ? null : device.getName();
        return name == null ? "" : name.trim();
    }
}
