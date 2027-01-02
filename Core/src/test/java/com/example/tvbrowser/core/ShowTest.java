package com.example.tvbrowser.core;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ShowTest {
    @Test public void picturesAreHalvedOnlyWhileTheyStaySharp() {
        assertEquals(2, Show.fit(4032, 3024, 1920));
        assertEquals(1, Show.fit(4032, 3024, 2100));
        assertEquals(1, Show.fit(1000, 800, 1920));
        assertEquals(4, Show.fit(3024, 8064, 1920));
        assertEquals(1, Show.fit(4000, 3000, 0));
    }

    @Test public void clockShowsHoursOnlyWhenThereAreAny() {
        assertEquals("0:07", Show.clock(7_900));
        assertEquals("12:05", Show.clock(725_000));
        assertEquals("1:02:03", Show.clock(3_723_000));
    }
}
