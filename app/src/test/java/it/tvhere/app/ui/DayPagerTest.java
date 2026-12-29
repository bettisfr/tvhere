package it.tvhere.app.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class DayPagerTest {
    @Test public void aSlowDragChangesPagePastAThird() {
        assertEquals(1, DayPager.step(0, -400, 0, 1000, 2));
        assertEquals(-1, DayPager.step(0, 400, 0, 1000, 2));
        assertEquals(0, DayPager.step(0, -300, 0, 1000, 2));
    }

    @Test public void aFlickChangesPageAtOnce() {
        assertEquals(1, DayPager.step(0, -50, -1000, 1000, 2));
        assertEquals(-1, DayPager.step(0, 50, 1000, 1000, 2));
    }

    @Test public void aFlickBackStays() {
        assertEquals(0, DayPager.step(0, -600, 1000, 1000, 2));
        assertEquals(0, DayPager.step(0, 600, -1000, 1000, 2));
        assertEquals(0, DayPager.step(0, 0, 1000, 1000, 2));
    }

    @Test public void aFlickOnAGlidingPageGoesFurther() {
        assertEquals(1, DayPager.step(700, 100, -1000, 1000, 2));
        assertEquals(-1, DayPager.step(-700, -100, 1000, 1000, 2));
    }
}
