package myau.render.ui;

import static org.junit.Assert.*;
import org.junit.Test;

public class UiTooltipTest {
    private static final long T0 = 5_000_000_000L;
    private static final long DWELL = T0 + UiTooltip.DELAY_NANOS;

    @Test public void dwellsBeforeShowingThenFadesIn() {
        UiTooltip tooltip = new UiTooltip();
        assertEquals(0, tooltip.advance("hover", T0, UiMotion.Mode.FULL), 0);
        assertEquals(0, tooltip.advance("hover", DWELL - 1, UiMotion.Mode.FULL), 0);
        assertEquals(0, tooltip.advance("hover", DWELL, UiMotion.Mode.FULL), 0);
        float middle = tooltip.advance("hover", DWELL + 50_000_000L, UiMotion.Mode.FULL);
        assertTrue(middle > 0 && middle < 1);
        assertEquals(1, tooltip.advance("hover", DWELL + 100_000_000L, UiMotion.Mode.FULL), 0);
        assertTrue(tooltip.settled(DWELL + 100_000_000L));
    }

    @Test public void leavingFadesOutOverEightyMilliseconds() {
        UiTooltip tooltip = new UiTooltip();
        long shown = DWELL + 100_000_000L;
        assertEquals(0, tooltip.advance("hover", T0, UiMotion.Mode.FULL), 0);
        assertEquals(0, tooltip.advance("hover", DWELL, UiMotion.Mode.FULL), 0);
        assertEquals(1, tooltip.advance("hover", shown, UiMotion.Mode.FULL), 0);
        assertEquals(1, tooltip.advance(null, shown + 1_000_000L, UiMotion.Mode.FULL), 0);
        float middle = tooltip.advance(null, shown + 41_000_000L, UiMotion.Mode.FULL);
        assertTrue(middle > 0 && middle < 1);
        assertEquals(0, tooltip.advance(null, shown + 81_000_000L, UiMotion.Mode.FULL), 0);
    }

    @Test public void changingIdentityRestartsTheDwellFromTheCurrentValue() {
        UiTooltip tooltip = new UiTooltip();
        long shown = DWELL + 100_000_000L;
        assertEquals(0, tooltip.advance("a", T0, UiMotion.Mode.FULL), 0);
        assertEquals(0, tooltip.advance("a", DWELL, UiMotion.Mode.FULL), 0);
        assertEquals(1, tooltip.advance("a", shown, UiMotion.Mode.FULL), 0);
        assertEquals(1, tooltip.advance("b", shown, UiMotion.Mode.FULL), 0);
        assertEquals(0, tooltip.advance("b", shown + 81_000_000L, UiMotion.Mode.FULL), 0);
        assertEquals(0, tooltip.advance("b", shown + UiTooltip.DELAY_NANOS - 1, UiMotion.Mode.FULL), 0);
        assertEquals(0, tooltip.advance("b", shown + UiTooltip.DELAY_NANOS, UiMotion.Mode.FULL), 0);
        assertEquals(1, tooltip.advance("b", shown + UiTooltip.DELAY_NANOS + 100_000_000L, UiMotion.Mode.FULL), 0);
    }

    @Test public void offSettlesImmediatelyAndResetClearsTiming() {
        UiTooltip tooltip = new UiTooltip();
        assertEquals(0, tooltip.advance("hover", T0, UiMotion.Mode.OFF), 0);
        assertEquals(1, tooltip.advance("hover", DWELL, UiMotion.Mode.OFF), 0);
        assertEquals(0, tooltip.advance(null, DWELL + 1, UiMotion.Mode.OFF), 0);
        tooltip.advance("hover", T0 + 2_000_000_000L, UiMotion.Mode.FULL);
        tooltip.reset();
        assertEquals(0, tooltip.alpha(), 0);
        assertEquals(0, tooltip.advance("hover", T0 + 2_000_000_001L, UiMotion.Mode.FULL), 0);
    }
}
