package com.example.tvbrowser.core;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UpdatesTest {
    @Test public void versionsCompareByNumber() {
        assertTrue(Updates.newer("2.10.0", "2.9.1"));
        assertTrue(Updates.newer("2.2.1", "2.2"));
        assertTrue(Updates.newer("3", "2.9.9"));
        assertFalse(Updates.newer("2.2.0", "2.2.0"));
        assertFalse(Updates.newer("2.2", "2.2.0"));
        assertFalse(Updates.newer("0", "2.2.0"));
        assertFalse(Updates.newer("nonsense", "2.2.0"));
        assertTrue(Updates.newer(Updates.plain("V2.3.0-beta"), "2.2.0"));
    }

    @Test public void codesAreLongAndDifferent() {
        assertTrue(Phone.newCode().matches("[a-z2-9]{8}"));
        assertFalse(Phone.newCode().equals(Phone.newCode()));
    }
}
