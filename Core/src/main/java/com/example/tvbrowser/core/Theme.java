package com.example.tvbrowser.core;

import java.util.Locale;

/** The colour arithmetic behind themes: whatever accent is picked, text on it and in it stays readable. */
public final class Theme {
    public static final int DEFAULT_ACCENT = 0xFF6FCF87;

    /** The default until 3.2.0, which was very bright. Whoever still has it gets the softer one. */
    static int current(int accent) { return accent == 0xFF3DFF71 ? DEFAULT_ACCENT : accent; }

    static final String[] NAMES = {"Monkey green", "Blue", "Sky", "Teal", "Purple", "Pink", "Red", "Orange", "Yellow", "White"};
    static final int[] ACCENTS = {DEFAULT_ACCENT, 0xFF4C8DFF, 0xFF5AC8FA, 0xFF2DD4BF, 0xFFB07CFF, 0xFFFF6FB5, 0xFFFF5C5C,
            0xFFFF9F2E, 0xFFFFD83D, 0xFFFFFFFF};

    private Theme() {}

    static double luminance(int c) {
        return 0.2126 * linear(c >> 16 & 255) + 0.7152 * linear(c >> 8 & 255) + 0.0722 * linear(c & 255);
    }

    private static double linear(int v) {
        double s = v / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    /** 1 for the same brightness, 21 for black on white. */
    public static double contrast(int a, int b) {
        double x = luminance(a), y = luminance(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    /** Black or white, whichever is easier to read on this colour. */
    public static int inkOn(int c) {
        return contrast(c, 0xFF000000) >= contrast(c, 0xFFFFFFFF) ? 0xFF000000 : 0xFFFFFFFF;
    }

    /** The colour itself, moved towards black or white only as far as this contrast needs. */
    public static int readable(int c, int background, double wanted) {
        int to = inkOn(background);
        for (int step = 0; step < 20; step++) {
            int m = mix(c, to, step / 20f);
            if (contrast(m, background) >= wanted) return m;
        }
        return to;
    }

    /** The colour itself, moved only as far as needed to stand out as a highlight next to these. */
    public static int visible(int c, int... backgrounds) {
        int to = inkOn(backgrounds[0]);
        for (int step = 0; step < 20; step++) {
            int m = mix(c, to, step / 20f);
            boolean clear = true;
            for (int b : backgrounds) clear &= distance(m, b) >= 120;
            if (clear) return m;
        }
        return to;
    }

    static double distance(int a, int b) {
        int r = (a >> 16 & 255) - (b >> 16 & 255), g = (a >> 8 & 255) - (b >> 8 & 255), l = (a & 255) - (b & 255);
        return Math.sqrt(r * r + g * g + l * l);
    }

    /** For the outline around links, on pages that may be white or black. */
    static int outline(int c) { return visible(visible(c, 0xFFFFFFFF), 0xFF000000); }

    public static int mix(int a, int b, float part) {
        int out = 0xFF;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int x = a >> shift & 255, y = b >> shift & 255;
            out = out << 8 | Math.round(x + (y - x) * part);
        }
        return out;
    }

    static String code(int c) { return String.format(Locale.ROOT, "#%06X", c & 0xFFFFFF); }

    /** Reads #RGB or #RRGGBB, with or without the #. Returns null for anything else. */
    static Integer parse(String s) {
        String h = s.trim().replaceFirst("^#", "");
        if (h.matches("[0-9a-fA-F]{3}")) h = h.replaceAll("(.)", "$1$1");
        return h.matches("[0-9a-fA-F]{6}") ? 0xFF000000 | Integer.parseInt(h, 16) : null;
    }

    static String nameOf(int accent) {
        for (int i = 0; i < ACCENTS.length; i++) if (ACCENTS[i] == accent) return NAMES[i];
        return code(accent);
    }
}
