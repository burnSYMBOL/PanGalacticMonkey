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
}
