package myau.render.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UiSoundsTest {
    @Test
    public void cuesMapToFiniteNonPositionalSoundDefinitionsAndHonorMute() {
        for (UiSounds.Cue cue : UiSounds.Cue.values()) {
            UiSounds.SoundSpec sound = UiSounds.definition(cue, 20);
            assertTrue(sound.event().startsWith("ui."));
            assertTrue(Float.isFinite(sound.volume()));
            assertTrue(Float.isFinite(sound.pitch()));
            assertTrue(sound.volume() > 0.0F && sound.volume() <= 1.0F);
            assertTrue(sound.pitch() >= 0.9F && sound.pitch() <= 1.1F);
        }

        assertEquals(0.0F, UiSounds.definition(UiSounds.Cue.TAP, 0).volume(), 0.0F);
        assertEquals(1.0F, UiSounds.definition(UiSounds.Cue.TAP, 100).volume(), 0.0F);
        assertEquals("ui.toggle", UiSounds.definition(UiSounds.Cue.ON, 20).event());
        assertEquals("ui.toggle", UiSounds.definition(UiSounds.Cue.OFF, 20).event());
        assertEquals("ui.panel", UiSounds.definition(UiSounds.Cue.OPEN, 20).event());
        assertEquals("ui.panel", UiSounds.definition(UiSounds.Cue.CLOSE, 20).event());
    }
}
