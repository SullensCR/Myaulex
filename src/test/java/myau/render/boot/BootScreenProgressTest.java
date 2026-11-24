package myau.render.boot;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class BootScreenProgressTest {
    @Test
    public void startupProgressTracksCompletedMilestones() {
        assertEquals(0, BootScreen.milestonePercent(0, 7));
        assertEquals(42, BootScreen.milestonePercent(3, 7));
        assertEquals(100, BootScreen.milestonePercent(7, 7));
        assertEquals(100, BootScreen.milestonePercent(9, 7));
    }

    @Test
    public void completionFadeUsesClampedSmoothMonotonicOpacity() {
        long full = BootScreen.fadeDurationNanos(false);
        long off = BootScreen.fadeDurationNanos(true);
        assertEquals(250_000_000L, full);
        assertEquals(0, off);
        assertEquals(1, BootScreen.fadeAlpha(-1, full), 0);
        assertEquals(1, BootScreen.fadeAlpha(0, full), 0);
        assertEquals(.5f, BootScreen.fadeAlpha(full / 2, full), .0001f);
        assertEquals(0, BootScreen.fadeAlpha(full, full), 0);
        assertEquals(0, BootScreen.fadeAlpha(0, off), 0);
    }

}
