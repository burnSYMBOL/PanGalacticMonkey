package com.example.tvbrowser.core;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class RefreshRateTest {
    private static final float[] TV = {60, 59.94f, 50, 24, 23.976f};

    @Test
    public void changesOnlyWhenFramesWouldBeUneven() {
        assertEquals(3, RefreshRate.pick(23.9f, 60, TV));
        assertEquals(2, RefreshRate.pick(25, 60, TV));
        assertEquals(-1, RefreshRate.pick(29.97f, 60, TV));
        assertEquals(-1, RefreshRate.pick(30, 59.94f, TV));
        assertEquals(-1, RefreshRate.pick(24, 24, TV));
        assertEquals(0, RefreshRate.pick(30, 24, TV));
    }

    @Test
    public void leavesTheTvAloneWhenNothingFits() {
        assertEquals(-1, RefreshRate.pick(24, 60, new float[] {60}));
        assertEquals(-1, RefreshRate.pick(Float.NaN, 60, TV));
        assertEquals(-1, RefreshRate.pick(0, 60, TV));
    }
}
