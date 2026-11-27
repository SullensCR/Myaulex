package myau;

import static org.junit.Assert.*;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import myau.command.CommandManager;
import myau.config.*;
import myau.event.*;
import myau.event.events.*;
import myau.event.types.*;
import myau.events.*;
import myau.management.*;
import myau.module.Module;
import myau.module.ModuleManager;
import myau.module.modules.combat.Velocity;
import myau.module.modules.combat.*;
import myau.module.modules.movement.*;
import myau.module.modules.player.*;
import myau.module.modules.utilities.*;
import myau.property.*;
import myau.property.properties.*;
import org.junit.*;

public class CoreFoundationTest {
    static class Probe extends Module {
        final IntProperty number = new IntProperty("number", 3, 0, 9);
        int starts, stops;

        Probe() {
            super("Probe", false);
        }

        public void onEnabled() {
            starts++;
        }

        public void onDisabled() {
            stops++;
        }
    }

    static class Signal implements Event {}

    static final class LinkedProbe extends Module {
        int stops;
        LinkedProbe() { super("LinkedProbe", false); }
        @Override public void onDisabled() { stops++; }
    }

    @Before
    public void setup() throws Exception {
        Myau.initializeServices(Files.createTempDirectory("myau-core-"), Runnable::run);
    }

    @Test
    public void velocityDefaultAndEnabledPreferencePersist() throws Exception {
        var directory = Files.createTempDirectory("myau-velocity-");
        Files.writeString(directory.resolve("latest.json"), "{\"modules\":{}}\n");
        Myau.initializeServices(directory, Runnable::run);
        Velocity module = Myau.modules().getModule(Velocity.class);
        assertFalse(module.isEnabled());
        module.setEnabled(true);
        module.horizontal.setValue(35);
        module.mode.parseString("REVERSE_MOTION");
        Config.savePersistent();
        Myau.initializeServices(directory, Runnable::run);
        module = Myau.modules().getModule(Velocity.class);
        assertTrue(module.isEnabled());
        assertEquals(Integer.valueOf(35), module.horizontal.getValue());
        assertEquals("REVERSE_MOTION", module.mode.getModeString());
    }

    @After
    public void cleanup() {
        Myau.shutdown();
        EventManager.clear();
    }

    @Test
    public void dispatchOrdersDeduplicatesAndUnregisters() {
        List<Integer> calls = new ArrayList<>();
        Object handlers = new Object() {
            @EventTarget(Priority.LOW)
            public void low(Signal e) {
                calls.add(2);
            }
            @EventTarget(Priority.HIGHEST)
            public void high(Signal e) {
                calls.add(1);
            }
        };
        EventManager.register(handlers);
        EventManager.register(handlers);
        EventManager.call(new Signal());
        assertEquals(List.of(1, 2), calls);
        EventManager.unregister(handlers);
        EventManager.call(new Signal());
        assertEquals(2, calls.size());
    }

    @Test
    public void cancellationDoesNotStopObservers() {
        AtomicInteger count = new AtomicInteger();
        EventManager.register(new Object() {
            @EventTarget(Priority.HIGHEST)
            public void cancel(PacketEvent e) {
                e.setCancelled(true);
            }
        });
        EventManager.register(new Object() {
            @EventTarget
            public void observe(PacketEvent e) {
                count.incrementAndGet();
            }
        });
        assertTrue(EventManager.call(new PacketEvent(EventType.SEND, null)).isCancelled());
        assertEquals(1, count.get());
    }

    @Test
    public void explicitStopEndsDispatch() {
        class Stop extends EventStoppable {}

        AtomicInteger count = new AtomicInteger();
        EventManager.register(new Object() {
            @EventTarget(Priority.HIGHEST)
            public void stop(Stop e) {
                e.stop();
            }
        });
        EventManager.register(new Object() {
            @EventTarget
            public void observe(Stop e) {
                count.incrementAndGet();
            }
        });
        EventManager.call(new Stop());
        assertEquals(0, count.get());
    }

    @Test
    public void concurrentRegistrationUsesSafeSnapshots() throws Exception {
        Object listener = new Object() {
            @EventTarget
            public void signal(Signal e) {}
        };
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<?> future = executor.submit(() -> {
                for (int i = 0; i < 1000; i++) {
                    EventManager.register(listener);
                    EventManager.unregister(listener);
                }
            });
            for (int i = 0; i < 1000; i++) {
                EventManager.call(new Signal());
            }
            future.get(5, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    public void moduleAndPropertyRegistriesAreReadOnlyViews() {
        Probe probe = new Probe();
        Myau.modules().register(probe);
        assertSame(probe, Myau.modules().getModule(Probe.class));
        assertSame(probe.number, Myau.properties().propertiesFor(probe).get(0));
        try {
            Myau.modules().ordinaryModules().clear();
            fail("module collection must be read-only");
        } catch (UnsupportedOperationException expected) {
        }
        try {
            Myau.properties().propertiesFor(probe).clear();
            fail("property collection must be read-only");
        } catch (UnsupportedOperationException expected) {
        }
    }

    @Test
    public void bindEdgesSuppressRepeatsAndScreensForMouseAndKeyboard() {
        BindManager binds = new BindManager();
        List<Integer> keys = new ArrayList<>();
        binds.update(19, true, false, keys::add);
        binds.update(19, true, false, keys::add);
        binds.update(19, false, false, keys::add);
        binds.update(19, true, true, keys::add);
        binds.update(19, true, false, keys::add);
        binds.update(19, false, false, keys::add);
        binds.update(-100, true, false, keys::add);
        binds.update(-100, true, false, keys::add);
        assertEquals(List.of(19, -100), keys);
    }

    @Test
    public void profilesPreserveUnknownDataAndDoNotChangeBindsOrClient() throws Exception {
        Probe m = new Probe();
        Myau.modules().register(m);
        Path dir = Files.createTempDirectory("myau-config-");
        Config.initialize(dir);
        Files.writeString(dir.resolve("latest.json"),
                "{\"future\":42,\"modules\":{\"LaterModule\":{\"enabled\":true},\"Probe\":{\"unknown\":7,"
                + "\"properties\":{\"future-setting\":9}}}}");
        m.setEnabled(true);
        m.setKey(19);
        m.number.setValue(7);
        Config.savePersistent();
        JsonObject saved = Config.readObject(dir.resolve("latest.json"));
        assertEquals(42, saved.get("future").getAsInt());
        assertTrue(saved.getAsJsonObject("modules").has("LaterModule"));
        assertEquals(9,
                saved.getAsJsonObject("modules")
                        .getAsJsonObject("Probe")
                        .getAsJsonObject("properties")
                        .get("future-setting")
                        .getAsInt());
        Config.save("example");
        m.number.setValue(2);
        m.setKey(20);
        Myau.settings().teams.setValue(true);
        Config.load("example");
        assertEquals(Integer.valueOf(7), m.number.getValue());
        assertEquals(20, m.getKey());
        assertTrue(Myau.settings().teams.getValue());
        assertFalse(Config.isValidProfileName("../bad"));
        assertFalse(Config.isValidProfileName("latest"));
    }

    @Test
    public void linkedModuleProfileRoundTripsLocksAndSymmetricEdgesWithoutChangingEnabledState() throws Exception {
        Probe first = new Probe();
        LinkedProbe second = new LinkedProbe();
        Myau.modules().register(first);
        Myau.modules().register(second);
        Path dir = Files.createTempDirectory("myau-linked-config-");
        Config.initialize(dir);
        first.setLocked(true);
        Myau.modules().setLinkedModules(first, List.of(second));
        assertFalse(first.isEnabled());
        assertFalse(second.isEnabled());
        Config.save("linked");

        JsonObject profile = Config.readObject(dir.resolve("linked.json"));
        profile.getAsJsonObject("modules").getAsJsonObject("Probe")
                .getAsJsonArray("linked-modules").add(new com.google.gson.JsonPrimitive("FutureModule"));
        Config.writeAtomic(dir.resolve("linked.json"), profile);

        first.setLocked(false);
        Myau.modules().setLinkedModules(first, List.of());
        Config.load("linked");
        assertTrue(first.isLocked());
        assertEquals(Set.of(second), Myau.modules().linkedModules(first));
        assertEquals(Set.of(first), Myau.modules().linkedModules(second));
        assertFalse(first.isEnabled());
        assertFalse(second.isEnabled());
        Config.save("linked");
        assertTrue(Config.readObject(dir.resolve("linked.json")).getAsJsonObject("modules")
                .getAsJsonObject("Probe").getAsJsonArray("linked-modules").toString().contains("FutureModule"));
    }

    @Test
    public void latestSavePreservesUnresolvedLinkedModuleNames() throws Exception {
        Probe first = new Probe();
        LinkedProbe second = new LinkedProbe();
        Myau.modules().register(first);
        Myau.modules().register(second);
        Path dir = Files.createTempDirectory("myau-linked-unknown-latest-");
        Files.writeString(dir.resolve("latest.json"), "{\"modules\":{\"Probe\":{"
                + "\"linked-modules\":[\"FutureModule\"]}}}");
        Config.initialize(dir);
        Myau.modules().setLinkedModules(first, List.of(second));
        Config.savePersistent();
        var saved = Config.readObject(dir.resolve("latest.json")).getAsJsonObject("modules")
                .getAsJsonObject("Probe").getAsJsonArray("linked-modules").toString();
        assertTrue(saved.contains("FutureModule"));
        assertTrue(saved.contains("LinkedProbe"));
    }

    @Test
    public void linkedConfigDefaultsLegacyFieldsAndIgnoresMalformedAndUnknownEntries() throws Exception {
        Probe first = new Probe();
        LinkedProbe second = new LinkedProbe();
        Myau.modules().register(first);
        Myau.modules().register(second);
        Path dir = Files.createTempDirectory("myau-linked-legacy-");
        Config.initialize(dir);
        first.setLocked(true);
        Myau.modules().setLinkedModules(first, List.of(second));
        Files.writeString(dir.resolve("legacy.json"), "{\"modules\":{"
                + "\"Probe\":{\"locked\":\"yes\",\"linked-modules\":[\"LinkedProbe\",7,\"missing\"]},"
                + "\"LinkedProbe\":{\"locked\":false,\"linked-modules\":false}}}");
        Config.load("legacy");
        assertFalse(first.isLocked());
        assertFalse(second.isLocked());
        assertEquals(Set.of(second), Myau.modules().linkedModules(first));
        assertEquals(Set.of(first), Myau.modules().linkedModules(second));
        Files.writeString(dir.resolve("old.json"), "{\"modules\":{\"Probe\":{\"enabled\":false}}}");
        Config.load("old");
        assertFalse(first.isLocked());
        assertTrue(Myau.modules().linkedModules(first).isEmpty());
        assertTrue(Myau.modules().linkedModules(second).isEmpty());
    }

    @Test
    public void malformedConfigIsNotOverwritten() throws Exception {
        Probe m = new Probe();
        Myau.modules().register(m);
        Path dir = Files.createTempDirectory("myau-malformed-");
        Config.initialize(dir);
        Files.writeString(dir.resolve("latest.json"), "{broken");
        m.number.setValue(4);
        Config.savePersistent();
        assertEquals("{broken", Files.readString(dir.resolve("latest.json")));
    }

    @Test
    public void nonDirectoryConfigPathFallsBackToDefaultsWithoutOverwritingFile() throws Exception {
        Myau.shutdown();
        Path configFile = Files.createTempDirectory("myau-config-path-");
        Myau.initializeServices(configFile, Runnable::run);
        Myau.shutdown();
        try (var children = Files.list(configFile)) {
            for (Path child : children.toList()) {
                Files.delete(child);
            }
        }
        Files.delete(configFile);
        String original = "preserve this file";
        Files.writeString(configFile, original);

        Myau.initializeServices(configFile, Runnable::run);

        assertTrue(Myau.ready());
        assertTrue(Myau.modules().getModule(Sprint.class).isEnabled());
        Myau.shutdown();
        assertEquals(original, Files.readString(configFile));
    }

    @Test
    public void propertyValidationRejectsWrongTypesAndBounds() {
        IntProperty integer = new IntProperty("i", 3, 0, 9);
        assertFalse(integer.setValue(10));
        assertFalse(integer.setValue("4"));
        FloatProperty number = new FloatProperty("f", 1f, 0f, 3f);
        assertFalse(number.setValue(Float.NaN));
        assertFalse(number.setValue(Float.POSITIVE_INFINITY));
        PercentProperty percent = new PercentProperty("p", 50);
        assertFalse(percent.setValue(101));
        ModeProperty mode = new ModeProperty("m", 0, new String[] {"a", "b"});
        assertFalse(mode.setValue(2));
    }

    @Test
    public void rotationsDefaultsOnAndPersistsOnlyAsAClientSetting() throws Exception {
        var directory = Files.createTempDirectory("myau-head-setting-");
        Myau.initializeServices(directory, Runnable::run);
        assertTrue(Myau.settings().rotations.getValue());
        var output = new ArrayList<String>();
        var commands = new CommandManager(output::add);
        assertTrue(commands.intercept(".client rotations false"));
        assertFalse(Myau.settings().rotations.getValue());
        Config.savePersistent();
        assertFalse(Config.readObject(directory.resolve("client.json"))
                .getAsJsonObject("client").get("rotations").getAsBoolean());
        assertFalse(Files.readString(directory.resolve("latest.json")).contains("hide-rotations"));
        Myau.initializeServices(directory, Runnable::run);
        assertFalse(Myau.settings().rotations.getValue());
        commands.intercept(".client rotations true");
        assertTrue(Myau.settings().rotations.getValue());
    }

    @Test
    public void hideRotationsMigratesToTheInvertedRotationsSetting() throws Exception {
        var directory = Files.createTempDirectory("myau-head-migration-");
        var client = new com.google.gson.JsonObject();
        client.addProperty("hide-rotations", true);
        var root = new com.google.gson.JsonObject();
        root.add("client", client);
        Config.writeAtomic(directory.resolve("client.json"), root);

        Myau.initializeServices(directory, Runnable::run);
        assertFalse(Myau.settings().rotations.getValue());
        Config.savePersistent();
        var saved = Config.readObject(directory.resolve("client.json")).getAsJsonObject("client");
        assertFalse(saved.has("hide-rotations"));
        assertFalse(saved.get("rotations").getAsBoolean());
    }

    @Test
    public void itemUseSpeedMigratesIntoTheUnifiedSwingSpeed() throws Exception {
        var directory = Files.createTempDirectory("myau-head-speed-migration-");
        var client = new com.google.gson.JsonObject();
        client.addProperty("item-use-speed", 175);
        var root = new com.google.gson.JsonObject();
        root.add("client", client);
        Config.writeAtomic(directory.resolve("client.json"), root);

        Myau.initializeServices(directory, Runnable::run);
        assertEquals(Integer.valueOf(175), Myau.settings().swingSpeed.getValue());
        Config.savePersistent();
        var saved = Config.readObject(directory.resolve("client.json")).getAsJsonObject("client");
        assertFalse(saved.has("item-use-speed"));
        assertEquals(175, saved.get("swing-speed").getAsInt());

        var explicit = Files.createTempDirectory("myau-head-speed-explicit-");
        var kept = new com.google.gson.JsonObject();
        kept.addProperty("item-use-speed", 175);
        kept.addProperty("swing-speed", 120);
        var keptRoot = new com.google.gson.JsonObject();
        keptRoot.add("client", kept);
        Config.writeAtomic(explicit.resolve("client.json"), keptRoot);

        Myau.initializeServices(explicit, Runnable::run);
        assertEquals("an explicitly saved Swing Speed wins", Integer.valueOf(120), Myau.settings().swingSpeed.getValue());
    }

    @Test
    public void commandsConsumeUnknownsAndModifyActualState() {
        Probe m = new Probe();
        Myau.modules().register(m);
        List<String> output = new ArrayList<>();
        CommandManager commands = new CommandManager(output::add);
        assertFalse(commands.intercept("hello"));
        assertTrue(commands.intercept(".unknown"));
        assertTrue(commands.intercept(".toggle probe"));
        assertTrue(m.isEnabled());
        m.setLocked(true);
        assertTrue(commands.intercept(".toggle probe"));
        assertTrue(m.isEnabled());
        assertTrue(output.contains("Probe: locked"));
        commands.intercept(".module probe number 6");
        assertEquals(Integer.valueOf(6), m.number.getValue());
        commands.intercept(".module probe number 100");
        assertEquals(Integer.valueOf(6), m.number.getValue());
        assertTrue(output.size() >= 4);
    }

    @Test
    public void slotRestorationRespectsManualSelection() {
        SlotOwnership slots = new SlotOwnership();
        slots.select(0, 3);
        assertEquals(0, slots.restore(3, true));
        slots.select(0, 3);
        assertTrue(slots.changed(5));
        assertEquals(5, slots.restore(5, true));
        slots.select(0, 3);
        assertEquals(3, slots.restore(3, false));
    }

    @Test
    public void retiredDelayModulesAreReplacedByClientDelayControls() {
        assertNull(Myau.modules().getModule("NoHitDelay"));
        assertNull(Myau.modules().getModule("NoJumpDelay"));
        assertEquals(10, Myau.hitCooldown(10));
        assertEquals(5, Myau.blockBreakDelay(5));
        Myau.settings().noClickDelay.setValue(true);
        Myau.settings().noBreakDelay.setValue(true);
        assertEquals(0, Myau.hitCooldown(10));
        assertEquals(0, Myau.blockBreakDelay(5));
        Myau.settings().noClickDelay.setValue(false);
        Myau.settings().noBreakDelay.setValue(false);
        assertEquals(10, Myau.hitCooldown(10));
        assertEquals(5, Myau.blockBreakDelay(5));
    }

    @Test
    public void rotationsArbitrateClampAndRestoreCamera() {
        UpdateEvent event = new UpdateEvent(EventType.PRE, 0, 0, 179, 20);
        Object aura = new Object(), scaffold = new Object(), assist = new Object();
        assertTrue(event.requestRotation(aura, -179, 120, 5));
        assertFalse(event.requestRotation(scaffold, 0, 0, 5));
        assertFalse(event.requestRotation(assist, 0, 0, 4));
        event.setRotation(0, 0, 100);
        assertEquals(-179, event.getNewYaw(), 0.001);
        assertTrue(event.requestRotation(assist, 0, 0, 6));
        assertFalse(event.releaseRotation(aura));
        assertTrue(event.requestRotation(assist, 30, -120, 1));
        assertEquals(30, event.getNewYaw(), 0.001);
        assertEquals(-90, event.getNewPitch(), 0.001);
        RotationState rotation = new RotationState();
        rotation.begin(179, 20, event);
        assertEquals(30, rotation.serverYaw(), 0.001);
        assertEquals(-90, rotation.serverPitch(), 0.001);
        assertEquals(179, rotation.cameraYaw(), 0.001);
        event.setRotation(Float.NaN, 0, 8);
        assertEquals(30, event.getNewYaw(), 0.001);
        assertTrue(event.releaseRotation(assist));
        assertFalse(event.isRotated());
        assertEquals(179, event.getNewYaw(), 0.001);
        rotation.reset();
        assertFalse(rotation.active());
    }

    @Test
    public void continuousYawCrossesBothBoundariesAndFollowsTheWinningOwner() {
        Object scaffold = new Object(), other = new Object();
        for (float previous : new float[] {164, -164, 524, -524}) {
            float target = Math.copySign(180, previous);
            UpdateEvent event = new UpdateEvent(EventType.PRE, previous, 0, 0, 0);
            RotationState state = new RotationState();
            assertTrue(event.requestContinuousRotation(scaffold, target, 70, 3));
            assertTrue(event.requestMovementYaw(scaffold, target));
            assertFalse(event.requestRotation(other, 30, 0, 3));
            assertTrue(event.hasContinuousYaw());
            state.begin(0, 0, event);
            assertEquals(previous + Math.copySign(16, previous), state.serverYaw(), .001);
            assertEquals(0, state.cameraYaw(), 0);
            float resolvedYaw = state.serverYaw();
            assertTrue(state.refinePitch(scaffold, 80));
            state.begin(0, 0, event);
            assertEquals(resolvedYaw, state.serverYaw(), 0);
            assertEquals(80, state.serverPitch(), 0);

            assertTrue(event.requestRotation(other, 30, 0, 4));
            assertFalse(event.hasContinuousYaw());
            assertFalse(event.hasMovementYaw());
            state.begin(0, 0, event);
            assertEquals(30, state.serverYaw(), 0);
            assertTrue(event.requestContinuousRotation(other, target, 70, 4));
            assertTrue(event.releaseRotation(other));
            assertFalse(event.hasContinuousYaw());
            state.begin(0, 0, event);
            assertFalse(state.active());
            assertEquals(0, state.serverYaw(), 0);
        }
    }

    @Test
    public void rotationStateIgnoresNonFiniteTargets() {
        UpdateEvent event = new UpdateEvent(EventType.PRE, 0, 0, 15, 25);
        assertFalse(event.requestRotation(new Object(), Float.POSITIVE_INFINITY, 40, 8));
        RotationState state = new RotationState();
        state.begin(15, 25, event);
        assertFalse(state.active());
        assertEquals(15, state.serverYaw(), 0.001);
        assertEquals(25, state.serverPitch(), 0.001);
    }
}
