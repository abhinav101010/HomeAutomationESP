package com.freeutils.homeautomation.util;

public final class SemanticVersion {
    private SemanticVersion() {}

    private static final String PATTERN = "^(\\d+)\\.(\\d+)\\.(\\d+)$";

    public static boolean isValid(String version) {
        return version != null && version.matches(PATTERN);
    }

    /** Returns negative if a<b, 0 if equal, positive if a>b. */
    public static int compare(String a, String b) {
        if (!isValid(a) || !isValid(b)) {
            throw new IllegalArgumentException("Invalid semantic version: a='" + a + "', b='" + b + "'");
        }
        String[] left = a.split("\\.");
        String[] right = b.split("\\.");
        for (int i = 0; i < 3; i++) {
            int cmp = Long.compare(Long.parseLong(left[i]), Long.parseLong(right[i]));
            if (cmp != 0) return cmp;
        }
        return 0;
    }
}
