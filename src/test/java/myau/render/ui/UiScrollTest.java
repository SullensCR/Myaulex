package myau.render.ui;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class UiScrollTest {
    @Test public void wheelAccumulatesAndStaysBounded() {
        UiScroll scroll = new UiScroll();
        scroll.move(40, 100, UiMotion.Mode.FULL, 0);
        assertEquals(20, scroll.value(100, UiMotion.Mode.FULL, 60_000_000), .01f);
        scroll.move(80, 100, UiMotion.Mode.FULL, 60_000_000);
        assertEquals(100, scroll.value(100, UiMotion.Mode.FULL, 180_000_000), .01f);
        assertEquals(25, scroll.value(25, UiMotion.Mode.FULL, 180_000_000), .01f);
        scroll.snap(0, 25);
        assertEquals(0, scroll.value(25, UiMotion.Mode.FULL, 180_000_000), .01f);
    }

    @Test public void reducedMotionMovesImmediately() {
        UiScroll scroll = new UiScroll();
        scroll.move(40, 100, UiMotion.Mode.REDUCED, 0);
        assertEquals(40, scroll.value(100, UiMotion.Mode.REDUCED, 0), .01f);
    }
}
