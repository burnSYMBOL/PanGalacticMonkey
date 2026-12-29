package com.example.tvbrowser.core;

import android.os.Build;

import java.util.regex.Pattern;

/**
 * Videos that come out blue, faces most of all. Fire TV updates PS7713/5462 and /5463 (December 2026) make the
 * graphics chip of the first Fire TV Stick 4K Max swap a video's two color channels. It hits apps that draw video
 * themselves, as Gecko does. The setting swaps them back, with colors.js.
 */
public final class VideoColors {
    /** Written PS7713/5462 on screen, and PS7713.5462N inside Android's own names. */
    private static final Pattern FAULTY = Pattern.compile("PS7713\\D{0,3}546[23](?!\\d)");

    private VideoColors() {}

    public static boolean deviceSwapsThem() {
        return swaps(Build.MODEL, Build.DISPLAY + ' ' + Build.VERSION.INCREMENTAL + ' ' + Build.FINGERPRINT);
    }

    static boolean swaps(String model, String builds) {
        return "AFTKA".equals(model) && FAULTY.matcher(builds).find();
    }
}
