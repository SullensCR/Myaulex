package myau;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;
import myau.config.Config;
import org.junit.After;
import org.junit.Test;

public class WelcomePersistenceTest {
    @After
    public void cleanup() {
        Myau.shutdown();
    }

    private static void initialize(Path path) throws Exception {
        Myau.initializeServices(path, Runnable::run);
    }

    @Test
    public void missingOrInvalidWelcomeStateDefaultsToFirstRun() throws Exception {
        Path path = Files.createTempDirectory("myau-welcome-default-");
        initialize(path);

        assertFalse(Myau.settings().welcomeCompleted());
        assertEquals("Sullens", Myau.settings().username());
        assertFalse(Myau.settings().properties().stream()
                .anyMatch(property -> property.getName().equals("welcome-completed")));

        Myau.shutdown();
        Files.writeString(path.resolve("client.json"),
                "{\"future\":7,\"client\":{\"welcome-completed\":\"true\"}}\n");
        initialize(path);
        assertFalse(Myau.settings().welcomeCompleted());
        Myau.shutdown();

        JsonObject client = Config.readObject(path.resolve("client.json"));
        assertEquals(7, client.get("future").getAsInt());
        assertFalse(client.getAsJsonObject("client").get("welcome-completed").getAsBoolean());
    }

    @Test
    public void welcomeCompletionRoundTripsAndLogoutCanClearIt() throws Exception {
        Path path = Files.createTempDirectory("myau-welcome-roundtrip-");
        initialize(path);
        Myau.settings().setWelcomeCompleted(true);
        Config.savePersistent();

        initialize(path);
        assertTrue(Myau.settings().welcomeCompleted());
        Myau.settings().setWelcomeCompleted(false);
        Config.savePersistent();

        initialize(path);
        assertFalse(Myau.settings().welcomeCompleted());
    }

    @Test
    public void setterMarksClientDirtyOnlyWhenValueChanges() throws Exception {
        Path path = Files.createTempDirectory("myau-welcome-dirty-");
        initialize(path);
        Config.savePersistent();
        var dirty = Config.class.getDeclaredField("clientDirty");
        dirty.setAccessible(true);

        Myau.settings().setWelcomeCompleted(false);
        assertFalse(dirty.getBoolean(null));
        Myau.settings().setWelcomeCompleted(true);
        assertTrue(dirty.getBoolean(null));
    }

    @Test
    public void moduleProfilesDoNotChangeWelcomeCompletion() throws Exception {
        Path path = Files.createTempDirectory("myau-welcome-profile-");
        initialize(path);
        Myau.settings().setWelcomeCompleted(true);
        Config.savePersistent();
        Config.save("welcome-profile");

        Myau.settings().setWelcomeCompleted(false);
        Config.load("welcome-profile");
        assertFalse(Myau.settings().welcomeCompleted());
        assertFalse(Files.readString(path.resolve("welcome-profile.json")).contains("welcome-completed"));
    }

    @Test
    public void corruptClientFileIsRetainedWhileHealthySiblingFilesSave() throws Exception {
        Path path = Files.createTempDirectory("myau-welcome-corrupt-client-");
        Files.writeString(path.resolve("latest.json"), "{\"modules\":{}}\n");
        Files.writeString(path.resolve("keybinds.json"), "{\"keybinds\":{\"Sprint\":19}}\n");
        Files.writeString(path.resolve("client.json"), "{broken");
        initialize(path);

        Myau.settings().setWelcomeCompleted(true);
        Myau.modules().getModule("Sprint").setKey(20);
        Myau.shutdown();

        assertEquals("{broken", Files.readString(path.resolve("client.json")));
        assertEquals(20, Config.readObject(path.resolve("keybinds.json"))
                .getAsJsonObject("keybinds").get("Sprint").getAsInt());
        assertTrue(Config.readObject(path.resolve("latest.json")).has("modules"));
    }
}
