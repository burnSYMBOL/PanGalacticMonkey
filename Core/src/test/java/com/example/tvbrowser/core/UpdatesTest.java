package com.example.tvbrowser.core;

import static org.junit.Assert.assertEquals;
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

    @Test public void onlyRealChangesAreOffered() {
        String notes = "<img src=\"x\">\n<!-- changed ARM64-Chunky=3.4.1 Mobile-Slim=3.4.1 Slim=3.4.0 -->\nSlim=9.9.9";
        assertEquals("0", Updates.wanted("3.4.1", notes, "Slim", "3.4.0")); // only the number is new
        assertEquals("3.4.1", Updates.wanted("3.4.1", notes, "Slim", "3.3.1")); // skipped an earlier change
        assertEquals("3.4.1", Updates.wanted("3.4.1", notes, "Mobile-Slim", "3.4.0"));
        assertEquals("3.4.1", Updates.wanted("3.4.1", notes, "ARM64-Chunky", "3.4.0"));
        assertEquals("0", Updates.wanted("3.4.1", notes, "ARM64-Chunky", "3.4.1"));
        assertEquals("3.4.1", Updates.wanted("3.4.1", notes, "ARM32-Chunky", "3.4.0")); // not in the line
        assertEquals("3.4.1", Updates.wanted("3.4.1", "", "Slim", "3.4.0")); // no line, as in old releases
    }

    @Test public void codesAreLongAndDifferent() {
        assertTrue(Phone.newCode().matches("[a-z2-9]{8}"));
        assertFalse(Phone.newCode().equals(Phone.newCode()));
    }
}
