package myau.render.character.preview;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertArrayEquals;

public class CharacterPreviewTest {
    @Test public void swordIdleSelectionMatchesLiveSwordOnlyBehavior() {
        assertEquals("swordIdle", CharacterPreview.selectedClip("auto", "diamond_sword"));
        assertEquals("swordIdle", CharacterPreview.selectedClip("idle", "diamond_sword"));
        assertEquals("idle", CharacterPreview.selectedClip("auto", "apple"));
        assertEquals("idle", CharacterPreview.selectedClip("idle", "empty"));
        assertEquals("walk", CharacterPreview.selectedClip("walk", "diamond_sword"));
    }

    @Test public void springWarmupAlwaysReplaysItsFullWindowBeforeTheRequestedTime() {
        double[] atZero = CharacterPreview.warmupTimes(0, 2);
        double[] later = CharacterPreview.warmupTimes(.5, 2);
        assertEquals(61, atZero.length);
        assertEquals(61, later.length);
        assertEquals(-2, atZero[0], 0);
        assertEquals(0, atZero[60], 0);
        assertEquals(-1.5, later[0], 0);
        assertEquals(.5, later[60], 0);
        assertEquals(1.0 / 30.0, atZero[1] - atZero[0], 1e-12);
        assertArrayEquals(new double[]{1.25}, CharacterPreview.warmupTimes(1.25, 0), 0);
    }
}
