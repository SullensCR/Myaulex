package myau.render.model;

import java.util.ArrayList;
import myau.command.CommandManager;
import myau.render.character.CharacterSystem;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

public class ModelCommandsTest {
    @org.junit.Before public void enableForTest() { CharacterSystem.configureStartup(true); }
    @After public void restoreState() {
        PlayerModelScale.set(PlayerModelScale.DEFAULT);
        var config = CharacterSystem.config();
        config.scaleMultiplier(1f);
        config.baseEnabled(true); config.actionsEnabled(true); config.additiveEnabled(true); config.springsEnabled(true);
        CharacterSystem.baseClip("auto");
        CharacterSystem.configureStartup(false);
    }

    @Test public void scaleRemainsTemporaryAndQueryable() {
        var messages = new ArrayList<String>();
        var commands = new CommandManager(messages::add);
        assertTrue(commands.intercept(".model scale 1.4"));
        assertEquals(1.4f, PlayerModelScale.get(), 0);
        assertEquals(1.4f / PlayerModelScale.DEFAULT, CharacterSystem.config().scaleMultiplier(), 1e-6f);
        assertTrue(messages.getLast().contains("1.4"));
        assertTrue(commands.intercept(".model scale"));
        assertTrue(messages.getLast().contains("1.4"));
        assertFalse(commands.intercept("ordinary chat"));
        assertTrue(commands.intercept(".model scale 1"));
        assertEquals(1f, PlayerModelScale.get(), 0);
    }

    @Test public void invalidScaleDoesNotChangeCurrentValue() {
        var messages = new ArrayList<String>();
        var commands = new CommandManager(messages::add);
        PlayerModelScale.set(1.4f);
        for (String input : new String[]{"NaN", "Infinity", "-Infinity", "0", "-1", "0.24", "3.01", "1e99", "large"}) {
            assertTrue(commands.intercept(".model scale " + input));
            assertTrue(messages.getLast(), messages.getLast().startsWith("&c"));
            assertEquals(1.4f, PlayerModelScale.get(), 0);
        }
        for (String input : new String[]{".model other 1", ".model scale 1 extra"}) {
            assertTrue(commands.intercept(input));
            assertTrue(messages.getLast().contains("Use .model"));
            assertEquals(1.4f, PlayerModelScale.get(), 0);
        }
    }

    @Test public void statusAndClipCommandsReadAndSetRuntimeConfig() {
        var messages = new ArrayList<String>();
        var commands = new CommandManager(messages::add);
        var config = CharacterSystem.config();
        config.baseClip("auto");
        assertTrue(commands.intercept(".model status"));
        assertTrue(messages.stream().anyMatch(line -> line.contains("configured=auto")));
        assertTrue(messages.stream().anyMatch(line -> line.startsWith("Character runtime: ")));
        assertTrue(commands.intercept(".model clip walk"));
        assertEquals("walk", config.baseClip());
        assertTrue(messages.getLast().contains("walk"));
        assertTrue(commands.intercept(".model clip auto"));
        assertEquals("auto", config.baseClip());
        assertTrue(messages.getLast().contains("auto"));
        assertTrue(commands.intercept(".model clip sword"));
        assertTrue(messages.getLast().startsWith("&c"));
        assertEquals("auto", config.baseClip());
    }

    @Test public void runtimeTogglesCanBeQueriedChangedAndRejectBadValues() {
        var messages = new ArrayList<String>();
        var commands = new CommandManager(messages::add);
        var config = CharacterSystem.config();
        assertTrue(commands.intercept(".model base off"));
        assertFalse(config.baseEnabled());
        assertTrue(commands.intercept(".model action off"));
        assertFalse(config.actionsEnabled());
        assertTrue(commands.intercept(".model additive off"));
        assertFalse(config.additiveEnabled());
        assertTrue(commands.intercept(".model spring off"));
        assertFalse(config.springsEnabled());
        assertTrue(commands.intercept(".model spring"));
        assertTrue(messages.getLast().contains("OFF"));
        assertTrue(commands.intercept(".model action invalid"));
        assertTrue(messages.getLast().startsWith("&c"));
        assertFalse(config.actionsEnabled());
    }

    @Test public void clipListComesFromTheCharacterProfile() {
        var messages = new ArrayList<String>();
        var commands = new CommandManager(messages::add);
        assertTrue(commands.intercept(".model clips"));
        String expected = String.join(", ", CharacterSystem.clipIds().stream().sorted().toList());
        assertEquals("Character clips: " + expected, messages.getLast());
    }
}
