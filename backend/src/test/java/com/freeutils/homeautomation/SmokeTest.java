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
}
