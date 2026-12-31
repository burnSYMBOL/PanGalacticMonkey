package com.example.tvbrowser.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ThemeTest {
    @Test public void everyAccentStaysReadable() {
        for (int r = 0; r < 256; r += 15) for (int g = 0; g < 256; g += 15) for (int b = 0; b < 256; b += 15) {
            int c = 0xFF000000 | r << 16 | g << 8 | b;
            assertTrue(Theme.code(c), Theme.contrast(c, Theme.inkOn(c)) >= 4.5);
            for (int back : new int[]{0xFF000000, 0xFF141414, 0xFF1F1F1F, 0xFFFFFFFF, 0xFFF4F4F7, 0xFFE4E4EA})
                assertTrue(Theme.code(c), Theme.contrast(Theme.readable(c, back, 4.5), back) >= 4.5);
        }
    }

    @Test public void goodAccentsAreLeftAlone() {
        assertEquals(Theme.DEFAULT_ACCENT, Theme.readable(Theme.DEFAULT_ACCENT, 0xFF141414, 4.5));
        assertEquals("Monkey green", Theme.nameOf(Theme.DEFAULT_ACCENT));
        assertEquals(Theme.DEFAULT_ACCENT, Theme.current(0xFF3DFF71));
        assertEquals(0xFF4C8DFF, Theme.current(0xFF4C8DFF));
        assertEquals("#123456", Theme.nameOf(0xFF123456));
        assertEquals(Theme.NAMES.length, Theme.ACCENTS.length);
    }

    @Test public void theHighlightNeverDisappears() {
        for (int r = 0; r < 256; r += 15) for (int g = 0; g < 256; g += 15) for (int b = 0; b < 256; b += 15) {
            int c = 0xFF000000 | r << 16 | g << 8 | b;
            for (boolean light : new boolean[]{false, true}) {
                Ui.theme(light, c);
                for (int back : new int[]{Ui.row, Ui.button, Ui.panel, Ui.rowButton})
                    assertTrue(Theme.code(c) + light, Theme.distance(Ui.accent, back) >= 119);
                assertTrue(Theme.code(c), Theme.contrast(Ui.accent, Ui.onAccent) >= 4.5);
            }
            assertTrue(Theme.code(c), Theme.distance(Theme.outline(c), 0xFFFFFFFF) >= 110);
            assertTrue(Theme.code(c), Theme.distance(Theme.outline(c), 0xFF000000) >= 110);
        }
        Ui.theme(false, Theme.DEFAULT_ACCENT);
        assertEquals(Theme.DEFAULT_ACCENT, Ui.accent);
        Ui.theme(true, Theme.DEFAULT_ACCENT);
        assertEquals(Theme.DEFAULT_ACCENT, Ui.accent);
        Ui.theme(false, Theme.DEFAULT_ACCENT);
    }

    @Test public void codesAreRead() {
        assertEquals(Integer.valueOf(0xFFFF8800), Theme.parse(" #f80 "));
        assertEquals(Integer.valueOf(0xFF12AB34), Theme.parse("12ab34"));
        for (String bad : new String[]{"", "#", "12345", "green", "#12345g", "#1234567"}) assertNull(bad, Theme.parse(bad));
    }
}
