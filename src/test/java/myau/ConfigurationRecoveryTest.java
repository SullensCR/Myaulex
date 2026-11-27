package myau;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import myau.config.Config;
import myau.management.PlayerList;
import org.junit.After;
import org.junit.Test;

public class ConfigurationRecoveryTest {
    @After
    public void cleanup() {
        Myau.shutdown();
    }

    private static void initialize(Path path) throws Exception {
        Myau.initializeServices(path, Runnable::run);
    }

    @Test public void entityInstancingPreferenceRecoversAndPreservesSiblings() throws Exception {
        Path path = Files.createTempDirectory("myau-instancing-config-");
        initialize(path);
        assertTrue(Config.entityInstancing());
        Myau.shutdown();
        Files.writeString(path.resolve("client.json"), "{\"future\":7,\"client\":{\"entity-instancing\":false,\"future-option\":9,\"teams\":true}}");
        initialize(path);
        assertFalse(Config.entityInstancing());
        Myau.shutdown();
        JsonObject root = Config.readObject(path.resolve("client.json"));
        assertEquals(7, root.get("future").getAsInt());
        assertEquals(9, root.getAsJsonObject("client").get("future-option").getAsInt());
        assertTrue(root.getAsJsonObject("client").get("teams").getAsBoolean());
        assertFalse(root.getAsJsonObject("client").get("entity-instancing").getAsBoolean());
        for (String invalid : new String[] {"42", "\"false\"", "{}", "null"}) {
            String original = "{\"client\":{\"entity-instancing\":" + invalid + "}}";
            Files.writeString(path.resolve("client.json"), original);
            initialize(path);
            assertTrue(Config.entityInstancing());
            Myau.shutdown();
            assertEquals(original, Files.readString(path.resolve("client.json")));
        }
    }

    @Test public void fontBatchingPreferenceRecoversAndPreservesSiblings() throws Exception {
        Path path = Files.createTempDirectory("myau-font-batching-config-");
        initialize(path);
        assertTrue(Config.fontBatching());
        Myau.shutdown();

        Files.writeString(path.resolve("client.json"),
                "{\"future\":7,\"client\":{\"font-batching\":false,\"future-option\":9,\"teams\":true}}");
        initialize(path);
        assertFalse(Config.fontBatching());
        Myau.shutdown();
        JsonObject root = Config.readObject(path.resolve("client.json"));
        assertEquals(7, root.get("future").getAsInt());
        assertEquals(9, root.getAsJsonObject("client").get("future-option").getAsInt());
        assertTrue(root.getAsJsonObject("client").get("teams").getAsBoolean());
        assertFalse(root.getAsJsonObject("client").get("font-batching").getAsBoolean());

        for (String invalid : new String[] {"42", "\"false\"", "{}", "null"}) {
            String original = "{\"future\":11,\"client\":{\"font-batching\":" + invalid + "}}";
            Files.writeString(path.resolve("client.json"), original);
            initialize(path);
            assertTrue(Config.fontBatching());
            Myau.shutdown();
            assertEquals(original, Files.readString(path.resolve("client.json")));
        }
    }

    @Test public void bakingPreferenceCanLoadBeforeClientServicesWithoutWrites() throws Exception {
        Path path = Files.createTempDirectory("myau-baking-preload-");
        String original="{\"client\":{\"block-entity-baking\":false,\"future\":7}}";
        Files.writeString(path.resolve("client.json"),original);
        Config.preloadBlockEntityBaking(path);
        assertFalse(Config.blockEntityBaking());
        assertEquals(original,Files.readString(path.resolve("client.json")));
        Files.writeString(path.resolve("client.json"),"{\"client\":{\"block-entity-baking\":\"false\"}}");
        Config.preloadBlockEntityBaking(path);
        assertTrue(Config.blockEntityBaking());
        assertEquals("{\"client\":{\"block-entity-baking\":\"false\"}}",Files.readString(path.resolve("client.json")));
        Config.preloadBlockEntityBaking(path.resolve("absent"));
        assertTrue(Config.blockEntityBaking());
        assertFalse(Files.exists(path.resolve("absent")));
    }

    @Test public void blockEntityBakingPreferenceRecoversAndPreservesSiblings() throws Exception {
        Path path = Files.createTempDirectory("myau-block-entity-baking-");
        initialize(path);
        assertTrue(Config.blockEntityBaking());
        Myau.shutdown();
        Files.writeString(path.resolve("client.json"), "{\"future\":7,\"client\":{\"block-entity-baking\":false,\"future-option\":9}}");
        initialize(path);
        assertFalse(Config.blockEntityBaking());
        Myau.shutdown();
        JsonObject root = Config.readObject(path.resolve("client.json"));
        assertEquals(7, root.get("future").getAsInt());
        assertEquals(9, root.getAsJsonObject("client").get("future-option").getAsInt());
        assertFalse(root.getAsJsonObject("client").get("block-entity-baking").getAsBoolean());
        for (String invalid : new String[] {"42", "\"false\"", "{}", "null"}) {
            String original = "{\"future\":11,\"client\":{\"block-entity-baking\":" + invalid + "}}";
            Files.writeString(path.resolve("client.json"), original);
            initialize(path);
            assertTrue(Config.blockEntityBaking());
            Myau.shutdown();
            assertEquals(original, Files.readString(path.resolve("client.json")));
        }
    }

    @Test public void savedLegacyKeyboardAndMouseCodesRoundTripUnchanged() throws Exception {
        var path=java.nio.file.Files.createTempDirectory("myau-lwjgl3-keybinds-");
        java.nio.file.Files.writeString(path.resolve("keybinds.json"),
                "{\"keybinds\":{\"Sprint\":19,\"Keep Sprint\":-97,\"AutoTool\":219}}");
        try {
            myau.Myau.initializeServices(path,Runnable::run);
            assertEquals(19,myau.Myau.modules().getModule("Sprint").getKey());
            assertEquals(-97,myau.Myau.modules().getModule("Keep Sprint").getKey());
            assertEquals(219,myau.Myau.modules().getModule("AutoTool").getKey());
            myau.Myau.shutdown();
            var saved=myau.config.Config.readObject(path.resolve("keybinds.json")).getAsJsonObject("keybinds");
            assertEquals(19,saved.get("Sprint").getAsInt());
            assertEquals(-97,saved.get("Keep Sprint").getAsInt());
            assertEquals(219,saved.get("AutoTool").getAsInt());
        } finally {myau.Myau.shutdown();}
    }

    @Test
    public void malformedKeybindsDoNotBlockValidClientSettingsOrOverwriteEitherOnShutdown()
            throws Exception {
        Path path = Files.createTempDirectory("myau-recovery-binds-");
        Files.writeString(path.resolve("keybinds.json"), "{broken");
        Files.writeString(
                path.resolve("client.json"), "{\"unknown\":9,\"client\":{\"teams\":true}}");
        initialize(path);

        assertTrue(Myau.settings().teams.getValue());
        Myau.settings().teams.setValue(false);

        var lastSave = Config.class.getDeclaredField("lastSave");
        lastSave.setAccessible(true);
        lastSave.setLong(null, System.nanoTime() - 30_000_000_001L);
        Config.autosaveTick();
        assertEquals("{broken", Files.readString(path.resolve("keybinds.json")));

        Myau.shutdown();
        assertEquals("{broken", Files.readString(path.resolve("keybinds.json")));
        JsonObject client = Config.readObject(path.resolve("client.json"));
        assertEquals(9, client.get("unknown").getAsInt());
        assertFalse(client.getAsJsonObject("client").get("teams").getAsBoolean());
    }

    @Test
    public void malformedFilesAreIndependentAndHealthyFilesLoadAndSave() throws Exception {
        Path path = Files.createTempDirectory("myau-recovery-independent-");
        Files.writeString(path.resolve("latest.json"), "{bad");
        Files.writeString(
                path.resolve("keybinds.json"),
                "{\"unknown\":7,\"keybinds\":{\"Sprint\":19}}");
        Files.writeString(path.resolve("client.json"), "{bad");
        initialize(path);

        assertEquals(19, Myau.modules().getModule("Sprint").getKey());
        Myau.modules().getModule("Sprint").setKey(20);
        Myau.shutdown();

        assertEquals("{bad", Files.readString(path.resolve("latest.json")));
        assertEquals("{bad", Files.readString(path.resolve("client.json")));
        JsonObject bindings = Config.readObject(path.resolve("keybinds.json"));
        assertEquals(7, bindings.get("unknown").getAsInt());
        assertEquals(20, bindings.getAsJsonObject("keybinds").get("Sprint").getAsInt());
    }

    @Test
    public void wrongSectionTypesAreProtectedWhileOtherFilesLoad() throws Exception {
        Path path = Files.createTempDirectory("myau-recovery-section-");
        Files.writeString(path.resolve("latest.json"), "{\"modules\":[]}");
        Files.writeString(path.resolve("keybinds.json"), "{\"keybinds\":false}");
        Files.writeString(path.resolve("client.json"), "{\"client\":true}");
        initialize(path);

        Myau.shutdown();

        assertEquals("{\"modules\":[]}", Files.readString(path.resolve("latest.json")));
        assertEquals("{\"keybinds\":false}", Files.readString(path.resolve("keybinds.json")));
        assertEquals("{\"client\":true}", Files.readString(path.resolve("client.json")));
    }

    @Test
    public void eachCorruptFileStillAllowsTheOtherTwoToLoad() throws Exception {
        for (String corrupt : new String[] {"latest.json", "keybinds.json", "client.json"}) {
            Path path = Files.createTempDirectory("myau-recovery-one-file-");
            Files.writeString(
                    path.resolve("latest.json"),
                    "{\"modules\":{\"Sprint\":{\"enabled\":false,\"properties\":{}}}}");
            Files.writeString(
                    path.resolve("keybinds.json"), "{\"keybinds\":{\"Sprint\":21}}");
            Files.writeString(path.resolve("client.json"), "{\"client\":{\"teams\":true}}");
            Files.writeString(path.resolve(corrupt), "{broken");
            initialize(path);

            var sprint = Myau.modules().getModule("Sprint");
            assertEquals(corrupt.equals("latest.json"), sprint.isEnabled());
            assertEquals(corrupt.equals("keybinds.json") ? 0 : 21, sprint.getKey());
            assertEquals(!corrupt.equals("client.json"), Myau.settings().teams.getValue());

            Myau.shutdown();
            assertEquals("{broken", Files.readString(path.resolve(corrupt)));
        }
    }

    @Test
    public void healthyLatestLoadsAndSavesWhilePreservingUnknownEntries() throws Exception {
        Path path = Files.createTempDirectory("myau-recovery-healthy-latest-");
        Files.writeString(
                path.resolve("latest.json"),
                "{\"future\":42,\"modules\":{\"Sprint\":{\"enabled\":false,\"properties\":{}}}}");
        initialize(path);

        Myau.modules().getModule("Sprint").setEnabled(true);
        Myau.shutdown();

        JsonObject latest = Config.readObject(path.resolve("latest.json"));
        assertEquals(42, latest.get("future").getAsInt());
        assertTrue(
                latest.getAsJsonObject("modules")
                        .getAsJsonObject("Sprint")
                        .get("enabled")
                        .getAsBoolean());
    }

    @Test
    public void changingConfigDirectoryClearsPriorDirtyState() throws Exception {
        Path first = Files.createTempDirectory("myau-recovery-first-dir-");
        initialize(first);
        Myau.settings().teams.setValue(true);

        Path second = Files.createTempDirectory("myau-recovery-second-dir-");
        Files.writeString(second.resolve("client.json"), "{broken");
        Config.initialize(second);
        Config.savePersistent();

        assertEquals("{broken", Files.readString(second.resolve("client.json")));
    }

    @Test
    public void healthyLatestPreservesUnknownEntriesAndBadNestedSectionCannotBeReplaced()
            throws Exception {
        Path path = Files.createTempDirectory("myau-recovery-latest-");
        Files.writeString(
                path.resolve("latest.json"),
                "{\"future\":42,\"modules\":{\"Sprint\":{\"properties\":[]}}}");
        initialize(path);

        Myau.modules().getModule("Sprint").setEnabled(true);
        Myau.shutdown();

        JsonObject latest = Config.readObject(path.resolve("latest.json"));
        assertEquals(42, latest.get("future").getAsInt());
        assertTrue(
                latest.getAsJsonObject("modules")
                        .getAsJsonObject("Sprint")
                        .get("properties")
                        .isJsonArray());
    }

    @Test
    public void legacyMoveFixModesBecomeEachModulesMovementCorrection() throws Exception {
        Path path = Files.createTempDirectory("myau-move-fix-config-");
        Files.writeString(path.resolve("latest.json"), "{\"modules\":{"
                + "\"Scaffold\":{\"properties\":{\"move-fix\":false}},"
                + "\"Aura\":{\"properties\":{\"move-fix\":\"SILENT\"}},"
                + "\"AimAssist\":{\"properties\":{\"silent_move_correct\":false}},"
                + "\"AntiFireball\":{\"shared-overrides\":{\"movement-correction\":false},"
                + "\"properties\":{\"move-fix\":\"STRICT\"}}}}");
        initialize(path);

        assertFalse(((myau.module.modules.player.Scaffold) Myau.modules().getModule("Scaffold"))
                .movementCorrectionOption.getValue());
        assertTrue(((myau.module.modules.combat.Aura) Myau.modules().getModule("Aura"))
                .movementCorrectionOption.getValue());
        assertFalse(((myau.module.modules.combat.AimAssist) Myau.modules().getModule("AimAssist"))
                .movementCorrectionOption.getValue());
        assertFalse("an explicit override wins over the retired key",
                ((myau.module.modules.combat.AntiFireball) Myau.modules().getModule("AntiFireball"))
                        .movementCorrectionOption.getValue());
    }

    @Test
    public void malformedPlayerListsStayReadableButCannotBeReplaced() throws Exception {
        Path file = Files.createTempFile("myau-friends-", ".json");
        Files.writeString(file, "{\"players\":\"not-an-array\"}");
        PlayerList list = new PlayerList(file);

        assertTrue(list.names().isEmpty());
        try {
            list.change("add", "Sullens");
            fail("malformed list should not be overwritten");
        } catch (IOException expected) {
            // The original file must remain untouched after a rejected update.
        }
        assertEquals("{\"players\":\"not-an-array\"}", Files.readString(file));
    }
}
