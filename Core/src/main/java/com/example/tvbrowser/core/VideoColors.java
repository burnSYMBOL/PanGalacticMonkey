package com.example.tvbrowser.core;

import android.os.Build;

import java.util.regex.Pattern;

/**
 * Videos that come out blue, faces most of all. Fire TV updates PS7713/5462 and /5463 (December 2026) make the
 * graphics chip of the first Fire TV Stick 4K Max swap a video's two color channels. It hits apps that draw video
 * themselves, as Gecko does. The setting swaps them back: Chunky inside its engine (EngineColors), at no cost, and Slim
 * with a filter on the page (colors.js), which costs frames, so there it is off until the person turns it on.
 */
public final class VideoColors {
    /** Written PS7713/5462 on screen, and PS7713.5462N inside Android's own names. */
    private static final Pattern FAULTY = Pattern.compile("PS7713\\D{0,3}546[23](?!\\d)");

    private VideoColors() {}

    public static boolean deviceSwapsThem() {
        return swaps(Build.MODEL, Build.DISPLAY + ' ' + Build.VERSION.INCREMENTAL + ' ' + Build.FINGERPRINT);
    }

    /** The same sums as in colors.js, the way Android's ColorMatrix wants them. */
    public static float[] matrix() {
        double kr = 0.2126, kb = 0.0722, kg = 1 - kr - kb; // BT.709
        double[] y = {kr, kg, kb};
        double[] cb = {-kr / (2 - 2 * kb), -kg / (2 - 2 * kb), 0.5};
        double[] cr = {0.5, -kg / (2 - 2 * kr), -kb / (2 - 2 * kr)};
        double[][] by = {{2 - 2 * kr, 0}, {-2 * kr * (1 - kr) / kg, -2 * kb * (1 - kb) / kg}, {0, 2 - 2 * kb}};
        float[] m = new float[20];
        for (int row = 0; row < 3; row++) {
            for (int i = 0; i < 3; i++) m[row * 5 + i] = (float) (y[i] + by[row][0] * cb[i] + by[row][1] * cr[i]);
        }
        m[18] = 1;
        return m;
    }

    static boolean swaps(String model, String builds) {
        return "AFTKA".equals(model) && FAULTY.matcher(builds).find();
    }
}
