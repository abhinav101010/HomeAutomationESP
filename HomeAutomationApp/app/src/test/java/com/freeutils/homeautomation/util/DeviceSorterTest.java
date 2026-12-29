package com.freeutils.homeautomation.util;

import com.freeutils.homeautomation.model.Device;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Local UI sorting tests for the Home device list (no Android runtime needed). */
public class DeviceSorterTest {

    private static Device device(long id, String name) {
        return new Device(id, name, "unique-" + id, "ssid-" + id, "0100");
    }

    private static List<String> names(List<Device> devices) {
        List<String> result = new java.util.ArrayList<>();
        for (Device d : devices) {
            result.add(d.getName() == null ? "<null>" : d.getName());
        }
        return result;
    }

    private static Set<String> pinnedIds(long... ids) {
        Set<String> set = new HashSet<>();
        for (long id : ids) {
            set.add(String.valueOf(id));
        }
        return set;
    }

    @Test
    public void ascendingAppliesCaseInsensitiveAlphabeticalOrder() {
        List<Device> input = Arrays.asList(
                device(1, "office"), device(2, "Living Room"),
                device(3, "BEDROOM"), device(4, "Kitchen"));

        List<Device> sorted = DeviceSorter.sort(input, Collections.emptySet(), false);

        assertEquals(Arrays.asList("BEDROOM", "Kitchen", "Living Room", "office"),
                names(sorted));
        assertFalse(sorted.get(0).isPinned());
    }

    @Test
    public void descendingAppliesReverseCaseInsensitiveAlphabeticalOrder() {
        List<Device> input = Arrays.asList(
                device(1, "Bedroom"), device(2, "Kitchen"),
                device(3, "Living Room"), device(4, "Office"));

        List<Device> sorted = DeviceSorter.sort(input, Collections.emptySet(), true);

        assertEquals(Arrays.asList("Office", "Living Room", "Kitchen", "Bedroom"),
                names(sorted));
    }

    @Test
    public void pinnedAlwaysAboveUnpinnedAndBothGroupsShareDirection() {
        List<Device> input = Arrays.asList(
                device(1, "Office"), device(2, "Bedroom"),
                device(3, "Kitchen"), device(4, "Living Room"));
        Set<String> pinned = pinnedIds(1, 2);

        List<Device> asc = DeviceSorter.sort(input, pinned, false);
        assertEquals(Arrays.asList("Bedroom", "Office", "Kitchen", "Living Room"),
                names(asc));
        assertTrue(asc.get(0).isPinned());
        assertTrue(asc.get(1).isPinned());
        assertFalse(asc.get(2).isPinned());
        assertFalse(asc.get(3).isPinned());

        List<Device> desc = DeviceSorter.sort(input, pinned, true);
        assertEquals(Arrays.asList("Office", "Bedroom", "Living Room", "Kitchen"),
                names(desc));
        assertTrue(desc.get(0).isPinned());
        assertTrue(desc.get(1).isPinned());
        assertFalse(desc.get(2).isPinned());
        assertFalse(desc.get(3).isPinned());
    }

    @Test
    public void pinAndUnpinImmediatelyMoveDeviceBetweenSections() {
        List<Device> input = Arrays.asList(
                device(1, "Bedroom"), device(2, "Kitchen"), device(3, "Office"));

        List<Device> afterPin = DeviceSorter.sort(input, pinnedIds(3), false);
        assertEquals(Arrays.asList("Office", "Bedroom", "Kitchen"), names(afterPin));

        List<Device> afterUnpin = DeviceSorter.sort(afterPin, Collections.emptySet(), false);
        assertEquals(Arrays.asList("Bedroom", "Kitchen", "Office"), names(afterUnpin));
        assertFalse(afterUnpin.get(2).isPinned());
    }

    @Test
    public void nullAndEmptyNamesAreHandledSafely() {
        List<Device> input = Arrays.asList(
                device(1, null), device(2, ""), device(3, "  Kitchen  "), device(4, "Bedroom"));

        List<Device> asc = DeviceSorter.sort(input, Collections.emptySet(), false);
        assertEquals(4, asc.size());
        assertEquals("Bedroom", asc.get(0).getName());
        assertEquals("  Kitchen  ", asc.get(1).getName());
        assertTrue(asc.get(2).getName() == null || asc.get(2).getName().isEmpty());
        assertTrue(asc.get(3).getName() == null || asc.get(3).getName().isEmpty());

        // Blank names stay at the end in both directions.
        List<Device> desc = DeviceSorter.sort(input, Collections.emptySet(), true);
        assertEquals(4, desc.size());
        assertEquals("  Kitchen  ", desc.get(0).getName());
        assertEquals("Bedroom", desc.get(1).getName());
        assertTrue(desc.get(2).getName() == null || desc.get(2).getName().isEmpty());
        assertTrue(desc.get(3).getName() == null || desc.get(3).getName().isEmpty());
    }

    @Test
    public void identicalNamesAreOrderedDeterministicallyById() {
        List<Device> input = Arrays.asList(
                device(9, "Office"), device(2, "office"), device(5, "OFFICE"));

        List<Device> asc = DeviceSorter.sort(input, Collections.emptySet(), false);
        assertEquals(2L, asc.get(0).getId());
        assertEquals(5L, asc.get(1).getId());
        assertEquals(9L, asc.get(2).getId());

        // ID tie-break is stable across direction changes so equal names never jump around.
        List<Device> desc = DeviceSorter.sort(input, Collections.emptySet(), true);
        assertEquals(2L, desc.get(0).getId());
        assertEquals(5L, desc.get(1).getId());
        assertEquals(9L, desc.get(2).getId());
    }

    @Test
    public void deviceSnapshotsPreserveIndependentPinnedStateForDiffUtil() {
        Device original = device(7, "Office");
        Device beforePin = original.copy();
        original.setPinned(true);
        Device afterPin = original.copy();

        assertFalse(beforePin.isPinned());
        assertTrue(afterPin.isPinned());
        assertEquals(beforePin.getId(), afterPin.getId());
        assertEquals(beforePin.getStatus(), afterPin.getStatus());
        assertEquals(beforePin.getName(), afterPin.getName());
    }

    @Test
    public void nullInputReturnsEmptyListAndStatusIsPreserved() {
        assertTrue(DeviceSorter.sort(null, null, false).isEmpty());

        Device d = device(1, "Bedroom");
        List<Device> sorted = DeviceSorter.sort(Collections.singletonList(d), null, true);
        assertEquals(1, sorted.size());
        assertEquals("0100", sorted.get(0).getStatus());
    }
}
