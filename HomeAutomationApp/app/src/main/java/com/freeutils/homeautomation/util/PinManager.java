package com.freeutils.homeautomation.util;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/**
 * Persists per-user device pin state and pinned-device sort order using
 * SharedPreferences (local, app-side only). Nothing is sent to the server.
 *
 * <p>Pinned device IDs are stored as strings (not names) so renaming a device
 * never loses its pinned status. The sort order (ascending/descending by name)
 * applies independently to both the pinned and unpinned groups.
 */
public class PinManager {
    private static final String PREFS_NAME = "device_pins";
    private static final String KEY_PINNED_IDS = "pinned_device_ids";
    private static final String KEY_SORT_ORDER = "device_sort_order";

    public static final String SORT_ASC = "asc";
    public static final String SORT_DESC = "desc";

    private final SharedPreferences prefs;

    public PinManager(Context context) {
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    /** Returns true if the given device ID is currently pinned. */
    public boolean isPinned(long deviceId) {
        return getPinnedIds().contains(String.valueOf(deviceId));
    }

    /** Returns a copy of the pinned device ID set. */
    public Set<String> getPinnedIds() {
        return new HashSet<>(prefs.getStringSet(KEY_PINNED_IDS, new HashSet<>()));
    }

    /**
     * Pins or unpins a device by ID. Uses synchronous commit() so the caller can
     * detect a persistence failure and revert the UI rather than showing stale state.
     *
     * @return true if the new state was persisted successfully.
     */
    public boolean setPinned(long deviceId, boolean pinned) {
        try {
            Set<String> ids = new HashSet<>(getPinnedIds());
            String idStr = String.valueOf(deviceId);
            if (pinned) {
                ids.add(idStr);
            } else {
                ids.remove(idStr);
            }
            return prefs.edit().putStringSet(KEY_PINNED_IDS, ids).commit();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Toggles the pinned state of a device and returns the new state.
     *
     * @return the new pinned state, or null if persistence failed.
     */
    public Boolean toggle(long deviceId) {
        boolean next = !isPinned(deviceId);
        return setPinned(deviceId, next) ? next : null;
    }

    /** Removes all locally persisted pin and sort preferences (e.g. account deletion). */
    public void clearAll() {
        prefs.edit().clear().apply();
    }

    /** Returns the current sort direction: {@link #SORT_ASC} or {@link #SORT_DESC}. */
    public String getSortOrder() {
        return prefs.getString(KEY_SORT_ORDER, SORT_ASC);
    }

    /** Persists the sort direction. */
    public void setSortOrder(String order) {
        prefs.edit().putString(KEY_SORT_ORDER, order).apply();
    }

    /**
     * Removes pinned IDs for devices that no longer exist in the current list.
     * Call this after every successful device fetch so stale IDs are cleaned up.
     */
    public void cleanupStaleIds(Set<Long> currentDeviceIds) {
        Set<String> pinned = getPinnedIds();
        Set<String> toRemove = new HashSet<>();
        for (String id : pinned) {
            try {
                long idVal = Long.parseLong(id);
                if (!currentDeviceIds.contains(idVal)) {
                    toRemove.add(id);
                }
            } catch (NumberFormatException e) {
                toRemove.add(id);
            }
        }
        if (!toRemove.isEmpty()) {
            pinned.removeAll(toRemove);
            prefs.edit().putStringSet(KEY_PINNED_IDS, pinned).apply();
        }
    }
}
