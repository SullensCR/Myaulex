package myau;

import static org.junit.Assert.*;

import com.mojang.authlib.*;
import com.mojang.authlib.properties.PropertyMap;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.concurrent.*;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import myau.account.AccountManager;
import myau.account.MemoryTokenStore;
import myau.account.TestAccountServices;
import myau.config.Config;
import myau.event.*;
import myau.event.types.*;
import myau.events.*;
import myau.management.RotationManager;
import myau.module.modules.combat.*;
import myau.module.modules.movement.*;
import myau.module.modules.player.*;
import myau.module.modules.utilities.*;
import net.minecraft.client.*;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.main.GameConfiguration;
import net.minecraft.client.multiplayer.*;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.settings.*;
import net.minecraft.init.*;
import net.minecraft.item.*;
import net.minecraft.network.*;
import net.minecraft.network.play.client.*;
import net.minecraft.network.play.server.*;
import net.minecraft.stats.StatFileWriter;
import net.minecraft.util.*;
import net.minecraft.world.*;
import org.junit.*;

/** Constructs game objects and uses Netty's in-memory channel. No window, GL context, server, or login. */
public class MinecraftIntegrationTest {
    private static Minecraft mc;
    private NetworkManager network;
    private EmbeddedChannel channel;

    @BeforeClass
    public static void gameObjects() throws Exception {
        var dir = Files.createTempDirectory("myau-integration-").toFile();
        mc = new Minecraft(new GameConfiguration(
                new GameConfiguration.UserInformation(
                        new Session("TestPlayer", "00000000-0000-0000-0000-000000000001", "0", "legacy"),
                        new PropertyMap(), new PropertyMap(), java.net.Proxy.NO_PROXY),
                new GameConfiguration.DisplayInformation(640, 480, false, false),
                new GameConfiguration.FolderInformation(dir, dir, dir, null),
                new GameConfiguration.GameInformation(false, "test"),
                new GameConfiguration.ServerInformation(null, 0)));
        mc.gameSettings = new GameSettings();
    }

    @Before
    public void setup() throws Exception {
        Myau.shutdown();
        EventManager.clear();
        // Isolated credential store: production Myau.initialize selects
        // SecretToolTokenStore on Linux (TokenStores.system) and
        // AccountManager.start clears it when welcome is incomplete, which
        // would invoke "secret-tool clear service myaulex account
        // refresh-token" against the real keyring during headless tests.
        // Tests must never touch OS credentials; use the MemoryTokenStore
        // path (initializeServices) with a temp ViaMCP directory instead.
        Path isolatedConfig = mc.mcDataDir.toPath().resolve("config/Myaulex");
        myau.network.ViaMCP.initialize(isolatedConfig.resolve("ViaMCP"));
        Myau.initializeServices(isolatedConfig, mc::addScheduledTask);
        Config.initialize(Files.createTempDirectory("myau-integration-config-"));
        network = new NetworkManager(EnumPacketDirection.CLIENTBOUND);
        channel = new EmbeddedChannel(network);
        var handler =
                new NetHandlerPlayClient(mc, null, network, new GameProfile(UUID.randomUUID(), "TestPlayer"));
        network.setNetHandler(handler);
        network.setConnectionState(EnumConnectionState.PLAY);
        mc.theWorld = new WorldClient(handler,
                new WorldSettings(1, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT), 0,
                EnumDifficulty.NORMAL, mc.mcProfiler);
        mc.thePlayer = new EntityPlayerSP(mc, mc.theWorld, handler, new StatFileWriter());
        mc.thePlayer.movementInput = new MovementInput();
        mc.playerController = new PlayerControllerMP(mc, handler);
        mc.inGameHasFocus = true;
        mc.currentScreen = null;
        Field view = Minecraft.class.getDeclaredField("renderViewEntity");
        view.setAccessible(true);
        view.set(mc, mc.thePlayer);
        Myau.tick(true);
        for (var module : Myau.modules().ordinaryModules()) {
            module.setEnabled(false);
        }
        while (channel.readOutbound() != null) {
        }
    }

    @After
    public void teardown() {
        Myau.shutdown();
        channel.finish();
        mc.thePlayer = null;
        mc.theWorld = null;
    }

    @Test public void flightMotionUsesBlocksPerSecondAndNormalizesDiagonals() {
        var flight = Myau.modules().getModule(myau.module.modules.movement.Flight.class);
        flight.mode.parseString("MOTION");
        flight.horizontal.setValue(30);
        flight.vertical.setValue(20);
        flight.setEnabled(true);
        mc.thePlayer.setPosition(0.5, 64, 0.5);
        mc.theWorld.doPreChunk(0, 0, true);
        mc.thePlayer.movementInput.moveForward = 1;
        mc.thePlayer.movementInput.moveStrafe = 1;
        mc.thePlayer.movementInput.jump = true;
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
        try {
            mc.thePlayer.moveEntity(0, -2, 0);
            assertEquals(65, mc.thePlayer.posY, 1e-9);
            assertEquals(1.5, Math.hypot(mc.thePlayer.posX - 0.5, mc.thePlayer.posZ - 0.5), 1e-9);
            mc.thePlayer.movementInput.jump = false;
            mc.thePlayer.movementInput.sneak = true;
            var move = new myau.events.MoveEvent(9, 9, 9);
            flight.onMove(move);
            assertEquals(-1, move.y, 0);
            mc.thePlayer.movementInput.jump = true;
            flight.onMove(move);
            assertEquals(0, move.y, 0);
            mc.thePlayer.movementInput.moveForward = mc.thePlayer.movementInput.moveStrafe = 0;
            flight.onMove(move);
            assertEquals(0, move.x, 0);
            assertEquals(0, move.z, 0);
            flight.horizontal.setValue(0);
            flight.vertical.setValue(0);
            mc.thePlayer.movementInput.moveForward = 1;
            mc.thePlayer.movementInput.sneak = false;
            assertTrue(Myau.movement().claim(flight));
            flight.onMove(move);
            assertEquals(0, move.x, 0);
            assertEquals(0, move.y, 0);
            assertEquals(0, move.z, 0);
        } finally { Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true); }
    }

    @Test public void flightAbilityIsScopedToPhysicsAndNeverSendsSpoofedCapabilities() {
        var flight = Myau.modules().getModule(myau.module.modules.movement.Flight.class);
        flight.setEnabled(true);
        mc.thePlayer.setPosition(0.5, 64, 0.5);
        mc.theWorld.doPreChunk(0, 0, true);
        var observed = new java.util.concurrent.atomic.AtomicBoolean();
        EventManager.register(new Object() {
            @myau.event.EventTarget public void living(myau.events.LivingUpdateEvent event) {
                assertTrue(mc.thePlayer.capabilities.allowFlying);
                assertTrue(mc.thePlayer.capabilities.isFlying);
                mc.thePlayer.sendPlayerAbilities();
                observed.set(true);
            }
        });
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
        try { mc.thePlayer.onLivingUpdate(); }
        finally { Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true); }
        assertTrue(observed.get());
        assertFalse(mc.thePlayer.capabilities.allowFlying);
        assertFalse(mc.thePlayer.capabilities.isFlying);
        Object sent;
        while ((sent = channel.readOutbound()) != null) assertFalse(sent instanceof C13PacketPlayerAbilities);
        mc.thePlayer.capabilities.allowFlying = mc.thePlayer.capabilities.isFlying = true;
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
        try { mc.thePlayer.onLivingUpdate(); }
        finally { Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true); }
        flight.setEnabled(false);
        assertTrue(mc.thePlayer.capabilities.allowFlying);
        assertTrue(mc.thePlayer.capabilities.isFlying);
    }

    @Test public void flightAbilityPreservesServerUpdatesAndRestoresAfterFailure() throws Exception {
        var flight = Myau.modules().getModule(myau.module.modules.movement.Flight.class);
        flight.setEnabled(true);
        var handler = (NetHandlerPlayClient)network.getNetHandler();
        Object listener = new Object() {
            @myau.event.EventTarget public void living(myau.events.LivingUpdateEvent event) {
                var legitimate = new net.minecraft.entity.player.PlayerCapabilities();
                legitimate.allowFlying = true;
                handler.handlePlayerAbilities(new S39PacketPlayerAbilities(legitimate));
                throw new AssertionError("flight-probe");
            }
        };
        EventManager.register(listener);
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
        try {
            assertEquals("flight-probe", assertThrows(AssertionError.class, () -> mc.thePlayer.onLivingUpdate()).getMessage());
            assertTrue(mc.thePlayer.capabilities.allowFlying);
            assertFalse(mc.thePlayer.capabilities.isFlying);
        } finally {
            EventManager.unregister(listener);
            Myau.endPlayerUpdate(mc.thePlayer, 0, 0, false);
        }
        flight.setEnabled(false);
        assertTrue(mc.thePlayer.capabilities.allowFlying);
    }

    @Test public void flightNcpPreservesRiseStrafeAndPacketOnlyYOffset() {
        var flight = Myau.modules().getModule(myau.module.modules.movement.Flight.class);
        flight.mode.parseString("NCP");
        flight.setEnabled(true);
        mc.theWorld.doPreChunk(0, 0, true);
        mc.thePlayer.setPosition(0.5, 64, 0.5);
        mc.thePlayer.moveForward = 1;
        for (int tick = 0; tick < 4; tick++) {
            mc.thePlayer.ticksExisted = tick;
            assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
            try {
                mc.thePlayer.motionX = mc.thePlayer.motionZ = 1;
                var strafe = new myau.events.StrafeEvent(1, 1, 0.02F);
                flight.onStrafe(strafe);
                assertEquals((float)(0.221 * 1.3F * 0.98F), strafe.getFriction(), 1e-8);
                assertTrue(mc.thePlayer.motionX >= 0 && mc.thePlayer.motionX < 0.0005);
                assertEquals(mc.thePlayer.motionX, mc.thePlayer.motionZ, 0);
                mc.thePlayer.motionY = -0.5;
                mc.thePlayer.setPosition(mc.thePlayer.posX + 0.1, 64, 0.5);
                mc.thePlayer.onUpdateWalkingPlayer();
                assertEquals(0, mc.thePlayer.motionY, 0);
                assertEquals(64, mc.thePlayer.posY, 0);
                boolean found = false;
                Object sent;
                while ((sent = channel.readOutbound()) != null) {
                    if (sent instanceof C03PacketPlayer packet && packet.isMoving()) {
                        double delta = packet.getPositionY() - 64;
                        assertTrue(delta > 0 && delta < 2.0E-5);
                        assertTrue(tick % 2 == 0 ? delta > 1.0E-5 : delta < 1.0E-5);
                        found = true;
                    }
                }
                assertTrue(found);
            } finally { Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true); }
            assertEquals(0, Myau.movement().walkingYOffset(), 0);
        }
    }

    @Test public void flightNcpRetainsRisePotionSneakWebAndDepthStriderRules() throws Exception {
        var flight = Myau.modules().getModule(myau.module.modules.movement.Flight.class);
        flight.mode.parseString("NCP");
        flight.setEnabled(true);
        mc.thePlayer.moveForward = 1;
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
        try {
            var strafe = new myau.events.StrafeEvent(0, 1, 0.02F);
            mc.thePlayer.addPotionEffect(new net.minecraft.potion.PotionEffect(net.minecraft.potion.Potion.moveSpeed.id, 20, 0));
            flight.onStrafe(strafe);
            assertEquals((float)(0.221 * 1.3F * 1.2), strafe.getFriction(), 1e-8);
            mc.thePlayer.addPotionEffect(new net.minecraft.potion.PotionEffect(net.minecraft.potion.Potion.moveSlowdown.id, 20, 0));
            flight.onStrafe(strafe);
            assertEquals(0.29F, strafe.getFriction(), 0);
            mc.thePlayer.movementInput.sneak = true;
            flight.onStrafe(strafe);
            assertEquals((float)0.0663000026345253, strafe.getFriction(), 0);
            Field web = net.minecraft.entity.Entity.class.getDeclaredField("isInWeb");
            web.setAccessible(true);
            web.setBoolean(mc.thePlayer, true);
            flight.onStrafe(strafe);
            assertEquals(0.105F, strafe.getFriction(), 0);
            web.setBoolean(mc.thePlayer, false);
            mc.thePlayer.movementInput.sneak = false;
            mc.thePlayer.removePotionEffectClient(net.minecraft.potion.Potion.moveSpeed.id);
            mc.thePlayer.removePotionEffectClient(net.minecraft.potion.Potion.moveSlowdown.id);
            Field water = net.minecraft.entity.Entity.class.getDeclaredField("inWater");
            water.setAccessible(true);
            water.setBoolean(mc.thePlayer, true);
            flight.onStrafe(strafe);
            assertEquals((float)0.11500000208616258, strafe.getFriction(), 0);
            var boots = new net.minecraft.item.ItemStack(Items.diamond_boots);
            boots.addEnchantment(net.minecraft.enchantment.Enchantment.depthStrider, 1);
            mc.thePlayer.inventory.armorInventory[0] = boots;
            flight.onStrafe(strafe);
            assertEquals((float)(0.11500000208616258 * 1.4304347400741908 * 1.3F), strafe.getFriction(), 1e-8);
        } finally { Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true); }
    }

    @Test public void flightAbilityKeepsServerGameModeRevocationDuringPhysics() {
        var flight = Myau.modules().getModule(myau.module.modules.movement.Flight.class);
        flight.setEnabled(true);
        mc.thePlayer.capabilities.allowFlying = mc.thePlayer.capabilities.isFlying = true;
        EventManager.register(new Object() {
            @myau.event.EventTarget public void living(myau.events.LivingUpdateEvent event) {
                mc.playerController.setGameType(WorldSettings.GameType.SURVIVAL);
            }
        });
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
        try { mc.thePlayer.onLivingUpdate(); }
        finally { Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true); }
        flight.setEnabled(false);
        assertFalse(mc.thePlayer.capabilities.allowFlying);
        assertFalse(mc.thePlayer.capabilities.isFlying);
    }

    @Test public void flightAbilityAlwaysRestoresCapabilitiesWhenPhysicsFails() {
        var flight = Myau.modules().getModule(myau.module.modules.movement.Flight.class);
        flight.setEnabled(true);
        EventManager.register(new Object() {
            @myau.event.EventTarget public void living(myau.events.LivingUpdateEvent event) {
                assertTrue(mc.thePlayer.capabilities.isFlying);
                throw new AssertionError("flight-physics-failure");
            }
        });
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
        try {
            assertEquals("flight-physics-failure", assertThrows(AssertionError.class,
                    () -> mc.thePlayer.onLivingUpdate()).getMessage());
            assertFalse(mc.thePlayer.capabilities.allowFlying);
            assertFalse(mc.thePlayer.capabilities.isFlying);
        } finally { Myau.endPlayerUpdate(mc.thePlayer, 0, 0, false); }
    }

    @Test public void flightYieldsToForeignPhysicsAndDisableReleasesItsPolicy() {
        var flight = Myau.modules().getModule(myau.module.modules.movement.Flight.class);
        flight.setEnabled(true);
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
        try {
            assertTrue(Myau.movement().abilityFlight());
            flight.setEnabled(false);
            assertFalse(Myau.movement().abilityFlight());
            Object other = new Object();
            assertTrue(Myau.movement().claim(other));
            flight.setEnabled(true);
            flight.onUpdate(new myau.events.UpdateEvent(myau.event.types.EventType.PRE, 0, 0, 0, 0));
            assertTrue(Myau.movement().owns(other));
            assertFalse(Myau.movement().abilityFlight());
        } finally { Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true); }
    }

    private NetHandlerPlayClient velocityHandler() throws Exception {
        var handler = (NetHandlerPlayClient) network.getNetHandler();
        Field world = NetHandlerPlayClient.class.getDeclaredField("clientWorldController");
        world.setAccessible(true);
        world.set(handler, mc.theWorld);
        mc.theWorld.addEntityToWorld(mc.thePlayer.getEntityId(), mc.thePlayer);
        return handler;
    }

    @Test public void velocityScalesAndReversesOnlyLocalIncomingMotion() throws Exception {
        var handler = velocityHandler();
        var velocity = Myau.modules().getModule(myau.module.modules.combat.Velocity.class);
        assertNull(Myau.modules().getModule("AntiChatSpam"));
        velocity.horizontal.setValue(50);
        velocity.vertical.setValue(25);
        var packet = new S12PacketEntityVelocity(mc.thePlayer.getEntityId(), 1, 0.8, -2);
        handler.handleEntityVelocity(packet);
        assertEquals(1, mc.thePlayer.motionX, 1e-9);
        velocity.setEnabled(true);
        handler.handleEntityVelocity(packet);
        assertEquals(0.5, mc.thePlayer.motionX, 1e-9);
        assertEquals(0.2, mc.thePlayer.motionY, 1e-9);
        assertEquals(-1, mc.thePlayer.motionZ, 1e-9);
        velocity.mode.parseString("REVERSE_MOTION");
        handler.handleEntityVelocity(packet);
        assertEquals(-0.5, mc.thePlayer.motionX, 1e-9);
        assertEquals(-0.2, mc.thePlayer.motionY, 1e-9);
        assertEquals(1, mc.thePlayer.motionZ, 1e-9);
        var other = new net.minecraft.entity.monster.EntityZombie(mc.theWorld);
        mc.theWorld.addEntityToWorld(90001, other);
        handler.handleEntityVelocity(new S12PacketEntityVelocity(90001, 1, 0.8, -2));
        assertEquals(1, other.motionX, 1e-9);
        assertEquals(0.8, other.motionY, 1e-9);
        assertEquals(-2, other.motionZ, 1e-9);
        velocity.vertical.setValue(0);
        velocity.horizontal.setValue(0);
        handler.handleEntityVelocity(packet);
        // Zero scales leave the current motion untouched instead of zeroing it.
        assertEquals(-0.5, mc.thePlayer.motionX, 1e-9);
        assertEquals(-0.2, mc.thePlayer.motionY, 1e-9);
        assertEquals(1, mc.thePlayer.motionZ, 1e-9);
        velocity.setEnabled(false);
        handler.handleEntityVelocity(packet);
        assertEquals(1, mc.thePlayer.motionX, 1e-9);
    }

    @Test public void velocityIsAppliedOnClientDeliveryUsingCurrentSettings() throws Exception {
        var handler = velocityHandler();
        var velocity = Myau.modules().getModule(myau.module.modules.combat.Velocity.class);
        velocity.setEnabled(true);
        velocity.horizontal.setValue(25);
        mc.thePlayer.motionX = 0;
        var failure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
        Thread receiver = new Thread(() -> {
            try {
                handler.handleEntityVelocity(new S12PacketEntityVelocity(mc.thePlayer.getEntityId(), 1, 1, 1));
            } catch (net.minecraft.network.ThreadQuickExitException expected) {
            } catch (Throwable error) { failure.set(error); }
        });
        receiver.start();
        receiver.join();
        assertNull(failure.get());
        assertEquals(0, mc.thePlayer.motionX, 0);
        velocity.horizontal.setValue(50);
        Field tasks = Minecraft.class.getDeclaredField("scheduledTasks");
        tasks.setAccessible(true);
        var queue = (java.util.Queue<?>)tasks.get(mc);
        Object task;
        while ((task = queue.poll()) != null) ((Runnable)task).run();
        assertEquals(0.5, mc.thePlayer.motionX, 1e-9);
    }

    @Test public void velocityExplosionTogglePreservesEffectsAndExistingMotion() throws Exception {
        var handler = velocityHandler();
        var velocity = Myau.modules().getModule(myau.module.modules.combat.Velocity.class);
        velocity.mode.parseString("REVERSE_MOTION");
        velocity.horizontal.setValue(0);
        velocity.vertical.setValue(0);
        velocity.setEnabled(true);
        var sounds = new java.util.concurrent.atomic.AtomicInteger();
        var particles = new java.util.concurrent.atomic.AtomicInteger();
        mc.theWorld.addWorldAccess((IWorldAccess)java.lang.reflect.Proxy.newProxyInstance(
                IWorldAccess.class.getClassLoader(), new Class<?>[]{IWorldAccess.class}, (proxy, method, args) -> {
                    if (method.getName().equals("playSound")) sounds.incrementAndGet();
                    if (method.getName().equals("spawnParticle")) particles.incrementAndGet();
                    return null;
                }));
        var position = new BlockPos(0, 64, 0);
        mc.theWorld.doPreChunk(0, 0, true);
        mc.thePlayer.motionX = 2;
        mc.thePlayer.motionY = 3;
        mc.thePlayer.motionZ = 4;
        var explosion = new S27PacketExplosion(0, 64, 0, 1, java.util.List.of(position), new Vec3(0.5, 1, -0.5));
        handler.handleExplosion(explosion);
        assertEquals(2.5, mc.thePlayer.motionX, 1e-9);
        assertEquals(4, mc.thePlayer.motionY, 1e-9);
        assertEquals(3.5, mc.thePlayer.motionZ, 1e-9);
        velocity.allowExplosionVelocity.setValue(false);
        mc.theWorld.setBlockState(position, Blocks.stone.getDefaultState());
        handler.handleExplosion(explosion);
        assertEquals(2.5, mc.thePlayer.motionX, 1e-9);
        assertEquals(4, mc.thePlayer.motionY, 1e-9);
        assertEquals(3.5, mc.thePlayer.motionZ, 1e-9);
        assertEquals(Blocks.air, mc.theWorld.getBlockState(position).getBlock());
        assertTrue(sounds.get() >= 2);
        assertTrue(particles.get() >= 2);
        velocity.setEnabled(false);
        handler.handleExplosion(explosion);
        assertEquals(3, mc.thePlayer.motionX, 1e-9);
        assertEquals(5, mc.thePlayer.motionY, 1e-9);
        assertEquals(3, mc.thePlayer.motionZ, 1e-9);
    }

    @Test public void phaseFiltersOnlyLocalBlockWallsAndScopesNoClip() {
        var phase = Myau.modules().getModule(myau.module.modules.movement.Phase.class);
        mc.theWorld.doPreChunk(0, 0, true);
        mc.theWorld.setBlockState(new BlockPos(0, 63, 0), Blocks.stone.getDefaultState());
        mc.theWorld.setBlockState(new BlockPos(1, 64, 0), Blocks.stone.getDefaultState());
        mc.thePlayer.setPosition(0.8, 64, 0.5);
        mc.thePlayer.noClip = false;
        assertTrue(myau.module.modules.movement.Phase.insideBlock());
        phase.setEnabled(true);
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
        try {
            var query = mc.thePlayer.getEntityBoundingBox().expand(0.1, 0.1, 0.1);
            var local = mc.theWorld.getCollidingBoundingBoxes(mc.thePlayer, query);
            assertTrue(local.stream().allMatch(box -> box.maxY <= 64));
            assertFalse(local.isEmpty());
            var other = new net.minecraft.entity.monster.EntityZombie(mc.theWorld);
            other.setPosition(0.8, 64, 0.5);
            assertTrue(mc.theWorld.getCollidingBoundingBoxes(other, query).stream().anyMatch(box -> box.maxY > 64));
            assertTrue(myau.module.modules.movement.Phase.insideBlock());
            mc.thePlayer.moveEntity(0.1, 0, 0);
            assertEquals(0.9, mc.thePlayer.posX, 1e-9);
            assertFalse(mc.thePlayer.noClip);
        } finally {
            Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
        }
        assertFalse(Myau.movement().phase());
        phase.setEnabled(false);
        assertFalse(mc.thePlayer.noClip);
        assertTrue(mc.theWorld.getCollidingBoundingBoxes(mc.thePlayer,
                mc.thePlayer.getEntityBoundingBox()).stream().anyMatch(box -> box.maxY > 64));
    }

    @Test public void phaseInsideHopperStopsAirAccelerationAndRestoresPhysicsFields() {
        var phase = Myau.modules().getModule(myau.module.modules.movement.Phase.class);
        mc.theWorld.doPreChunk(0, 0, true);
        mc.theWorld.setBlockState(new BlockPos(0, 64, 0), Blocks.hopper.getDefaultState());
        mc.thePlayer.setPosition(0.5, 64.7, 0.5);
        assertTrue(myau.module.modules.movement.Phase.insideBlock());
        mc.thePlayer.motionX = mc.thePlayer.motionY = mc.thePlayer.motionZ = 0;
        mc.thePlayer.movementInput.moveForward = 1;
        mc.thePlayer.noClip = false;
        phase.setEnabled(true);
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
        try {
            double z = mc.thePlayer.posZ;
            mc.thePlayer.onLivingUpdate();
            assertEquals(z, mc.thePlayer.posZ, 1e-9);
            assertFalse(mc.thePlayer.noClip);
            assertTrue(mc.thePlayer.jumpMovementFactor > 0);
        } finally {
            Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
        }
        phase.resetSession();
        assertFalse(Myau.movement().phaseFlight());
        assertTrue(phase.isEnabled());
    }

    @Test public void phaseOffsetsEveryFifthCollidedWalkingPacket() {
        var phase = Myau.modules().getModule(myau.module.modules.movement.Phase.class);
        mc.theWorld.doPreChunk(0, 0, true);
        mc.thePlayer.setPosition(0.5, 64, 0.5);
        mc.thePlayer.isCollidedHorizontally = true;
        mc.thePlayer.movementInput.moveForward = 1;
        phase.setEnabled(true);
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindSneak.getKeyCode(), true);
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
        try {
            for (int i = 1; i <= 5; i++) {
                var packet = new C03PacketPlayer.C04PacketPlayerPosition(1, 64, 1, false);
                phase.onPacket(new myau.events.PacketEvent(myau.event.types.EventType.SEND, packet));
                assertEquals(i == 5 ? 63 : 64, packet.getPositionY(), 0);
                assertEquals(i == 5 ? 1.2 : 1, packet.getPositionZ(), 1e-9);
            }
        } finally {
            Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
            KeyBinding.setKeyBindState(mc.gameSettings.keyBindSneak.getKeyCode(), false);
        }
        phase.setEnabled(false);
        var packet = new C03PacketPlayer.C04PacketPlayerPosition(1, 64, 1, false);
        phase.onPacket(new myau.events.PacketEvent(myau.event.types.EventType.SEND, packet));
        assertEquals(64, packet.getPositionY(), 0);
    }

    @Test public void phaseCorrectionArmsFlightAndDisableReleasesOnlyItsOwner() {
        var phase = Myau.modules().getModule(myau.module.modules.movement.Phase.class);
        mc.theWorld.doPreChunk(0, 0, true);
        mc.thePlayer.setPosition(0.5, 64, 0.5);
        phase.setEnabled(true);
        var correction = new myau.events.PlayerCorrectionEvent(80, 40);
        phase.onCorrection(correction);
        assertEquals(mc.thePlayer.rotationYaw, correction.yaw, 0);
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
        try {
            assertTrue(Myau.movement().phaseFlight());
            phase.setEnabled(false);
            assertFalse(Myau.movement().phaseFlight());
            Object other = new Object();
            assertTrue(Myau.movement().claim(other));
            phase.setEnabled(true);
            phase.onUpdate(new myau.events.UpdateEvent(myau.event.types.EventType.PRE, 0, 0, 0, 0));
            assertTrue(Myau.movement().owns(other));
            assertFalse(Myau.movement().phase());
        } finally {
            Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
        }
    }

    @Test public void phaseSneakDescendsOneBlockAndForcesPositionAndLookReport() {
        var phase = Myau.modules().getModule(myau.module.modules.movement.Phase.class);
        mc.theWorld.doPreChunk(0, 0, true);
        mc.theWorld.setBlockState(new BlockPos(0, 63, 0), Blocks.stone.getDefaultState());
        mc.thePlayer.setPosition(0.5, 64, 0.5);
        phase.setEnabled(true);
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindSneak.getKeyCode(), true);
        try {
            assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
            mc.thePlayer.onUpdateWalkingPlayer();
            assertEquals(63, mc.thePlayer.posY, 0);
            boolean reported = false;
            Object packet;
            while ((packet = channel.readOutbound()) != null) {
                if (packet instanceof C03PacketPlayer walking) {
                    assertTrue(walking.isMoving());
                    assertTrue(walking.getRotating());
                    assertEquals(63, walking.getPositionY(), 0);
                    reported = true;
                }
            }
            assertTrue(reported);
        } finally {
            Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
            KeyBinding.setKeyBindState(mc.gameSettings.keyBindSneak.getKeyCode(), false);
        }
    }

    @Test public void speedHonorsPhysicsOwnershipAndResetsCorrectionState() {
        var speed = Myau.modules().getModule(myau.module.modules.movement.Speed.class);
        speed.setEnabled(true);
        mc.theWorld.doPreChunk(0, 0, true);
        mc.theWorld.setBlockState(new BlockPos(0, 63, 0), Blocks.stone.getDefaultState());
        mc.thePlayer.setPosition(0.5, 64, 0.5);
        mc.thePlayer.onGround = true;
        mc.thePlayer.moveForward = mc.thePlayer.movementInput.moveForward = 1;
        Object scaffold = new Object();
        assertTrue(Myau.movement().claim(scaffold));
        var move = new myau.events.MoveEvent(0, 0, 0);
        speed.onMove(move);
        assertEquals(0, move.y, 0);
        assertTrue(Myau.movement().owns(scaffold));
        Myau.movement().releaseOwner(scaffold);
        speed.onMove(move);
        assertEquals(0.407, move.y, 1e-12);
        assertTrue(Myau.movement().owns(speed));
        var correction = new myau.events.PlayerCorrectionEvent(80, 40);
        speed.onCorrection(correction);
        mc.thePlayer.setPosition(0.5, 67, 0.5);
        move = new myau.events.MoveEvent(0, 0, 0);
        speed.onMove(move);
        assertEquals(0.2873, Math.hypot(move.x, move.z), 1e-12);
        speed.setEnabled(false);
        assertFalse(Myau.movement().owns(speed));
    }

    @Test public void speedRunsAtLocalDisplacementHookAndRestoresVanillaWhenDisabled() {
        var speed = Myau.modules().getModule(myau.module.modules.movement.Speed.class);
        mc.theWorld.doPreChunk(0, 0, true);
        mc.theWorld.setBlockState(new BlockPos(0, 63, 0), Blocks.stone.getDefaultState());
        mc.thePlayer.setPosition(0.5, 64, 0.5);
        mc.thePlayer.onGround = true;
        mc.thePlayer.moveForward = mc.thePlayer.movementInput.moveForward = 1;
        speed.setEnabled(true);
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
        try {
            mc.thePlayer.moveEntity(0, 0, 0);
            assertEquals(64.407, mc.thePlayer.posY, 1e-9);
            assertEquals(0.5 + (0.64 + 0.0331) * 0.91, mc.thePlayer.posZ, 1e-9);
        } finally {
            Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
        }
        assertFalse(Myau.movement().owns(speed));
        speed.setEnabled(false);
        double previous = mc.thePlayer.posZ;
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
        try {
            mc.thePlayer.moveEntity(0, 0, 0.1);
            assertEquals(previous + 0.1, mc.thePlayer.posZ, 1e-9);
        } finally {
            Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
        }
    }

    @Test public void speedLagbackDisablesWithoutLeavingAirControlModified() {
        var speed = Myau.modules().getModule(myau.module.modules.movement.Speed.class);
        speed.lagBack.setValue(true);
        speed.setEnabled(true);
        float airControl = mc.thePlayer.jumpMovementFactor;
        speed.onCorrection(new myau.events.PlayerCorrectionEvent(0, 0));
        assertFalse(speed.isEnabled());
        assertFalse(speed.isOperational());
        assertEquals(airControl, mc.thePlayer.jumpMovementFactor, 0);
    }

    @Test public void itemUseAnimationsControlTheExtraSwingWhateverTheHitTarget() throws Exception {
        var pos = new BlockPos(0, 64, 0);
        var airPos = new BlockPos(1, 64, 0);
        mc.theWorld.doPreChunk(0, 0, true);
        mc.theWorld.setBlockState(pos, Blocks.stone.getDefaultState());
        var targets = new ArrayList<MovingObjectPosition>();
        targets.add(null);
        targets.add(new MovingObjectPosition(MovingObjectPosition.MovingObjectType.MISS, new Vec3(0, 64, 0), EnumFacing.UP, pos));
        targets.add(new MovingObjectPosition(mc.thePlayer));
        targets.add(new MovingObjectPosition(new Vec3(1, 64, 0), EnumFacing.UP, airPos));
        targets.add(new MovingObjectPosition(new Vec3(0, 64, 0), null, pos));
        for (EnumFacing face : EnumFacing.values()) {
            targets.add(new MovingObjectPosition(new Vec3(0, 64, 0), face, pos));
        }
        var click = Minecraft.class.getDeclaredMethod("clickMouse");
        click.setAccessible(true);
        for (Item item : new Item[] {Items.diamond_sword, Items.apple, Items.potionitem, Items.bow}) {
            for (MovingObjectPosition target : targets) {
                var stack = new ItemStack(item);
                mc.thePlayer.inventory.mainInventory[0] = stack;
                mc.thePlayer.setItemInUse(stack, stack.getMaxItemUseDuration());
                mc.thePlayer.isSwingInProgress = false;
                mc.objectMouseOver = target;
                click.invoke(mc);
                assertTrue("Item use animations swing without a block-face gate",
                        mc.thePlayer.isSwingInProgress);
                assertSame(stack, mc.thePlayer.getItemInUse());
                assertEquals(stack.getMaxItemUseDuration(), mc.thePlayer.getItemInUseCount());
                assertNull("Send Animations is off, so item-use swings stay local", channel.readOutbound());
            }
        }
        Myau.settings().itemUseAnimations.setValue(false);
        try {
            mc.objectMouseOver = new MovingObjectPosition(new Vec3(0, 64, 0), EnumFacing.UP, pos);
            mc.thePlayer.isSwingInProgress = false;
            click.invoke(mc);
            assertFalse("Turning the setting off removes the extra swing", mc.thePlayer.isSwingInProgress);
        } finally {
            Myau.settings().itemUseAnimations.setValue(true);
        }
    }

    @Test public void restrictedItemUseAnimationsRequireAnInRangeBlockFace() throws Exception {
        var client = Myau.settings();
        client.allowOutsideBlockFaces.setValue(false);
        client.sendAnimations.setValue(true);
        mc.thePlayer.setPosition(0.5, 64, 0.5);
        double eyeY = mc.thePlayer.getPositionEyes(1).yCoord;
        var pos = new BlockPos(5, eyeY, 0);
        mc.theWorld.doPreChunk(0, 0, true);
        mc.theWorld.setBlockState(pos, Blocks.stone.getDefaultState());
        var hit = new Vec3(5, eyeY, 0.5);
        var targets = new ArrayList<MovingObjectPosition>();
        targets.add(null);
        targets.add(new MovingObjectPosition(MovingObjectPosition.MovingObjectType.MISS, hit, EnumFacing.WEST, pos));
        targets.add(new MovingObjectPosition(mc.thePlayer));
        targets.add(new MovingObjectPosition(hit, null, pos));
        targets.add(new MovingObjectPosition(hit, EnumFacing.WEST, pos.add(0, 0, 1)));
        var missingHitPoint = new MovingObjectPosition(hit, EnumFacing.WEST, pos);
        missingHitPoint.hitVec = null;
        targets.add(missingHitPoint);
        var click = Minecraft.class.getDeclaredMethod("clickMouse");
        click.setAccessible(true);
        var held = Minecraft.class.getDeclaredMethod("sendClickBlockToController", boolean.class);
        held.setAccessible(true);
        for (Item item : new Item[] {Items.diamond_sword, Items.apple, Items.potionitem, Items.bow}) {
            var stack = new ItemStack(item);
            mc.thePlayer.inventory.mainInventory[0] = stack;
            mc.thePlayer.setItemInUse(stack, stack.getMaxItemUseDuration());
            for (MovingObjectPosition target : targets) {
                mc.objectMouseOver = target;
                for (boolean holding : new boolean[] {false, true}) {
                    mc.thePlayer.isSwingInProgress = false;
                    if (holding) held.invoke(mc, true);
                    else click.invoke(mc);
                    assertFalse("Non-block, empty or invalid faces must not swing", mc.thePlayer.isSwingInProgress);
                    assertNull("Rejected swings must not send animation packets", channel.readOutbound());
                }
            }
            mc.objectMouseOver = new MovingObjectPosition(hit, EnumFacing.WEST, pos);
            mc.thePlayer.isSwingInProgress = false;
            click.invoke(mc);
            assertTrue("A face exactly at survival reach is allowed", mc.thePlayer.isSwingInProgress);
            assertTrue(channel.readOutbound() instanceof C0APacketAnimation);
            assertNull(channel.readOutbound());
            assertSame("The extra swing does not interrupt item use", stack, mc.thePlayer.getItemInUse());

            mc.thePlayer.setPosition(0.49, 64, 0.5);
            mc.thePlayer.isSwingInProgress = false;
            click.invoke(mc);
            held.invoke(mc, true);
            assertFalse("A valid face just beyond reach is not enough", mc.thePlayer.isSwingInProgress);
            assertNull(channel.readOutbound());
            mc.thePlayer.setPosition(0.5, 64, 0.5);
        }
        client.allowMultiActions.setValue(true);
        assertTrue(Myau.allowMultiActions(null));
        mc.thePlayer.setPosition(0.49, 64, 0.5);
        assertFalse("Concurrent actions must not bypass the gate", Myau.allowMultiActions(null));
        assertFalse(Myau.sendSwingAnimation());
        mc.playerController.setGameType(WorldSettings.GameType.CREATIVE);
        assertTrue("Use the controller's creative reach, not a hard-coded limit", Myau.itemUseAnimation(null));
        assertTrue(Myau.sendSwingAnimation());
        client.allowOutsideBlockFaces.setValue(true);
        mc.objectMouseOver = null;
        assertTrue("Re-enabling the child restores unrestricted swings", Myau.itemUseAnimation(null));
        client.allowOutsideBlockFaces.setValue(false);
        mc.thePlayer.stopUsingItem();
        mc.thePlayer.isSwingInProgress = false;
        click.invoke(mc);
        assertTrue("Normal swings outside item use remain available", mc.thePlayer.isSwingInProgress);
        assertTrue(channel.readOutbound() instanceof C0APacketAnimation);
    }

    @Test public void heldAttackDoesNotGenerateItemUseSwings() throws Exception {
        var pos = new BlockPos(0, 64, 0);
        mc.theWorld.doPreChunk(0, 0, true);
        mc.theWorld.setBlockState(pos, Blocks.stone.getDefaultState());
        var stack = new ItemStack(Items.diamond_sword);
        mc.thePlayer.inventory.mainInventory[0] = stack;
        mc.thePlayer.setItemInUse(stack, stack.getMaxItemUseDuration());
        mc.objectMouseOver = new MovingObjectPosition(new Vec3(0, 64, 0), EnumFacing.UP, pos);
        var held = Minecraft.class.getDeclaredMethod("sendClickBlockToController", boolean.class);
        held.setAccessible(true);
        Myau.settings().sendAnimations.setValue(true);
        for (int tick = 0; tick < 20; tick++) {
            held.invoke(mc, true);
            assertFalse("Holding attack during item use must not generate swings", mc.thePlayer.isSwingInProgress);
            assertNull("Holding attack must not generate animation packets", channel.readOutbound());
        }
        assertFalse(mc.playerController.getIsHittingBlock());
        assertEquals(Blocks.stone, mc.theWorld.getBlockState(pos).getBlock());
        assertTrue(mc.thePlayer.isBlocking());
        mc.thePlayer.isSwingInProgress = false;
        held.invoke(mc, false);
        assertFalse(mc.thePlayer.isSwingInProgress);
        for (MovingObjectPosition target : new MovingObjectPosition[] {
                null, new MovingObjectPosition(mc.thePlayer),
                new MovingObjectPosition(MovingObjectPosition.MovingObjectType.MISS, new Vec3(0, 64, 0), EnumFacing.UP, pos),
                new MovingObjectPosition(new Vec3(0, 64, 0), null, pos),
                new MovingObjectPosition(new Vec3(1, 64, 0), EnumFacing.UP, new BlockPos(1, 64, 0))}) {
            mc.objectMouseOver = target;
            mc.thePlayer.isSwingInProgress = false;
            held.invoke(mc, true);
            assertFalse("Holding attack must not swing at any hit target", mc.thePlayer.isSwingInProgress);
            assertNull(channel.readOutbound());
            assertFalse(mc.playerController.getIsHittingBlock());
        }
    }

    @Test public void moduleAttackClicksStillSwingDuringItemUseWithoutRepeating() throws Exception {
        var stack = new ItemStack(Items.diamond_sword);
        mc.thePlayer.inventory.mainInventory[0] = stack;
        mc.thePlayer.setItemInUse(stack, stack.getMaxItemUseDuration());
        mc.objectMouseOver = new MovingObjectPosition(MovingObjectPosition.MovingObjectType.MISS,
                new Vec3(0, 64, 0), EnumFacing.UP, new BlockPos(0, 64, 0));
        Myau.settings().sendAnimations.setValue(true);
        var held = Minecraft.class.getDeclaredMethod("sendClickBlockToController", boolean.class);
        held.setAccessible(true);
        for (Object owner : new Object[] {Myau.modules().getModule(Aura.class),
                Myau.modules().getModule(AutoClicker.class)}) {
            assertNotNull(owner);
            mc.thePlayer.isSwingInProgress = false;
            Myau.combatActions().runInput(owner, true, () -> true, () -> mc.myauClick(true));
            assertTrue("An explicit module click still swings", mc.thePlayer.isSwingInProgress);
            assertTrue(channel.readOutbound() instanceof C0APacketAnimation);
            assertNull(channel.readOutbound());
            mc.thePlayer.isSwingInProgress = false;
            for (int tick = 0; tick < 20; tick++) held.invoke(mc, true);
            assertFalse("A module click must not start automatic held swings", mc.thePlayer.isSwingInProgress);
            assertNull(channel.readOutbound());
            assertSame(stack, mc.thePlayer.getItemInUse());
        }
    }

    @Test
    public void queuedBlockHitRunsOnTheFirstUnblockedTickWithoutMissCooldown() throws Exception {
        var pending = Minecraft.class.getDeclaredField("pendingAttackAfterBlock");
        pending.setAccessible(true);
        var cooldown = Minecraft.class.getDeclaredField("leftClickCounter");
        cooldown.setAccessible(true);
        var process = Minecraft.class.getDeclaredMethod("processPendingBlockAttack", boolean.class);
        process.setAccessible(true);
        var target = new net.minecraft.entity.monster.EntityZombie(mc.theWorld);
        mc.theWorld.addEntityToWorld(90002, target);
        mc.objectMouseOver = new MovingObjectPosition(target);
        Myau.settings().itemUseAnimations.setValue(false);
        pending.setBoolean(mc, true);
        cooldown.setInt(mc, 2);
        try {
            process.invoke(mc, true);
            assertFalse("The buffered attack runs immediately once item use ends", pending.getBoolean(mc));
            assertEquals("The stale miss cooldown is removed for this hit", 0, cooldown.getInt(mc));
            assertTrue(channel.readOutbound() instanceof C0APacketAnimation);
            assertTrue(channel.readOutbound() instanceof C02PacketUseEntity);
            assertNull(channel.readOutbound());
        } finally {
            pending.setBoolean(mc, false);
            cooldown.setInt(mc, 0);
            mc.objectMouseOver = null;
            Myau.settings().itemUseAnimations.setValue(true);
        }
    }

    @Test public void snapStepIsTunableAndTickStillLandsOnTheTarget() {
        float yaw = mc.thePlayer.rotationYaw, pitch = mc.thePlayer.rotationPitch;
        try {
            Myau.settings().unlockInteractions.setValue(true);
            Myau.settings().interactionSnapStep.setValue(10);
            Myau.settings().interactionRotation.setValue(1);
            Myau.rotations().resetRotationState();
            mc.thePlayer.rotationYaw = mc.thePlayer.rotationPitch = 0;
            assertFalse("A Snap step defers the action", Myau.interactions().aim(null, 90, 0));
            Myau.rotations().frame(1);
            assertEquals(10, mc.thePlayer.rotationYaw, 0.001F);
            int steps = 1;
            while (steps < 12 && !Myau.interactions().aim(null, 90, 0)) {
                Myau.rotations().frame(1);
                steps++;
            }
            assertEquals("Snap reaches the target in bounded steps", 9, steps);
            assertEquals(90, mc.thePlayer.rotationYaw, 0.001F);

            Myau.rotations().resetRotationState();
            mc.thePlayer.rotationYaw = mc.thePlayer.rotationPitch = 0;
            Myau.settings().interactionRotation.setValue(2);
            assertTrue("Tick applies the aim directly", Myau.interactions().aim(null, 90, 30));
            Myau.rotations().frame(1);
            assertEquals(90, mc.thePlayer.rotationYaw, 0.001F);
            assertEquals(30, mc.thePlayer.rotationPitch, 0.001F);

            Myau.settings().interactionRotation.setValue(0);
            Myau.rotations().resetRotationState();
            mc.thePlayer.rotationYaw = 0;
            assertTrue("Rotationless keeps the winning aim", Myau.interactions().aim(null, 90, 0));
            assertEquals(0, mc.thePlayer.rotationYaw, 0);
            Myau.settings().unlockInteractions.setValue(false);
            Myau.settings().interactionRotation.setValue(1);
            assertTrue(Myau.interactions().aim(null, 90, 0));
            assertEquals("The policy is inactive while Unlock Interactions is off",
                    0, mc.thePlayer.rotationYaw, 0);
        } finally {
            Myau.settings().unlockInteractions.setValue(true);
            Myau.settings().interactionRotation.setValue(0);
            Myau.settings().interactionSnapStep.setValue(45);
            Myau.rotations().resetRotationState();
            mc.thePlayer.rotationYaw = yaw;
            mc.thePlayer.rotationPitch = pitch;
        }
    }

    @Test public void ordinarySwingsStillSendAnimationPackets() {
        mc.thePlayer.clearItemInUse();
        mc.thePlayer.isSwingInProgress = false;
        mc.thePlayer.swingItem();
        assertTrue(mc.thePlayer.isSwingInProgress);
        assertTrue(channel.readOutbound() instanceof C0APacketAnimation);
        assertNull(channel.readOutbound());
    }

    @Test public void blockingModelUsesLegacyArmYawForPlayerAndArmor() {
        for (net.minecraft.client.model.ModelBiped model : new net.minecraft.client.model.ModelBiped[] {
                new net.minecraft.client.model.ModelBiped(1.0F),
                new net.minecraft.client.model.ModelPlayer(0.0F, false),
                new net.minecraft.client.model.ModelPlayer(0.0F, true)}) {
            model.heldItemRight = 3;
            model.setRotationAngles(0, 0, 0, 0, 0, 0.0625F, mc.thePlayer);
            assertEquals(0.0F, model.bipedRightArm.rotateAngleY, 0.000001F);
            assertEquals(-((float)Math.PI / 10.0F) * 3, model.bipedRightArm.rotateAngleX, 0.000001F);
            model.heldItemRight = 1;
            model.setRotationAngles(0, 0, 0, 0, 0, 0.0625F, mc.thePlayer);
            assertEquals(-((float)Math.PI / 10.0F), model.bipedRightArm.rotateAngleX, 0.000001F);
        }
    }

    @Test public void focusLossClearsGameBindsEvenWhenAMenuAlreadyOwnsFocus() {
        var forward=mc.gameSettings.keyBindForward;
        var attack=mc.gameSettings.keyBindAttack;
        KeyBinding.setKeyBindState(forward.getKeyCode(),true);
        KeyBinding.setKeyBindState(attack.getKeyCode(),true);
        KeyBinding.onTick(forward.getKeyCode());
        mc.inGameHasFocus=false;
        mc.currentScreen=new net.minecraft.client.gui.GuiScreen() {};
        mc.setIngameNotInFocus();
        assertFalse(forward.isKeyDown());assertFalse(attack.isKeyDown());assertFalse(forward.isPressed());
    }

    @Test public void quittingWorldUnloadCompletesWithoutDrawingLoadingScreen() throws Exception {
        checkWorldUnload(true);
    }

    @Test public void ordinaryWorldUnloadStillUpdatesLoadingScreen() throws Exception {
        checkWorldUnload(false);
    }

    private void checkWorldUnload(boolean quitting) throws Exception {
        Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) unsafeField.get(null);
        Map<Field, Object> previous = new LinkedHashMap<>();
        AtomicInteger flushed = new AtomicInteger();
        try {
            // Allocate only the loading screen/renderer: their constructors require an OpenGL context.
            var screen = (LoadingScreenRenderer) unsafe.allocateInstance(
                    quitting ? LoadingScreenRenderer.class : HeadlessLoadingScreen.class);
            Field owner = LoadingScreenRenderer.class.getDeclaredField("mc");
            owner.setAccessible(true);
            owner.set(screen, mc);
            var renderer = (net.minecraft.client.renderer.EntityRenderer) unsafe.allocateInstance(
                    net.minecraft.client.renderer.EntityRenderer.class);
            Field maps = renderer.getClass().getDeclaredField("theMapItemRenderer");
            maps.setAccessible(true);
            maps.set(renderer, new net.minecraft.client.gui.MapItemRenderer(null));
            replaceGameField(previous, "running", !quitting);
            replaceGameField(previous, "loadingScreen", screen);
            replaceGameField(previous, "guiAchievement", new net.minecraft.client.gui.achievement.GuiAchievement(mc));
            replaceGameField(previous, "entityRenderer", renderer);
            replaceGameField(previous, "mcSoundHandler", new net.minecraft.client.audio.SoundHandler(null, mc.gameSettings));
            replaceGameField(previous, "saveLoader", java.lang.reflect.Proxy.newProxyInstance(
                    net.minecraft.world.storage.ISaveFormat.class.getClassLoader(),
                    new Class<?>[]{net.minecraft.world.storage.ISaveFormat.class}, (proxy, method, args) -> {
                        if (method.getName().equals("flushCache")) flushed.incrementAndGet();
                        return null;
                    }));
            mc.theWorld = null; // The player and save-cache cleanup must still run after the loading-screen step.
            assertNotNull(mc.thePlayer);
            mc.loadWorld(null);
            assertNull(mc.thePlayer);
            assertNull(mc.theWorld);
            assertEquals(1, flushed.get());
            if (!quitting) assertEquals(2, ((HeadlessLoadingScreen) screen).updates);
        } finally {
            for (var entry : previous.entrySet()) entry.getKey().set(mc, entry.getValue());
        }
    }

    private static void replaceGameField(Map<Field, Object> previous, String name, Object value) throws Exception {
        Field field = Minecraft.class.getDeclaredField(name);
        field.setAccessible(true);
        previous.put(field, field.get(mc));
        field.set(mc, value);
    }

    private static final class HeadlessLoadingScreen extends LoadingScreenRenderer {
        int updates;
        private HeadlessLoadingScreen() { super(null); }
        @Override public void resetProgressAndMessage(String message) { updates++; }
        @Override public void displayLoadingString(String message) { updates++; }
    }

    @Test
    public void playerChatUsesTheStandardSinglePacketPath() {
        String message = "a".repeat(100);
        mc.thePlayer.sendChatMessage(message);
        C01PacketChatMessage packet = (C01PacketChatMessage) channel.readOutbound();
        assertEquals(message, packet.getMessage());
        assertNull(channel.readOutbound());
    }

    @Test
    public void longLocalCommandsAreConsumedBeforePacketTruncation() {
        Myau.modules().getModule("Sprint").setEnabled(false);
        mc.thePlayer.sendChatMessage(".toggle "
                + " ".repeat(150) + "sprint");
        assertTrue(Myau.modules().getModule("Sprint").isEnabled());
        assertNull(channel.readOutbound());
    }

    @Test
    public void bothSendOverloadsShareEventsAndRetainCompletionListeners() {
        AtomicInteger observed = new AtomicInteger(), completed = new AtomicInteger();
        EventManager.register(new Object() {
            @EventTarget
            public void packet(PacketEvent e) {
                if (e.getType() == EventType.SEND)
                    observed.incrementAndGet();
            }
        });
        Object owner = new Object();
        Myau.packets().blink.acquire(owner);
        C03PacketPlayer first = new C03PacketPlayer(), second = new C03PacketPlayer();
        network.sendPacket(first);
        network.sendPacket(second, (GenericFutureListener<Future<? super Void>>) future -> {
            assertTrue(future.isSuccess());
            completed.incrementAndGet();
        });
        assertEquals(2, observed.get());
        assertNull(channel.readOutbound());
        assertEquals(0, completed.get());
        Myau.packets().blink.release(owner, true);
        channel.runPendingTasks();
        assertSame(first, channel.readOutbound());
        assertSame(second, channel.readOutbound());
        assertEquals(1, completed.get());
        assertEquals(2, observed.get());
    }

    @Test
    public void cancellationAndDisconnectCompleteListenersWithFailure() {
        AtomicInteger failures = new AtomicInteger();
        Object observer = new Object() {
            @EventTarget
            public void packet(PacketEvent e) {
                e.setCancelled(true);
            }
        };
        EventManager.register(observer);
        GenericFutureListener<Future<? super Void>> listener = f -> {
            assertFalse(f.isSuccess());
            failures.incrementAndGet();
        };
        network.sendPacket(new C03PacketPlayer(), listener);
        channel.runPendingTasks();
        assertNull(channel.readOutbound());
        EventManager.unregister(observer);
        Myau.packets().blink.acquire(this);
        network.sendPacket(new C03PacketPlayer(), listener);
        Myau.disconnected(network);
        channel.runPendingTasks();
        assertEquals(2, failures.get());
        assertEquals(0, Myau.packets().blink.size());
    }

    @Test
    public void localCommandsAreConsumedBeforePacketObserversAndQueues() {
        network.sendPacket(new C01PacketChatMessage(".toggle fastplace"));
        assertTrue(Myau.modules().getModule(FastPlace.class).isEnabled());
        assertNull(channel.readOutbound());
    }

    @Test
    public void actualKeyDispatchTogglesLinkedSharedKeyGroupOnceAndHonorsLock() {
        FastPlace first = Myau.modules().getModule(FastPlace.class);
        var second = Myau.modules().getModule(AimAssist.class);
        Myau.modules().setLinkedModules(first, List.of(second));
        first.setKey(19);
        second.setKey(19);

        Myau.input(19, true);
        assertTrue(first.isEnabled());
        assertTrue(second.isEnabled());
        Myau.input(19, false);

        second.setLocked(true);
        Myau.input(19, true);
        assertTrue(first.isEnabled());
        assertTrue(second.isEnabled());
    }

    @Test
    public void receiveCancellationPassesThroughNetworkManager() {
        AtomicInteger observed = new AtomicInteger();
        EventManager.register(new Object() {
            @EventTarget
            public void packet(PacketEvent e) {
                if (e.getType() == EventType.RECEIVE) {
                    observed.incrementAndGet();
                    e.setCancelled(true);
                }
            }
        });
        channel.writeInbound(new S03PacketTimeUpdate());
        assertEquals(1, observed.get());
    }

    @Test
    public void walkingPacketsUseSilentAnglesThenRestoreCamera() throws Exception {
        mc.thePlayer.rotationYaw = 30;
        mc.thePlayer.rotationPitch = 10;
        EventManager.register(new Object() {
            @EventTarget
            public void update(UpdateEvent e) {
                if (e.getType() == EventType.PRE)
                    e.setRotation(70, 25, 3);
            }
        });
        mc.thePlayer.onUpdateWalkingPlayer();
        C03PacketPlayer movement = null;
        Object packet;
        while ((packet = channel.readOutbound()) != null)
            if (packet instanceof C03PacketPlayer c)
                movement = c;
        assertNotNull(movement);
        assertEquals(70, movement.getYaw(), 0.001);
        assertEquals(25, movement.getPitch(), 0.001);
        assertEquals(30, mc.thePlayer.rotationYaw, 0.001);
        assertEquals(10, mc.thePlayer.rotationPitch, 0.001);
    }

    @Test
    public void cameraRotationClaimsArbitrateAndReleaseStopsInterpolation() {
        RotationManager manager = Myau.rotations();
        Object aura = new Object(), scaffold = new Object();
        mc.thePlayer.rotationYaw = 10;
        mc.thePlayer.rotationPitch = 20;
        assertTrue(manager.requestRotation(aura, 40, 120, 3, true));
        assertFalse(manager.requestRotation(scaffold, 45, 30, 3, true));
        assertTrue(manager.requestRotation(scaffold, 50, 120, 4, true));
        manager.frame(1);
        assertEquals(50, mc.thePlayer.rotationYaw, 0.001);
        assertEquals(90, mc.thePlayer.rotationPitch, 0.001);
        assertFalse(manager.cancelOwner(aura));
        assertTrue(manager.requestRotation(scaffold, 55, -120, 1, true));
        manager.frame(1);
        assertEquals(55, mc.thePlayer.rotationYaw, 0.001);
        assertEquals(-90, mc.thePlayer.rotationPitch, 0.001);
        assertTrue(manager.requestRotation(scaffold, 60, 0, 1, true));
        manager.frame(0.75F);
        float yaw = mc.thePlayer.rotationYaw, pitch = mc.thePlayer.rotationPitch;
        manager.frame(0.25F);
        assertEquals(yaw, mc.thePlayer.rotationYaw, 0.001);
        assertEquals(pitch, mc.thePlayer.rotationPitch, 0.001);
        assertTrue(manager.release(scaffold));
        manager.frame(2);
        assertEquals(yaw, mc.thePlayer.rotationYaw, 0.001);
        assertEquals(pitch, mc.thePlayer.rotationPitch, 0.001);
        manager.resetRotationState();
        assertTrue(manager.requestRotation(aura, 60, 0, 3, true));
    }

    @Test
    public void sprintAndJumpHooksRespectToggleAndSessionReset() {
        Sprint sprint = Myau.modules().getModule(Sprint.class);
        sprint.setEnabled(true);
        Myau.tick(true);
        assertTrue(mc.gameSettings.keyBindSprint.isKeyDown());
        sprint.setEnabled(false);
        assertFalse(mc.gameSettings.keyBindSprint.isKeyDown());
        assertEquals(10, Myau.jumpDelay(mc.thePlayer, 10));
        Myau.settings().noJumpDelay.setValue(true);
        assertEquals(0, Myau.jumpDelay(mc.thePlayer, 10));
        Myau.settings().noJumpDelay.setValue(false);
        assertEquals(10, Myau.jumpDelay(mc.thePlayer, 10));
        sprint.setEnabled(true);
        Myau.tick(true);
        Myau.resetSession();
        assertFalse(mc.gameSettings.keyBindSprint.isKeyDown());
        assertTrue(sprint.isEnabled());
    }

    @Test
    public void fastPlaceAndAutoToolUseRealInventoryAndRespectManualSlotChanges() {
        FastPlace place = Myau.modules().getModule(FastPlace.class);
        place.placeFix.setValue(false);
        place.skipObsidian.setValue(false);
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Blocks.stone);
        mc.myauSetRightClickDelay(3);
        Myau.tick(true);
        assertEquals(3, mc.myauGetRightClickDelay());
        place.setEnabled(true);
        Myau.tick(true);
        assertEquals(0, mc.myauGetRightClickDelay());
        mc.theWorld.doPreChunk(0, 0, true);
        BlockPos pos = new BlockPos(0, 64, 0);
        mc.theWorld.setBlockState(pos, Blocks.stone.getDefaultState());
        mc.objectMouseOver = new MovingObjectPosition(new Vec3(0, 64, 0), EnumFacing.UP, pos);
        mc.thePlayer.inventory.mainInventory[2] = new ItemStack(Items.diamond_pickaxe);
        AutoTool tool = Myau.modules().getModule(AutoTool.class);
        tool.sneakOnly.setValue(false);
        tool.setEnabled(true);
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindAttack.getKeyCode(), true);
        Myau.tick(true);
        assertEquals(2, mc.thePlayer.inventory.currentItem);
        tool.setEnabled(false);
        assertEquals(0, mc.thePlayer.inventory.currentItem);
        tool.setEnabled(true);
        Myau.tick(true);
        assertEquals(2, mc.thePlayer.inventory.currentItem);
        mc.thePlayer.inventory.currentItem = 4;
        tool.setEnabled(false);
        assertEquals(4, mc.thePlayer.inventory.currentItem);
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindAttack.getKeyCode(), false);
    }

    @Test
    public void keepSprintPreservesVanillaMultiplierWhenDisabled() {
        KeepSprint keep = Myau.modules().getModule(KeepSprint.class);
        assertEquals(0.6, Myau.sprintMultiplier(mc.thePlayer, 0.6), 0.001);
        keep.setEnabled(true);
        assertEquals(1.0, Myau.sprintMultiplier(mc.thePlayer, 0.6), 0.001);
        keep.slowdown.setValue(50);
        assertEquals(0.8, Myau.sprintMultiplier(mc.thePlayer, 0.6), 0.001);
        keep.groundOnly.setValue(true);
        mc.thePlayer.onGround = false;
        assertEquals(0.6, Myau.sprintMultiplier(mc.thePlayer, 0.6), 0.001);
    }

    @Test
    public void missingWorldDoesNotRunModuleLogic() {
        for (var module : Myau.modules().ordinaryModules()) {
            module.setEnabled(true);
        }
        Myau.resetSession();
        mc.thePlayer = null;
        mc.theWorld = null;
        Myau.tick(true);
        Myau.tick(false);
        Myau.frame(0.5f);
    }

    @Test
    public void wakeUpWithoutBedRestoresStateWithoutMovingOrChangingSpawn() throws Exception {
        var player = mc.thePlayer;
        player.setPosition(3.5, 64.0, 7.5);
        BlockPos spawn = new BlockPos(8, 64, 8);
        player.setSpawnPoint(spawn, true);
        for (BlockPos location : new BlockPos[] {null, new BlockPos(3, 64, 7)}) {
            player.playerLocation = location;
            Field sleeping = net.minecraft.entity.player.EntityPlayer.class.getDeclaredField("sleeping");
            sleeping.setAccessible(true);
            sleeping.setBoolean(player, true);
            player.width = 0.2F;
            player.height = 0.2F;
            player.wakeUpPlayer(false, false, false);
            assertFalse(player.isPlayerSleeping());
            assertEquals(100, player.getSleepTimer());
            assertEquals(0.6F, player.width, 0.0F);
            assertEquals(1.8F, player.height, 0.0F);
            assertEquals(3.5, player.posX, 0.0);
            assertEquals(64.0, player.posY, 0.0);
            assertEquals(7.5, player.posZ, 0.0);
            assertEquals(spawn, player.getBedLocation());
            assertTrue(player.isSpawnForced());
        }
    }

    @Test
    public void wakeUpFromExistingBedStillClearsOccupancyAndSetsSpawn() throws Exception {
        mc.theWorld.doPreChunk(0, 0, true);
        BlockPos bed = new BlockPos(5, 64, 5);
        assertTrue(mc.theWorld.setBlockState(bed, Blocks.bed.getDefaultState()
                .withProperty(net.minecraft.block.BlockBed.OCCUPIED, true)));
        mc.thePlayer.playerLocation = bed;
        Field sleeping = net.minecraft.entity.player.EntityPlayer.class.getDeclaredField("sleeping");
        sleeping.setAccessible(true);
        sleeping.setBoolean(mc.thePlayer, true);
        mc.thePlayer.wakeUpPlayer(true, false, true);
        assertFalse(mc.thePlayer.isPlayerSleeping());
        assertEquals(0, mc.thePlayer.getSleepTimer());
        assertFalse(mc.theWorld.getBlockState(bed).getValue(net.minecraft.block.BlockBed.OCCUPIED));
        assertEquals(bed, mc.thePlayer.getBedLocation());
        assertFalse(mc.thePlayer.isSpawnForced());
        assertEquals(0.6F, mc.thePlayer.width, 0.0F);
        assertEquals(1.8F, mc.thePlayer.height, 0.0F);
    }

    @Test
    public void scheduledWakeAnimationWithoutBedCompletesAndAllowsLaterTasks() throws Exception {
        NetHandlerPlayClient handler = (NetHandlerPlayClient) network.getNetHandler();
        Field world = NetHandlerPlayClient.class.getDeclaredField("clientWorldController");
        world.setAccessible(true);
        world.set(handler, mc.theWorld);
        Field sleeping = net.minecraft.entity.player.EntityPlayer.class.getDeclaredField("sleeping");
        sleeping.setAccessible(true);
        sleeping.setBoolean(mc.thePlayer, true);
        assertNull(mc.thePlayer.playerLocation);
        Thread receive = new Thread(() -> {
            for (int i = 0; i < 4; i++) channel.writeInbound(new S0BPacketAnimation(mc.thePlayer, 2));
        });
        receive.start();
        receive.join(3000);
        assertFalse(receive.isAlive());
        assertTrue(mc.thePlayer.isPlayerSleeping());
        Field tasks = Minecraft.class.getDeclaredField("scheduledTasks");
        tasks.setAccessible(true);
        var pending = new ArrayList<>((Queue<java.util.concurrent.FutureTask<?>>) tasks.get(mc));
        assertEquals(4, pending.size());
        mc.myauRunScheduledTasks();
        for (var task : pending) task.get();
        assertFalse(mc.thePlayer.isPlayerSleeping());
        assertEquals(100, mc.thePlayer.getSleepTimer());
        assertEquals(42, mc.addScheduledTask(() -> 42).get().intValue());
    }

    @Test
    public void schedulerCallbacksDoNotHoldTheSubmissionLock() throws Exception {
        var started = new java.util.concurrent.CountDownLatch(1);
        var queued = new java.util.concurrent.CountDownLatch(1);
        var finished = new AtomicInteger();
        Thread first = new Thread(() -> mc.addScheduledTask(() -> {
            started.countDown();
            try {
                assertTrue(queued.await(3, java.util.concurrent.TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            synchronized (Myau.packets()) {
                finished.incrementAndGet();
            }
        }));
        first.start();
        first.join();
        Thread second = new Thread(() -> {
            try {
                assertTrue(started.await(3, java.util.concurrent.TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            synchronized (Myau.packets()) {
                mc.addScheduledTask(finished::incrementAndGet);
                queued.countDown();
            }
        });
        second.start();
        mc.myauRunScheduledTasks();
        second.join(4000);
        assertFalse(second.isAlive());
        assertEquals(2, finished.get());
    }

    @Test
    public void customPayloadBranchesReleaseDecodedBuffersAndPreserveCallerOwnership() throws Exception {
        Field clientThread = Minecraft.class.getDeclaredField("mcThread");
        clientThread.setAccessible(true);
        Thread previousThread = (Thread) clientThread.get(mc);
        clientThread.set(mc, Thread.currentThread());
        try {
            assertTrue(mc.isCallingFromMinecraftThread());
            NetHandlerPlayClient handler = (NetHandlerPlayClient) network.getNetHandler();
            for (String channelName : new String[] {"MC|Brand", "MC|BOpen", "MC|RPack"}) {
                S3FPacketCustomPayload packet = decodedPayload(channelName, false);
                handler.handleCustomPayload(packet);
                assertEquals(channelName, 0, packet.getBufferData().refCnt());
            }

            S3FPacketCustomPayload trades = decodedPayload("MC|TrList", false);
            handler.handleCustomPayload(trades);
            assertEquals(0, trades.getBufferData().refCnt());

            S3FPacketCustomPayload malformedTrades = decodedPayload("MC|TrList", true);
            assertThrows(IndexOutOfBoundsException.class, () -> handler.handleCustomPayload(malformedTrades));
            assertEquals(0, malformedTrades.getBufferData().refCnt());

            PacketBuffer callerOwned = new PacketBuffer(Unpooled.buffer());
            callerOwned.writeString("caller");
            S3FPacketCustomPayload synthetic = new S3FPacketCustomPayload("MC|Brand", callerOwned);
            handler.handleCustomPayload(synthetic);
            assertEquals(1, callerOwned.refCnt());
            callerOwned.release();
        } finally {
            clientThread.set(mc, previousThread);
        }
    }

    private static S3FPacketCustomPayload decodedPayload(String channelName, boolean malformedTrades)
            throws java.io.IOException {
        PacketBuffer wire = new PacketBuffer(Unpooled.buffer());
        wire.writeString(channelName);
        if ("MC|Brand".equals(channelName)) {
            wire.writeString("brand");
        } else if ("MC|TrList".equals(channelName) && !malformedTrades) {
            wire.writeInt(1);
        } else {
            wire.writeByte(0);
        }
        S3FPacketCustomPayload packet = new S3FPacketCustomPayload();
        try {
            packet.readPacketData(wire);
        } finally {
            wire.release();
        }
        return packet;
    }
    @Test public void disableDuringMotionDispatchReleasesSilentRotationClaim() {
        class Owner extends myau.module.Module {
            Owner() { super("MotionOwner", true); }
            @EventTarget public void rotate(UpdateEvent event) {
                if (event.getType() == EventType.PRE && isOperational()) {
                    assertTrue(event.requestRotation(this, 90, 45, 5));
                    setEnabled(false);
                }
            }
        }
        var owner = new Owner();
        Myau.modules().register(owner);
        owner.start();
        mc.thePlayer.rotationYaw = 10;
        mc.thePlayer.rotationPitch = 20;
        Myau.beforeWalk(mc.thePlayer, 10, 20);
        assertFalse(Myau.rotationState().active());
        assertEquals(10, mc.thePlayer.rotationYaw, 0);
        assertEquals(20, mc.thePlayer.rotationPitch, 0);
        Myau.afterWalk(mc.thePlayer, 10, 20);
    }

    @Test public void autoToolCannotStealHotbarAndManualSameSlotCancelsRestoration() {
        mc.theWorld.doPreChunk(0, 0, true);
        var pos = new BlockPos(0, 64, 0);
        mc.theWorld.setBlockState(pos, Blocks.stone.getDefaultState());
        mc.objectMouseOver = new MovingObjectPosition(new Vec3(0, 64, 0), EnumFacing.UP, pos);
        mc.thePlayer.inventory.mainInventory[2] = new ItemStack(Items.diamond_pickaxe);
        AutoTool tool = Myau.modules().getModule(AutoTool.class);
        tool.sneakOnly.setValue(false);
        tool.setEnabled(true);
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindAttack.getKeyCode(), true);
        assertTrue(Myau.hotbar().select(this, 3, true));
        Myau.tick(true);
        assertEquals(3, mc.thePlayer.inventory.currentItem);
        tool.setEnabled(false);
        assertEquals(3, mc.thePlayer.inventory.currentItem);
        Myau.hotbar().releaseOwner(this);
        assertEquals(0, mc.thePlayer.inventory.currentItem);
        tool.setEnabled(true);
        Myau.tick(true);
        assertEquals(2, mc.thePlayer.inventory.currentItem);
        Myau.manualHotbarSelection();
        Myau.tick(true);
        tool.setEnabled(false);
        assertEquals(2, mc.thePlayer.inventory.currentItem);
        KeyBinding.setKeyBindState(mc.gameSettings.keyBindAttack.getKeyCode(), false);
    }

    @Test public void successfulPickBlockEndsAutomaticSlotOwnership() throws Exception {
        mc.theWorld.doPreChunk(0, 0, true);
        var pos = new BlockPos(0, 64, 0);
        mc.theWorld.setBlockState(pos, Blocks.stone.getDefaultState());
        mc.objectMouseOver = new MovingObjectPosition(new Vec3(0, 64, 0), EnumFacing.UP, pos);
        mc.thePlayer.inventory.mainInventory[2] = new ItemStack(Blocks.stone);
        assertTrue(Myau.hotbar().select(this, 2, true));
        var pick = Minecraft.class.getDeclaredMethod("middleClickMouse");
        pick.setAccessible(true);
        pick.invoke(mc);
        Myau.hotbar().releaseOwner(this);
        assertEquals(2, mc.thePlayer.inventory.currentItem);
    }

    @Test public void postMotionChecksFinalWinnerAndDisablePreservesCameraRestoration() {
        var lower = new myau.module.Module("LowerRotation", true) {};
        var higher = new myau.module.Module("HigherRotation", true) {};
        lower.start();
        higher.start();
        EventManager.register(new Object() {
            @EventTarget(Priority.HIGH) public void lower(UpdateEvent event) {
                if (event.getType() == EventType.PRE) {
                    assertTrue(event.requestRotation(lower, 90, 30, 1));
                }
            }
            @EventTarget(Priority.LOW) public void higher(UpdateEvent event) {
                if (event.getType() == EventType.PRE) {
                    assertTrue(event.requestRotation(higher, 120, 40, 3));
                } else {
                    assertFalse(Myau.rotationState().ownsRotation(lower));
                    assertTrue(Myau.rotationState().ownsRotation(higher));
                    higher.setEnabled(false);
                    assertFalse(Myau.rotationState().ownsRotation(higher));
                    assertEquals(10, mc.thePlayer.rotationYaw, 0);
                    assertEquals(20, mc.thePlayer.rotationPitch, 0);
                }
            }
        });
        mc.thePlayer.rotationYaw = 10;
        mc.thePlayer.rotationPitch = 20;
        Myau.beforeWalk(mc.thePlayer, 10, 20);
        assertEquals(120, mc.thePlayer.rotationYaw, 0);
        assertEquals(40, mc.thePlayer.rotationPitch, 0);
        Myau.afterWalk(mc.thePlayer, 10, 20);
        assertEquals(10, mc.thePlayer.rotationYaw, 0);
        assertEquals(20, mc.thePlayer.rotationPitch, 0);
    }

}
