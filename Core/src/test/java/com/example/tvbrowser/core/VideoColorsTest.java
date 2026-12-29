package com.example.tvbrowser.core;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class VideoColorsTest {
    @Test
    public void onlyTheFaultyUpdatesOfThatStick() {
        assertTrue(VideoColors.swaps("AFTKA", "PS7713/5462"));
        assertTrue(VideoColors.swaps("AFTKA", "PS7713.5463N 0027 Amazon/kara/kara:9/PS7713.5463N/0027:user/amz-p,release-keys"));
        assertFalse(VideoColors.swaps("AFTKA", "PS7713/5443"));
        assertFalse(VideoColors.swaps("AFTKA", "PS7713/54620"));
        assertFalse(VideoColors.swaps("AFTKRT", "PS7713/5462"));
    }

    @Test
    public void swappingTwiceChangesNothingAndGrayStaysGray() {
        float[] m = VideoColors.matrix(), start = {200, 120, 40};
        float[] back = apply(m, apply(m, start)), gray = apply(m, new float[] {90, 90, 90});
        for (int i = 0; i < 3; i++) {
            org.junit.Assert.assertEquals(start[i], back[i], 0.01);
            org.junit.Assert.assertEquals(90, gray[i], 0.01);
        }
    }

    private static float[] apply(float[] m, float[] c) {
        float[] out = new float[3];
        for (int r = 0; r < 3; r++) out[r] = m[r * 5] * c[0] + m[r * 5 + 1] * c[1] + m[r * 5 + 2] * c[2];
        return out;
    }
}
