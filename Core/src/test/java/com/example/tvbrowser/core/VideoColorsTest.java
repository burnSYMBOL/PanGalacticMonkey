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
}
