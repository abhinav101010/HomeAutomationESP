package com.freeutils.homeautomation.util;

import org.junit.Test;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Verifies IST timezone conversions and date/time helpers. */
public class AppTimeTest {

    @Test
    public void istZoneIsKolkata() {
        assertEquals("Asia/Kolkata", AppTime.ZONE_ID);
        assertEquals(5 * 60 * 60 * 1000 + 30 * 60 * 1000, AppTime.ist().getRawOffset());
    }

    @Test
    public void utcInstantConvertsToIstWithoutManualOffset() {
        // 2026-01-05T02:30:00Z == 2026-01-05 08:00 AM IST
        String display = AppTime.formatUtcInstantForDisplay("2026-01-05T02:30:00Z");
        assertTrue(display, display.contains("08:00 AM"));
        assertTrue(display, display.contains("IST"));
        assertTrue(display, display.contains("Jan 5, 2026"));
    }

    @Test
    public void utcInstantNearMidnightRollsToNextIstDay() {
        // 2026-01-05T18:30:00Z == 2026-01-06 00:00 IST
        String display = AppTime.formatUtcInstantForDisplay("2026-01-05T18:30:00Z");
        assertTrue(display, display.contains("Jan 6, 2026"));
        assertTrue(display, display.contains("12:00 AM"));
    }

    @Test
    public void timeAndDateDisplayIndependentOfDeviceTimezone() {
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            assertEquals("08:00 AM", AppTime.formatTimeDisplay("08:00:00"));
            assertTrue(AppTime.formatUtcInstantForDisplay("2026-01-05T02:30:00Z").contains("08:00 AM"));
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            assertEquals("08:00 AM", AppTime.formatTimeDisplay("08:00:00"));
            assertTrue(AppTime.formatUtcInstantForDisplay("2026-01-05T02:30:00Z").contains("08:00 AM"));
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    public void pastDetectionUsesIstNow() {
        Calendar ist = AppTime.nowIst();
        String today = AppTime.formatIsoDate(ist);
        int hour = ist.get(Calendar.HOUR_OF_DAY);
        int minute = ist.get(Calendar.MINUTE);
        // One minute ago in IST
        Calendar past = (Calendar) ist.clone();
        past.add(Calendar.MINUTE, -2);
        String pastTime = String.format(Locale.US, "%02d:%02d:00",
                past.get(Calendar.HOUR_OF_DAY), past.get(Calendar.MINUTE));
        assertTrue(AppTime.isPastInIst(AppTime.formatIsoDate(past), pastTime));

        Calendar y = AppTime.nowIst();
        y.add(Calendar.DAY_OF_MONTH, -1);
        assertTrue(AppTime.isPastInIst(AppTime.formatIsoDate(y), "23:59:00"));
        Calendar t = AppTime.nowIst();
        t.add(Calendar.DAY_OF_MONTH, 1);
        assertFalse(AppTime.isPastInIst(AppTime.formatIsoDate(t), "00:00:00"));
        assertFalse(today.isEmpty() || hour < 0 || minute < 0);
    }
}
