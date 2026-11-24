package myau.render.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class UiTooltipGroupTest {
    private static final long T0 = 5_000_000_000L, DWELL = UiTooltip.DELAY_NANOS;

    private static void hover(UiTooltipGroup group, String id, long now) {
        group.label(id, id.toUpperCase(java.util.Locale.ROOT), 100, 100, true);
        group.update(now, UiMotion.Mode.FULL);
    }

    private static long show(UiTooltipGroup group, String id, long now) {
        hover(group, id, now);
        hover(group, id, now + DWELL);
        hover(group, id, now + DWELL + 100_000_000L);
        return now + DWELL + 100_000_000L;
    }

    @Test public void switchingTriggersKeepsTheFirstCalloutFadingOnItsOwnClock() {
        UiTooltipGroup group = new UiTooltipGroup();
        long now = show(group, "first", T0);
        assertEquals(1, group.alpha("first"), 0);
        assertTrue(group.visible());

        // The pointer moves on: the first callout is still fully visible, the second only starts its dwell.
        hover(group, "second", now);
        assertEquals(1, group.alpha("first"), 0);
        assertEquals(0, group.alpha("second"), 0);

        // The first finishes its own 80 ms fade-out; the second is still dwelling.
        hover(group, "second", now + 81_000_000L);
        assertEquals(0, group.alpha("first"), 0);
        assertEquals(0, group.alpha("second"), 0);
        assertFalse("nothing left to draw once the last callout settles", group.visible());

        // The second appears with its own timings, unaffected by the first.
        hover(group, "second", now + DWELL);
        hover(group, "second", now + DWELL + 100_000_000L);
        assertEquals(1, group.alpha("second"), 0);
    }

    @Test public void bothCalloutsCanBeVisibleAtOnce() {
        UiTooltipGroup group = new UiTooltipGroup();
        long now = show(group, "first", T0);
        // Re-hover the second trigger before the first has faded: the first is mid-fade.
        hover(group, "second", now);
        hover(group, "second", now + 40_000_000L);
        float first = group.alpha("first");
        assertTrue("first callout is still fading", first > 0 && first < 1);
        assertEquals(0, group.alpha("second"), 0);
    }

    @Test public void offModeSettlesInstantlyAndResetDropsEveryCallout() {
        UiTooltipGroup group = new UiTooltipGroup();
        group.label("first", "First", 100, 100, true);
        group.update(T0, UiMotion.Mode.OFF);
        group.label("first", "First", 100, 100, true);
        group.update(T0 + DWELL, UiMotion.Mode.OFF);
        assertEquals(1, group.alpha("first"), 0);
        group.label("second", "Second", 100, 100, true);
        group.update(T0 + DWELL + 1, UiMotion.Mode.OFF);
        assertEquals(0, group.alpha("first"), 0);
        assertEquals(0, group.alpha("second"), 0);
        group.label("second", "Second", 100, 100, true);
        group.update(T0 + DWELL + 1 + DWELL, UiMotion.Mode.OFF);
        assertEquals(1, group.alpha("second"), 0);
        group.reset();
        assertEquals(0, group.alpha("second"), 0);
        assertFalse(group.visible());
    }
}
