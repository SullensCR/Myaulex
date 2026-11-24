package myau;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import myau.config.Config;
import org.junit.After;
import org.junit.Test;

public class ClientUiSettingsTest {
    @After
    public void cleanup() {
        Myau.shutdown();
    }

    @Test
    public void uiSettingsUseDefaultsAndRoundTripIndependentlyOfModuleProfiles() throws Exception {
        Path path = Files.createTempDirectory("myau-ui-settings-");
        Myau.initializeServices(path, Runnable::run);
        assertFalse(Myau.settings().reduceMotion.getValue());
        assertTrue(Myau.settings().uiSounds.getValue());
        assertEquals("DEFAULT", Myau.settings().uiSoundPack.getModeString());
        assertEquals(Integer.valueOf(20), Myau.settings().uiSoundVolume.getValue());
        assertEquals("Reduce motion", Myau.settings().reduceMotion.getDisplayName());
        assertEquals("Sound effects", Myau.settings().uiSounds.getDisplayName());
        assertEquals("Sound pack", Myau.settings().uiSoundPack.getDisplayName());
        assertEquals("UI volume", Myau.settings().uiSoundVolume.getDisplayName());

        Myau.settings().reduceMotion.setValue(true);
        Myau.settings().uiSounds.setValue(false);
        Myau.settings().uiSoundVolume.setValue(65);
        Config.savePersistent();
        Config.save("ui-settings-profile");

        Myau.initializeServices(path, Runnable::run);
        assertTrue(Myau.settings().reduceMotion.getValue());
        assertFalse(Myau.settings().uiSounds.getValue());
        assertEquals(Integer.valueOf(65), Myau.settings().uiSoundVolume.getValue());
        Myau.settings().reduceMotion.setValue(false);
        Myau.settings().uiSounds.setValue(true);
        Myau.settings().uiSoundVolume.setValue(17);
        Config.load("ui-settings-profile");
        assertFalse(Myau.settings().reduceMotion.getValue());
        assertTrue(Myau.settings().uiSounds.getValue());
        assertEquals(Integer.valueOf(17),Myau.settings().uiSoundVolume.getValue());
    }
}
