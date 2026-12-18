package com.freeutils.homeautomation;

import com.freeutils.homeautomation.util.SemanticVersion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SmokeTest {
    @Test
    void semanticVersionValidation() {
        assertTrue(SemanticVersion.isValid("1.2.0"));
        assertFalse(SemanticVersion.isValid("v1.2"));
        assertTrue(SemanticVersion.compare("1.2.0", "1.1.9") > 0);
        assertEquals(0, SemanticVersion.compare("1.2.0", "1.2.0"));
    }

    @Test
    void semanticVersionComparison() {
        // 1.0.0 vs 1.0.1: patch difference
        assertTrue(SemanticVersion.compare("1.0.0", "1.0.1") < 0);
        assertTrue(SemanticVersion.compare("1.0.1", "1.0.0") > 0);
        // 1.0.9 vs 1.0.10: numeric not lexicographic (10 > 9)
        assertTrue(SemanticVersion.compare("1.0.9", "1.0.10") < 0);
        assertTrue(SemanticVersion.compare("1.0.10", "1.0.9") > 0);
        // 1.9.0 vs 1.10.0: minor difference
        assertTrue(SemanticVersion.compare("1.9.0", "1.10.0") < 0);
        assertTrue(SemanticVersion.compare("1.10.0", "1.9.0") > 0);
        // Equal versions
        assertEquals(0, SemanticVersion.compare("1.0.0", "1.0.0"));
        assertEquals(0, SemanticVersion.compare("2.3.4", "2.3.4"));
        // Major difference
        assertTrue(SemanticVersion.compare("1.0.0", "2.0.0") < 0);
    }

    @Test
    void semanticVersionRejectsInvalid() {
        assertThrows(IllegalArgumentException.class,
                () -> SemanticVersion.compare(null, "1.0.0"));
        assertThrows(IllegalArgumentException.class,
                () -> SemanticVersion.compare("1.0.0", null));
        assertThrows(IllegalArgumentException.class,
                () -> SemanticVersion.compare("not-a-version", "1.0.0"));
        assertThrows(IllegalArgumentException.class,
                () -> SemanticVersion.compare("1.0.0", "v1.2"));
    }
}
