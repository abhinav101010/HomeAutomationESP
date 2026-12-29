package com.freeutils.homeautomation.util;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Centralized app time helpers.
 * <p>
 * All user-facing scheduler times use Indian Standard Time (Asia/Kolkata, UTC+05:30)
 * regardless of the device's default timezone. Backend timestamps are UTC instants
 * (ISO-8601, e.g. 2026-01-05T03:30:00Z) and are converted for display only.
 */
public final class AppTime {

    public static final String ZONE_ID = "Asia/Kolkata";
    private static final TimeZone IST = TimeZone.getTimeZone(ZONE_ID);

    private AppTime() {
    }

    public static TimeZone ist() {
        return IST;
    }

    /** Calendar initialized to "now" in IST. */
    public static Calendar nowIst() {
        return Calendar.getInstance(IST);
    }

    /** Today's date in IST as yyyy-MM-dd. */
    public static String todayIstIsoDate() {
        return formatIsoDate(nowIst());
    }

    /** Current time in IST as HH:mm:ss. */
    public static String nowIstIsoTime() {
        Calendar c = nowIst();
        return String.format(Locale.US, "%02d:%02d:00",
                c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    public static String formatIsoDate(Calendar calendar) {
        return String.format(Locale.US, "%04d-%02d-%02d",
                calendar.get(Calendar.YEAR),
                calendar.get(Calendar.MONTH) + 1,
                calendar.get(Calendar.DAY_OF_MONTH));
    }

    /** Format an ISO date (yyyy-MM-dd) for display. */
    public static String formatDateDisplay(String isoDate) {
        if (isoDate == null || isoDate.length() < 10) return isoDate == null ? "-" : isoDate;
        try {
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            in.setTimeZone(IST); // date-only; interpret in IST to avoid day shift
            Date d = in.parse(isoDate.substring(0, 10));
            SimpleDateFormat out = new SimpleDateFormat("MMM d, yyyy", Locale.getDefault());
            out.setTimeZone(IST);
            return d == null ? isoDate : out.format(d);
        } catch (ParseException e) {
            return isoDate;
        }
    }

    /** Format an HH:mm[:ss] wall-clock time as 12-hour with AM/PM (e.g. 08:30 AM). */
    public static String formatTimeDisplay(String value) {
        if (value == null || value.length() < 5) return "--:--";
        try {
            int hour = Integer.parseInt(value.substring(0, 2));
            int minute = Integer.parseInt(value.substring(3, 5));
            String ampm = hour >= 12 ? "PM" : "AM";
            int h12 = hour % 12;
            if (h12 == 0) h12 = 12;
            return String.format(Locale.US, "%02d:%02d %s", h12, minute, ampm);
        } catch (Exception e) {
            return value.substring(0, 5);
        }
    }

    /**
     * Convert a backend UTC ISO-8601 instant to an IST display string.
     * Accepts formats like "2026-01-05T03:30:00Z" or "2026-01-05 03:30:00".
     */
    public static String formatUtcInstantForDisplay(String iso) {
        if (iso == null || iso.isEmpty()) return "-";
        Date parsed = parseUtcInstant(iso);
        if (parsed == null) {
            // Fallback: show raw value without lying about timezone
            return iso.replace('T', ' ').replace("Z", "").trim();
        }
        SimpleDateFormat out = new SimpleDateFormat("MMM d, yyyy, hh:mm a", Locale.US);
        out.setTimeZone(IST);
        return out.format(parsed) + " IST";
    }

    /**
     * Parse a UTC instant string from the backend. Returns null if unparseable.
     */
    public static Date parseUtcInstant(String iso) {
        if (iso == null || iso.isEmpty()) return null;
        String s = iso.trim();
        // Normalize: allow space separator
        s = s.replace(' ', 'T');
        // Try common backend formats
        String[] patterns = {
                "yyyy-MM-dd'T'HH:mm:ss.SSSX",
                "yyyy-MM-dd'T'HH:mm:ssX",
                "yyyy-MM-dd'T'HH:mmX",
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm:ss",
                "yyyy-MM-dd'T'HH:mm"
        };
        for (String p : patterns) {
            try {
                SimpleDateFormat in = new SimpleDateFormat(p, Locale.US);
                // Backend sends UTC instants; patterns with X/embedded Z also resolve to UTC.
                in.setTimeZone(TimeZone.getTimeZone("UTC"));
                in.setLenient(false);
                Date d = in.parse(s);
                if (d != null) return d;
            } catch (ParseException ignored) {
                // try next
            }
        }
        return null;
    }

    /**
     * Returns true if the given local date+time in IST has already passed relative to now in IST.
     * dateIso: yyyy-MM-dd, time: HH:mm or HH:mm:ss
     */
    public static boolean isPastInIst(String dateIso, String time) {
        if (dateIso == null || time == null) return false;
        try {
            String normalizedTime = time.length() == 5 ? time + ":00" : time;
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
            fmt.setTimeZone(IST);
            fmt.setLenient(false);
            Date candidate = fmt.parse(dateIso.substring(0, 10) + " " + normalizedTime.substring(0, 8));
            if (candidate == null) return false;
            return candidate.before(nowIst().getTime());
        } catch (Exception e) {
            return false;
        }
    }
}
