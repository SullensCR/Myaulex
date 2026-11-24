package myau;

import static org.junit.Assert.*;

import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;
import myau.config.Config;
import org.junit.Test;

/** Phase 6: retired settings, modules and bindings are migrated once and then dropped. */
public class MigrationCleanupTest {
    @Test
    public void retiredClientKeysAreBackedUpOnceAndDroppedWithoutTouchingUnknownData() throws Exception {
        Path directory = Files.createTempDirectory("myau-migration-");
        Config.writeAtomic(directory.resolve("latest.json"), modules(2, new JsonObject()));

        JsonObject client = new JsonObject();
        client.addProperty("unsafe-module-override", true);
        client.addProperty("chat-split-cooldown", 1500);
        client.addProperty("unrelated-key", "kept");
        writeSection(directory.resolve("client.json"), "client", client);

        Myau.initializeServices(directory, Runnable::run);
        Config.markClientDirty();
        Config.savePersistent();

        JsonObject saved = Config.readObject(directory.resolve("client.json")).getAsJsonObject("client");
        assertFalse(saved.has("unsafe-module-override"));
        assertFalse(saved.has("chat-split-cooldown"));
        assertEquals("kept", saved.get("unrelated-key").getAsString());
        assertNull(Myau.modules().getModule("NoHitDelay"));
        assertNull(Myau.modules().getModule("NoJumpDelay"));

        Path backup = directory.resolve("backup-pre-v3");
        assertTrue(Files.isDirectory(backup));
        JsonObject original = Config.readObject(backup.resolve("client.json")).getAsJsonObject("client");
        assertTrue(original.get("unsafe-module-override").getAsBoolean());
        assertEquals(1500, original.get("chat-split-cooldown").getAsInt());

        // A later launch keeps the one backup instead of overwriting it with migrated data.
        Myau.initializeServices(directory, Runnable::run);
        Config.markClientDirty();
        Config.savePersistent();
        assertEquals(1500, Config.readObject(backup.resolve("client.json"))
                .getAsJsonObject("client")
                .get("chat-split-cooldown")
                .getAsInt());
    }

    @Test
    public void retiredDelayModulesMigrateToTogglesAndDropTheirEntriesAndBindings() throws Exception {
        Path directory = Files.createTempDirectory("myau-delay-migration-");
        JsonObject savedModules = new JsonObject();
        savedModules.add("NoHitDelay", enabledModule());
        savedModules.add("NoJumpDelay", enabledModule());
        savedModules.add("Unknown Module", enabledModule());
        Config.writeAtomic(directory.resolve("latest.json"), modules(2, savedModules));

        JsonObject bindings = new JsonObject();
        bindings.addProperty("NoHitDelay", 35);
        bindings.addProperty("NoJumpDelay", 36);
        bindings.addProperty("Sprint", 0);
        writeSection(directory.resolve("keybinds.json"), "keybinds", bindings);

        Myau.initializeServices(directory, Runnable::run);
        assertTrue(Myau.settings().noClickDelay.getValue());
        assertTrue(Myau.settings().noJumpDelay.getValue());
        Config.markDirty(Myau.modules().getModule("Sprint"));
        Config.markKeybindDirty();
        Config.savePersistent();

        JsonObject migrated = Config.readObject(directory.resolve("latest.json")).getAsJsonObject("modules");
        assertFalse(migrated.has("NoHitDelay"));
        assertFalse(migrated.has("NoJumpDelay"));
        assertTrue(migrated.has("Unknown Module"));
        JsonObject migratedBinds = Config.readObject(directory.resolve("keybinds.json")).getAsJsonObject("keybinds");
        assertFalse(migratedBinds.has("NoHitDelay"));
        assertFalse(migratedBinds.has("NoJumpDelay"));
        assertTrue(migratedBinds.has("Sprint"));
    }

    @Test
    public void explicitDelayValuesWinOverRetiredModuleState() throws Exception {
        Path directory = Files.createTempDirectory("myau-delay-explicit-");
        JsonObject savedModules = new JsonObject();
        savedModules.add("NoHitDelay", enabledModule());
        savedModules.add("NoJumpDelay", enabledModule());
        Config.writeAtomic(directory.resolve("latest.json"), modules(2, savedModules));

        JsonObject client = new JsonObject();
        client.addProperty("no-click-delay", false);
        client.addProperty("no-jump-delay", false);
        writeSection(directory.resolve("client.json"), "client", client);

        Myau.initializeServices(directory, Runnable::run);

        assertFalse(Myau.settings().noClickDelay.getValue());
        assertFalse(Myau.settings().noJumpDelay.getValue());
    }

    @Test
    public void malformedOriginalsAreBackedUpAndLeftInPlace() throws Exception {
        Path directory = Files.createTempDirectory("myau-migration-malformed-");
        String broken = "{broken";
        Files.writeString(directory.resolve("client.json"), broken);

        Myau.initializeServices(directory, Runnable::run);

        assertEquals(broken, Files.readString(directory.resolve("backup-pre-v3/client.json")));
        assertEquals(broken, Files.readString(directory.resolve("client.json")));
    }

    private static JsonObject enabledModule() {
        JsonObject module = new JsonObject();
        module.addProperty("enabled", true);
        return module;
    }

    private static JsonObject modules(int version, JsonObject modules) {
        JsonObject root = new JsonObject();
        root.addProperty("config-version", version);
        root.add("modules", modules);
        return root;
    }

    private static void writeSection(Path file, String section, JsonObject values) throws Exception {
        JsonObject root = new JsonObject();
        root.add(section, values);
        Config.writeAtomic(file, root);
    }
}
