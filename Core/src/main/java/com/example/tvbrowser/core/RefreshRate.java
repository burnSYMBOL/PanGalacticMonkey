package com.example.tvbrowser.core;

/** Finds the TV's refresh rate that shows each frame of a video for the same time. */
public final class RefreshRate {
    /** Counting frames for a few seconds is about this exact, so 23.976 and 24 are not told apart. */
    private static final float NEAR = 0.015f;

    private RefreshRate() {}

    /** The place in {@code rates} to change to, or -1 to leave the TV as it is. */
    public static int pick(float fps, float current, float[] rates) {
        if (!(fps > 10 && fps < 125) || fits(fps, current)) return -1;
        int best = -1;
        for (int i = 0; i < rates.length; i++) {
            if (fits(fps, rates[i]) && (best < 0 || rates[i] > rates[best])) best = i;
        }
        return best;
    }

    private static boolean fits(float fps, float rate) {
        int times = Math.round(rate / fps);
        return times >= 1 && Math.abs(rate / fps / times - 1) < NEAR;
    }
}
