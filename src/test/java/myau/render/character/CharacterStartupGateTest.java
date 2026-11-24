package myau.render.character;

import java.util.ArrayList;
import myau.command.CommandManager;
import myau.render.model.PlayerModelScale;
import org.junit.Test;
import static org.junit.Assert.*;

public class CharacterStartupGateTest {
    @Test public void disabledStartupNeverLoadsOrRunsCharacterFeatures() throws Exception {
        CharacterSystem.shutdown();
        CharacterSystem.configureStartup(false);
        float scale=PlayerModelScale.get();
        try {
            assertFalse(CharacterSystem.enabled());
            assertNull(CharacterSystem.model());
            CharacterSystem.tick(null);
            CharacterSystem.frame(null,.5f);
            CharacterSystem.onSwing(null);
            assertNull(CharacterSystem.controllerFor(null));
            assertTrue(CharacterSystem.clipIds().isEmpty());
            assertEquals("disabled",CharacterSystem.currentBaseClip());
            assertTrue(CharacterSystem.status().contains("--custom-models"));
            var output=new ArrayList<String>();
            assertTrue(new CommandManager(output::add).intercept(".model scale 2"));
            assertEquals(scale,PlayerModelScale.get(),0);
            assertTrue(output.toString().contains("--custom-models"));
            for(String name:new String[]{"asset","controller","model"}) {
                var field=CharacterSystem.class.getDeclaredField(name);field.setAccessible(true);
                assertNull(name,field.get(null));
            }
            CharacterSystem.configureStartup(true);
            assertTrue(CharacterSystem.enabled());
        } finally {
            CharacterSystem.shutdown();
            CharacterSystem.configureStartup(false);
        }
    }
}
