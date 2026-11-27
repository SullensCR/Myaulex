package myau;

import static org.junit.Assert.*;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import myau.event.EventManager;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.event.types.Priority;
import myau.module.modules.combat.AimAssist;
import myau.module.modules.combat.AntiFireball;
import myau.module.modules.combat.Aura;
import myau.events.UpdateEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.main.GameConfiguration;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.projectile.EntityLargeFireball;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.network.EnumConnectionState;
import net.minecraft.network.EnumPacketDirection;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.stats.StatFileWriter;
import net.minecraft.util.MovementInput;
import net.minecraft.util.Session;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

/** Module behavior against a real client/world fixture and an in-memory network channel. */
public class CombatModuleIntegrationTest {
    private static Minecraft mc;
    private EmbeddedChannel channel;
    private EntityOtherPlayerMP playerTarget;

    @BeforeClass
    public static void createMinecraft() throws Exception {
        var dir = Files.createTempDirectory("combat-modules-").toFile();
        mc = new Minecraft(new GameConfiguration(
                new GameConfiguration.UserInformation(
                        new Session("CombatTest", "00000000-0000-0000-0000-000000000001", "0", "legacy"),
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
        Myau.initializeServices(Files.createTempDirectory("combat-modules-config-"), Runnable::run);
        NetworkManager network = new NetworkManager(EnumPacketDirection.CLIENTBOUND);
        channel = new EmbeddedChannel(network);
        NetHandlerPlayClient handler =
                new NetHandlerPlayClient(mc, null, network, new GameProfile(UUID.randomUUID(), "CombatTest"));
        network.setNetHandler(handler);
        network.setConnectionState(EnumConnectionState.PLAY);
        mc.theWorld = new WorldClient(handler,
                new WorldSettings(1, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT), 0,
                EnumDifficulty.NORMAL, mc.mcProfiler);
        mc.thePlayer = new EntityPlayerSP(mc, mc.theWorld, handler, new StatFileWriter());
        // Fixed fixture entity IDs must never collide with the global player ID counter.
        mc.thePlayer.setEntityId(-1);
        mc.thePlayer.movementInput = new MovementInput();
        mc.thePlayer.setPosition(0, 0, 0);
        mc.playerController = new PlayerControllerMP(mc, handler);
        mc.inGameHasFocus = true;
        mc.currentScreen = null;
        mc.theWorld.doPreChunk(0, 0, true);
        java.lang.reflect.Field viewEntity = Minecraft.class.getDeclaredField("renderViewEntity");
        viewEntity.setAccessible(true);
        viewEntity.set(mc, mc.thePlayer);
        Myau.tick(true);
        Myau.modules().modules().forEach(module -> module.setEnabled(false));
        playerTarget = new EntityOtherPlayerMP(mc.theWorld, new GameProfile(UUID.randomUUID(), "Target"));
        playerTarget.setPosition(2, 0, 2);
        mc.theWorld.addEntityToWorld(73, playerTarget);
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.diamond_sword);
        drainPackets();
    }

    @After
    public void cleanup() {
        Myau.shutdown();
        if (channel != null)
            channel.finishAndReleaseAll();
        mc.thePlayer = null;
        mc.theWorld = null;
        EventManager.clear();
    }

    private List<Object> drainPackets() {
        List<Object> result = new ArrayList<>();
        for (Object packet; (packet = channel.readOutbound()) != null;) result.add(packet);
        return result;
    }

    private static final class CriticalsLogs extends org.apache.logging.log4j.core.appender.AbstractAppender
            implements AutoCloseable {
        private final org.apache.logging.log4j.core.Logger logger =
                (org.apache.logging.log4j.core.Logger) org.apache.logging.log4j.LogManager.getLogger("Myaulex");
        final List<String> messages = new ArrayList<>();

        CriticalsLogs() {
            super("criticals-debug-test", null, org.apache.logging.log4j.core.layout.PatternLayout.createDefaultLayout(),
                    true, org.apache.logging.log4j.core.config.Property.EMPTY_ARRAY);
            start();
            logger.addAppender(this);
        }

        @Override public void append(org.apache.logging.log4j.core.LogEvent event) {
            String message = event.getMessage().getFormattedMessage();
            if (message.startsWith("Criticals [")) messages.add(message);
        }

        boolean contains(String text) { return messages.stream().anyMatch(message -> message.contains(text)); }
        long count(String text) { return messages.stream().filter(message -> message.contains(text)).count(); }

        @Override public void close() {
            logger.removeAppender(this);
            stop();
        }
    }

    private void walkUpdate() {
        Myau.tick(true);
        mc.playerController.updateController();
        mc.thePlayer.ticksExisted++;
        mc.thePlayer.onUpdateWalkingPlayer();
        Myau.tick(false);
    }

    @Test
    public void criticalsGroundlessAndRewoundUseTheSharedAttackPath() {
        var criticals = Myau.modules().getModule(myau.module.modules.combat.Criticals.class);
        mc.thePlayer.onGround = true;
        criticals.setEnabled(true);
        assertTrue(mc.thePlayer.onGround);
        Myau.tick(true);
        assertTrue(mc.thePlayer.onGround);
        mc.thePlayer.setPosition(0, 1, 0);
        mc.theWorld.setBlockState(new net.minecraft.util.BlockPos(0, 0, 0), net.minecraft.init.Blocks.stone.getDefaultState());
        mc.thePlayer.moveEntity(0, -1, 0);
        assertTrue("collision must retain the local ground flag", mc.thePlayer.onGround);
        mc.thePlayer.setPosition(0, 0, 0);
        var groundPacket = new C03PacketPlayer(true);
        mc.thePlayer.sendQueue.addToSendQueue(groundPacket);
        assertFalse(groundPacket.isOnGround());
        var bypassPacket = new C03PacketPlayer(true);
        mc.thePlayer.sendQueue.getNetworkManager().myauSendPacket(bypassPacket,
                myau.network.PacketPipeline.SendMode.BYPASS_EVENTS, null);
        assertFalse(bypassPacket.isOnGround());
        assertTrue("sending packets must not change the local ground flag", mc.thePlayer.onGround);
        drainPackets();

        criticals.mode.setValue(1);
        mc.thePlayer.onGround = true;
        mc.effectRenderer = new net.minecraft.client.particle.EffectRenderer(mc.theWorld, null) {
            @Override public void emitParticleAtEntity(net.minecraft.entity.Entity entity,
                    net.minecraft.util.EnumParticleTypes type) { }
        };
        mc.playerController.attackEntity(mc.thePlayer, playerTarget);
        var packets = drainPackets();
        var positions = packets.stream().filter(C03PacketPlayer.C04PacketPlayerPosition.class::isInstance)
                .map(C03PacketPlayer.C04PacketPlayerPosition.class::cast).toList();
        assertEquals(3, positions.size());
        assertEquals(0.11, positions.get(0).getPositionY(), 1e-12);
        assertEquals(0.1100013579, positions.get(1).getPositionY(), 1e-12);
        assertEquals(0.0000013579, positions.get(2).getPositionY(), 1e-12);
        assertTrue(positions.stream().noneMatch(C03PacketPlayer::isOnGround));
        assertTrue(packets.indexOf(positions.get(2)) < packets.stream()
                .filter(C02PacketUseEntity.class::isInstance).mapToInt(packets::indexOf).findFirst().orElse(-1));
        drainPackets();
        Myau.tick(true);
        mc.thePlayer.onGround = false;
        mc.playerController.attackEntity(mc.thePlayer, playerTarget);
        assertTrue("airborne attacks skip the packet sequence", drainPackets().stream()
                .noneMatch(C03PacketPlayer.C04PacketPlayerPosition.class::isInstance));
    }

    private myau.module.modules.combat.Criticals enableRewoundCriticals() {
        var criticals = Myau.modules().getModule(myau.module.modules.combat.Criticals.class);
        criticals.mode.setValue(1);
        criticals.setEnabled(true);
        mc.effectRenderer = new net.minecraft.client.particle.EffectRenderer(mc.theWorld, null) {
            @Override public void emitParticleAtEntity(net.minecraft.entity.Entity entity,
                    net.minecraft.util.EnumParticleTypes type) { }
        };
        return criticals;
    }

    private void assertImmediateCriticalsAttack(List<Object> packets, double... heights) {
        var actions = packets.stream().filter(packet -> packet instanceof C03PacketPlayer
                || packet instanceof C02PacketUseEntity).toList();
        assertEquals("preparation and exactly one attack must be sent before the call returns",
                heights.length + 1, actions.size());
        for (int i = 0; i < heights.length; i++) {
            assertTrue(actions.get(i) instanceof C03PacketPlayer.C04PacketPlayerPosition);
            var position = (C03PacketPlayer) actions.get(i);
            assertEquals(heights[i], position.getPositionY(), 1e-12);
            assertEquals(mc.thePlayer.posX, position.getPositionX(), 0);
            assertEquals(mc.thePlayer.posZ, position.getPositionZ(), 0);
            assertFalse(position.isOnGround());
        }
        assertTrue(actions.getLast() instanceof C02PacketUseEntity);
        var attack = (C02PacketUseEntity) actions.getLast();
        assertEquals(C02PacketUseEntity.Action.ATTACK, attack.getAction());
        assertSame(playerTarget, attack.getEntityFromWorld(mc.theWorld));
    }

    @Test
    public void criticalsRewoundPreparesAscentBeforeEachImmediateAttackWithoutChangingLocalMovement() {
        enableRewoundCriticals();
        mc.thePlayer.setPosition(0, 8, 0);
        mc.thePlayer.onGround = false;
        mc.thePlayer.motionX = 0.12;
        mc.thePlayer.motionY = 0.3;
        mc.thePlayer.motionZ = -0.2;
        for (int attempt = 0; attempt < 2; attempt++) {
            mc.playerController.attackEntity(mc.thePlayer, playerTarget);
            assertImmediateCriticalsAttack(drainPackets(), 8, 8 - 0.0001);
            assertEquals(8, mc.thePlayer.posY, 0);
            assertEquals(8, mc.thePlayer.getEntityBoundingBox().minY, 0);
            assertEquals(0.12, mc.thePlayer.motionX, 0);
            assertEquals(0.3, mc.thePlayer.motionY, 0);
            assertEquals(-0.2, mc.thePlayer.motionZ, 0);
            assertEquals(0, mc.thePlayer.fallDistance, 0);
            assertFalse(mc.thePlayer.onGround);
        }
        walkUpdate();
        assertTrue("no attack is retained for a later update", drainPackets().stream()
                .noneMatch(C02PacketUseEntity.class::isInstance));
    }

    @Test
    public void criticalsRewoundReportsNaturalDescentBeforeTheImmediateAttack() {
        enableRewoundCriticals();
        mc.thePlayer.setPosition(0, 8, 0);
        mc.thePlayer.onGround = false;
        mc.thePlayer.motionY = -0.15;
        mc.playerController.attackEntity(mc.thePlayer, playerTarget);
        assertImmediateCriticalsAttack(drainPackets(), 8);
        assertEquals(8, mc.thePlayer.posY, 0);
        assertEquals(-0.15, mc.thePlayer.motionY, 0);
        assertFalse(mc.thePlayer.onGround);
    }

    @Test
    public void criticalsRewoundAscentOffsetEditsAndZeroApplyToTheNextAttack() {
        var criticals = enableRewoundCriticals();
        assertTrue(Myau.properties().propertiesFor(criticals).contains(criticals.ascendOffset));
        mc.thePlayer.setPosition(0, 8, 0);
        mc.thePlayer.onGround = false;
        mc.thePlayer.motionY = 0.3;
        criticals.ascendOffset.setValue(25_000);
        mc.playerController.attackEntity(mc.thePlayer, playerTarget);
        assertImmediateCriticalsAttack(drainPackets(), 8, 7.975);

        criticals.ascendOffset.setValue(0);
        mc.playerController.attackEntity(mc.thePlayer, playerTarget);
        assertImmediateCriticalsAttack(drainPackets());
        mc.thePlayer.motionY = -0.1;
        mc.playerController.attackEntity(mc.thePlayer, playerTarget);
        assertImmediateCriticalsAttack(drainPackets(), 8);
    }

    @Test
    public void criticalsRewoundCooperatesWithSpeedWithoutTakingItsMovementOrAttackOwnership() {
        enableRewoundCriticals();
        var speed = Myau.modules().getModule(myau.module.modules.movement.Speed.class);
        speed.setEnabled(true);
        mc.thePlayer.setPosition(0, 8, 0);
        mc.thePlayer.onGround = false;
        Object attacker = new Object();
        for (double vertical : new double[] {0.3, -0.15}) {
            mc.thePlayer.motionY = vertical;
            assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
            try {
                assertSame(speed, Myau.movement().owner());
                assertTrue(Myau.movement().allowsAttackPositionReports());
                assertTrue(Myau.combatActions().attack(attacker, playerTarget));
                assertImmediateCriticalsAttack(drainPackets(), vertical > 0
                        ? new double[] {8, 7.9999} : new double[] {8});
                assertSame(speed, Myau.movement().owner());
                assertTrue(Myau.combatActions().ownsAttack(attacker));
                assertEquals(vertical, mc.thePlayer.motionY, 0);
                assertEquals(8, mc.thePlayer.posY, 0);
            } finally {
                Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
            }
            assertNull(Myau.movement().owner());
        }
    }

    @Test
    public void criticalsRewoundYieldsPreparationToOtherMovementOwnersButNeverHoldsTheAttack() {
        enableRewoundCriticals();
        mc.thePlayer.setPosition(0, 8, 0);
        mc.thePlayer.motionY = 0.3;
        Object movementOwner = new Object();
        assertTrue(Myau.movement().claim(movementOwner));
        try {
            for (boolean grounded : new boolean[] {true, false}) {
                mc.thePlayer.onGround = grounded;
                mc.playerController.attackEntity(mc.thePlayer, playerTarget);
                assertImmediateCriticalsAttack(drainPackets());
                assertSame(movementOwner, Myau.movement().owner());
            }
        } finally {
            Myau.movement().releaseOwner(movementOwner);
        }
    }

    @Test
    public void criticalsRewoundSkipsObstructedAscentAndBlindnessWithoutHoldingTheAttack() {
        var criticals = enableRewoundCriticals();
        criticals.ascendOffset.setValue(100_000);
        criticals.debug.setValue(true);
        mc.theWorld.setBlockState(new net.minecraft.util.BlockPos(0, 7, 0),
                net.minecraft.init.Blocks.stone.getDefaultState());
        mc.thePlayer.setPosition(0.5, 8.05, 0.5);
        mc.thePlayer.onGround = false;
        mc.thePlayer.motionY = 0.3;
        try (var logs = new CriticalsLogs()) {
            mc.playerController.attackEntity(mc.thePlayer, playerTarget);
            assertImmediateCriticalsAttack(drainPackets());
            assertTrue(logs.contains("ascent dip intersects a collision; attack is not held"));

            mc.thePlayer.setPosition(0, 9, 0);
            mc.thePlayer.addPotionEffect(new net.minecraft.potion.PotionEffect(
                    net.minecraft.potion.Potion.blindness.id, 100, 0));
            mc.playerController.attackEntity(mc.thePlayer, playerTarget);
            assertImmediateCriticalsAttack(drainPackets());
            assertTrue(logs.contains("player is blinded; attack is not held"));
        }
    }

    @Test
    public void criticalsRewoundPreparationUsesNormalPacketEventsAndExistingBufferOrder() {
        var criticals = enableRewoundCriticals();
        criticals.debug.setValue(true);
        mc.thePlayer.setPosition(0, 8, 0);
        mc.thePlayer.onGround = false;
        mc.thePlayer.motionY = 0.3;
        Object bufferOwner = new Object();
        assertTrue(Myau.packets().blink.acquire(bufferOwner));
        try (var logs = new CriticalsLogs()) {
            mc.playerController.attackEntity(mc.thePlayer, playerTarget);
            assertTrue(drainPackets().isEmpty());
            assertTrue(logs.contains("preparing ascent dip; Y-offset=-1.0E-4"));
            Myau.packets().blink.release(bufferOwner, true);
            assertImmediateCriticalsAttack(drainPackets(), 8, 7.9999);
            EventManager.register(new Object() {
                @EventTarget(Priority.HIGH) public void cancelMovement(myau.events.PacketEvent event) {
                    if (event.getType() == EventType.SEND && event.getPacket() instanceof C03PacketPlayer)
                        event.setCancelled(true);
                }
            });
            mc.playerController.attackEntity(mc.thePlayer, playerTarget);
            assertImmediateCriticalsAttack(drainPackets());
            assertTrue(logs.contains("cancelled=true"));
        } finally {
            Myau.packets().blink.release(bufferOwner, true);
        }
    }

    @Test
    public void criticalsRewoundDisableAndSessionResetLeaveNoDeferredAttackOrPreparation() {
        var criticals = enableRewoundCriticals();
        mc.thePlayer.setPosition(0, 8, 0);
        mc.thePlayer.onGround = false;
        mc.thePlayer.motionY = 0.3;
        mc.playerController.attackEntity(mc.thePlayer, playerTarget);
        assertImmediateCriticalsAttack(drainPackets(), 8, 7.9999);
        criticals.setEnabled(false);
        mc.playerController.attackEntity(mc.thePlayer, playerTarget);
        assertImmediateCriticalsAttack(drainPackets());
        criticals.setEnabled(true);
        criticals.resetSession();
        assertEquals(100, (int) criticals.ascendOffset.getValue());
        assertTrue(drainPackets().isEmpty());
        walkUpdate();
        assertTrue(drainPackets().stream().noneMatch(C02PacketUseEntity.class::isInstance));
    }

    private myau.module.modules.combat.Criticals enableMotionCriticals() {
        var criticals = Myau.modules().getModule(myau.module.modules.combat.Criticals.class);
        criticals.mode.setValue(2);
        criticals.setEnabled(true);
        mc.thePlayer.onGround = true;
        mc.effectRenderer = new net.minecraft.client.particle.EffectRenderer(mc.theWorld, null) {
            @Override public void emitParticleAtEntity(net.minecraft.entity.Entity entity,
                    net.minecraft.util.EnumParticleTypes type) { }
        };
        return criticals;
    }

    private C03PacketPlayer motionWalkingPacket(boolean move) {
        if (move) mc.thePlayer.setPosition(mc.thePlayer.posX + 0.1, 0, 0);
        walkUpdate();
        var movement = drainPackets().stream().filter(C03PacketPlayer.class::isInstance)
                .map(C03PacketPlayer.class::cast).toList();
        assertEquals("Motion edits one ordinary walking packet", 1, movement.size());
        assertTrue("local collision state stays grounded", mc.thePlayer.onGround);
        assertEquals(0, mc.thePlayer.posY, 0);
        assertEquals(0, mc.thePlayer.motionY, 0);
        assertNull("walking ownership expires with the update", Myau.movement().owner());
        return movement.getFirst();
    }

    @Test
    public void criticalsMotionEditsTwoWalkingUpdatesWithoutExtraPacketsOrLocalMovement() {
        enableMotionCriticals();
        mc.playerController.attackEntity(mc.thePlayer, playerTarget);
        var attackPackets = drainPackets();
        assertEquals(1, attackPackets.stream().filter(C02PacketUseEntity.class::isInstance).count());
        assertTrue("Motion does not inject position packets before the attack",
                attackPackets.stream().noneMatch(C03PacketPlayer.class::isInstance));

        var first = motionWalkingPacket(true);
        assertTrue(first.isMoving());
        assertEquals(0.0005, first.getPositionY(), 1e-12);
        assertFalse(first.isOnGround());
        var second = motionWalkingPacket(true);
        assertEquals(0.0001, second.getPositionY(), 1e-12);
        assertFalse(second.isOnGround());
        var normal = motionWalkingPacket(true);
        assertEquals(0, normal.getPositionY(), 0);
        assertTrue(normal.isOnGround());
    }

    @Test
    public void criticalsMotionKeepsTheOrdinaryStationaryPositionThreshold() {
        enableMotionCriticals();
        mc.playerController.attackEntity(mc.thePlayer, playerTarget);
        drainPackets();
        for (int tick = 0; tick < 2; tick++) {
            var packet = motionWalkingPacket(false);
            assertFalse("tiny offsets do not force a position packet", packet.isMoving());
            assertFalse(packet.isOnGround());
        }
        assertTrue(motionWalkingPacket(false).isOnGround());
    }

    @Test
    public void criticalsMotionWaitsForIts500MillisecondCooldown() throws Exception {
        var criticals = enableMotionCriticals();
        var lastTrigger = criticals.getClass().getDeclaredField("lastMotionNanos");
        lastTrigger.setAccessible(true);
        lastTrigger.setLong(criticals, System.nanoTime() + 1_000_000_000L);
        mc.playerController.attackEntity(mc.thePlayer, playerTarget);
        drainPackets();
        assertTrue("attacking before the delay expires does not arm Motion",
                motionWalkingPacket(true).isOnGround());

        long beforeTrigger = System.nanoTime();
        lastTrigger.setLong(criticals, beforeTrigger - 500_000_000L);
        mc.playerController.attackEntity(mc.thePlayer, playerTarget);
        drainPackets();
        assertFalse("an attack after 500 ms arms the first update",
                motionWalkingPacket(true).isOnGround());
        assertTrue("accepted trigger resets the delay", lastTrigger.getLong(criticals) >= beforeTrigger);
    }

    @Test
    public void criticalsMotionYieldsToMovementOwnershipAndDropsThePendingSequence() {
        enableMotionCriticals();
        mc.playerController.attackEntity(mc.thePlayer, playerTarget);
        drainPackets();
        Object competitor = new Object() {
            @EventTarget public void onUpdate(UpdateEvent event) {
                if (event.getType() == EventType.PRE) assertTrue(Myau.movement().claim(this));
            }
        };
        EventManager.register(competitor);
        try {
            assertTrue("another movement owner prevents Motion's ground edit",
                    motionWalkingPacket(true).isOnGround());
        } finally {
            EventManager.unregister(competitor);
        }
        assertTrue("the rejected sequence is not replayed later",
                motionWalkingPacket(true).isOnGround());
    }

    @Test
    public void criticalsMotionClearsPendingUpdatesOnLostEligibilityAndLifecycleChanges() {
        for (int scenario = 0; scenario < 5; scenario++) {
            var criticals = enableMotionCriticals();
            mc.playerController.attackEntity(mc.thePlayer, playerTarget);
            drainPackets();
            assertFalse(motionWalkingPacket(true).isOnGround());
            switch (scenario) {
                case 0 -> {
                    mc.thePlayer.onGround = false;
                    walkUpdate();
                    drainPackets();
                    mc.thePlayer.onGround = true;
                }
                case 1 -> {
                    mc.currentScreen = new net.minecraft.client.gui.GuiScreen() {};
                    assertTrue(motionWalkingPacket(true).isOnGround());
                    mc.currentScreen = null;
                }
                case 2 -> {
                    criticals.setEnabled(false);
                    criticals.setEnabled(true);
                }
                case 3 -> {
                    criticals.mode.setValue(1);
                    criticals.mode.setValue(2);
                }
                case 4 -> Myau.resetSession();
            }
            assertTrue("scenario " + scenario + " clears the second Motion update",
                    motionWalkingPacket(true).isOnGround());
            criticals.setEnabled(false);
        }
    }

    @Test
    public void criticalsDebugDefaultsOffAndDoesNotPrintDuringTheSequence() {
        var criticals = enableMotionCriticals();
        assertFalse(criticals.debug.getValue());
        assertTrue(Myau.properties().propertiesFor(criticals).contains(criticals.debug));
        try (var logs = new CriticalsLogs()) {
            mc.playerController.attackEntity(mc.thePlayer, playerTarget);
            drainPackets();
            motionWalkingPacket(true);
            motionWalkingPacket(true);
            motionWalkingPacket(true);
            assertTrue(logs.messages.isEmpty());
        }
    }

    @Test
    public void criticalsDebugTogglePreservesThePendingStepAndCooldown() throws Exception {
        var criticals = enableMotionCriticals();
        mc.playerController.attackEntity(mc.thePlayer, playerTarget);
        drainPackets();
        motionWalkingPacket(true);
        var lastTrigger = criticals.getClass().getDeclaredField("lastMotionNanos");
        lastTrigger.setAccessible(true);
        long scheduled = lastTrigger.getLong(criticals);
        try (var logs = new CriticalsLogs()) {
            for (boolean enabled : new boolean[]{true, false, true}) {
                criticals.debug.setValue(enabled);
                assertEquals("diagnostics must not reset the cooldown", scheduled, lastTrigger.getLong(criticals));
                assertTrue("diagnostics must not send gameplay packets", drainPackets().isEmpty());
            }
            var second = motionWalkingPacket(true);
            assertEquals("diagnostics must not restart the sequence", 0.0001, second.getPositionY(), 1e-12);
            assertFalse(second.isOnGround());
            assertTrue(logs.contains("step 2/2 outgoing movement request: position=true"));
            assertTrue(logs.contains("Y=1.0E-4, on-ground=false"));
            assertTrue(motionWalkingPacket(true).isOnGround());
        }
    }

    @Test
    public void criticalsDebugExplainsStationaryOffsetsAndAttackOrdering() {
        var criticals = enableMotionCriticals();
        criticals.debug.setValue(true);
        try (var logs = new CriticalsLogs()) {
            mc.playerController.attackEntity(mc.thePlayer, playerTarget);
            drainPackets();
            assertTrue(logs.contains("this attack precedes the pending walking offsets"));
            assertTrue(logs.contains("ATTACK request; next-step=1"));
            assertTrue(logs.contains("none observed since debug was enabled"));
            motionWalkingPacket(false);
            motionWalkingPacket(false);
            assertEquals(2, logs.count("tiny Y-offset was NOT included"));
            assertTrue(logs.contains("position=false, Y omitted, on-ground=false, cancelled=false"));
            assertTrue(logs.contains("not server confirmation"));
            assertEquals(2, logs.count("prepared step"));
        }
    }

    @Test
    public void criticalsDebugReportsAndThrottlesIndependentSkipReasons() throws Exception {
        var criticals = enableMotionCriticals();
        criticals.debug.setValue(true);
        var lastTrigger = criticals.getClass().getDeclaredField("lastMotionNanos");
        lastTrigger.setAccessible(true);
        lastTrigger.setLong(criticals, System.nanoTime() + 10_000_000_000L);
        try (var logs = new CriticalsLogs()) {
            for (int i = 0; i < 3; i++) {
                mc.playerController.attackEntity(mc.thePlayer, playerTarget);
                drainPackets();
                motionWalkingPacket(false);
            }
            assertEquals(1, logs.count("skipped: Motion cooldown; remaining="));
            assertEquals(1, logs.count("waiting for an eligible attack"));
            mc.thePlayer.onGround = false;
            mc.playerController.attackEntity(mc.thePlayer, playerTarget);
            drainPackets();
            assertTrue(logs.contains("skipped: attack: local player is airborne"));
            mc.thePlayer.onGround = true;
            mc.currentScreen = new net.minecraft.client.gui.GuiScreen() {};
            motionWalkingPacket(false);
            assertTrue(logs.contains("gameplay blocked by overlay, focus or pause policy"));
        } finally {
            mc.currentScreen = null;
        }
    }

    @Test
    public void criticalsDebugNamesTheMovementOwnerThatDiscardedMotion() {
        var criticals = enableMotionCriticals();
        criticals.debug.setValue(true);
        mc.playerController.attackEntity(mc.thePlayer, playerTarget);
        drainPackets();
        var flight = Myau.modules().getModule(myau.module.modules.movement.Flight.class);
        flight.setEnabled(true);
        try (var logs = new CriticalsLogs()) {
            assertTrue(motionWalkingPacket(true).isOnGround());
            assertTrue(logs.contains("movement owned by Flight; discarded pending step 1"));
            assertFalse(logs.contains("prepared step"));
        } finally {
            flight.setEnabled(false);
        }
        assertTrue(motionWalkingPacket(true).isOnGround());
    }

    @Test
    public void criticalsDebugDistinguishesBufferedAndCancelledRequestsFromDelivery() {
        var criticals = enableMotionCriticals();
        criticals.debug.setValue(true);
        Object bufferOwner = new Object();
        assertTrue(Myau.packets().blink.acquire(bufferOwner));
        try (var logs = new CriticalsLogs()) {
            mc.playerController.attackEntity(mc.thePlayer, playerTarget);
            assertTrue(drainPackets().isEmpty());
            walkUpdate();
            assertTrue(drainPackets().isEmpty());
            assertTrue(logs.contains("buffered=true"));
            assertTrue(logs.contains("observation is before buffering, not server confirmation"));
            Myau.packets().blink.release(bufferOwner, true);
            drainPackets();
            EventManager.register(new Object() {
                @EventTarget(Priority.HIGH) public void cancelMovement(myau.events.PacketEvent event) {
                    if (event.getType() == EventType.SEND && event.getPacket() instanceof C03PacketPlayer)
                        event.setCancelled(true);
                }
            });
            walkUpdate();
            assertTrue(drainPackets().stream().noneMatch(C03PacketPlayer.class::isInstance));
            assertTrue(logs.contains("step 2/2 outgoing movement request: position=false, Y omitted, on-ground=false, cancelled=true"));
        } finally {
            Myau.packets().blink.release(bufferOwner, true);
        }
    }

    @Test
    public void criticalsDebugAlsoExplainsRewoundAndGroundlessBehavior() {
        var criticals = enableMotionCriticals();
        criticals.mode.setValue(1);
        criticals.debug.setValue(true);
        try (var logs = new CriticalsLogs()) {
            mc.thePlayer.onGround = false;
            mc.playerController.attackEntity(mc.thePlayer, playerTarget);
            drainPackets();
            assertTrue(logs.contains("Criticals [Rewound]: skipped: local player is airborne without vertical motion; attack is not held"));
            mc.thePlayer.onGround = true;
            mc.playerController.attackEntity(mc.thePlayer, playerTarget);
            var packets = drainPackets();
            assertEquals(3, packets.stream().filter(C03PacketPlayer.C04PacketPlayerPosition.class::isInstance).count());
            assertTrue(logs.contains("injecting Rewound's three position packets before the attack"));
            criticals.mode.setValue(0);
            mc.playerController.attackEntity(mc.thePlayer, playerTarget);
            drainPackets();
            assertTrue(logs.contains("no attack-time sequence in Groundless"));
            var movement = new C03PacketPlayer(true);
            mc.thePlayer.sendQueue.addToSendQueue(movement);
            assertFalse(movement.isOnGround());
        }
    }

    @Test
    public void aimAssistUsesLiveTargetFiltersAndRequestsCameraRotation() {
        AimAssist aim = Myau.modules().getModule(AimAssist.class);
        aim.requireMousePressed.setValue(true);
        aim.setEnabled(true);
        Myau.tick(true);
        aim.onFrame(new myau.events.FrameEvent(1F, 0.05, 0, 0));
        assertFalse("explicit mouse gate waits for an attack press", Myau.rotations().ownsRotation(aim));
        net.minecraft.client.settings.KeyBinding.setKeyBindState(mc.gameSettings.keyBindAttack.getKeyCode(), true);
        Myau.input(mc.gameSettings.keyBindAttack.getKeyCode(), true);
        for (int tick = 0; tick < 4; tick++) {
            walkUpdate();
            aim.onFrame(new myau.events.FrameEvent(1F, 0.05, 0, 0));
        }
        assertTrue("target should resolve to a camera rotation request", Myau.rotations().ownsRotation(aim));
        assertNotEquals(0.0F, mc.thePlayer.rotationYaw, 0.001F);

        mc.currentScreen = new net.minecraft.client.gui.GuiScreen() {};
        aim.onFrame(new myau.events.FrameEvent(1F, 0.05, 0, 0));
        assertFalse("GUI guard releases the camera request", Myau.rotations().ownsRotation(aim));
        aim.setEnabled(false);
        net.minecraft.client.settings.KeyBinding.setKeyBindState(mc.gameSettings.keyBindAttack.getKeyCode(), false);
    }

    @Test
    public void auraAttacksThroughSharedOwnerBeforeWalkingPacketAfterRotationResolution() {
        Aura aura = Myau.modules().getModule(Aura.class);
        aura.rotations.setValue(0); // NONE: use current camera direction, no silent rotation request.
        aura.setEnabled(true);
        walkUpdate();
        List<Object> packets = drainPackets();
        assertTrue("one target attack should be sent through the action owner",
                packets.stream()
                        .filter(C02PacketUseEntity.class ::isInstance)
                        .map(C02PacketUseEntity.class ::cast)
                        .anyMatch(packet -> packet.getAction() == C02PacketUseEntity.Action.ATTACK));
        assertTrue("attack fixture sends the actual walking packet",
                packets.stream().anyMatch(C03PacketPlayer.class ::isInstance));
        assertTrue(aura.getTarget() == playerTarget);

        aura.setEnabled(false);
        mc.currentScreen = new net.minecraft.client.gui.GuiScreen() {};
        walkUpdate();
        assertTrue("GUI guard prevents further attacks",
                drainPackets().stream().noneMatch(packet
                        -> packet instanceof C02PacketUseEntity
                                && ((C02PacketUseEntity) packet).getAction()
                                        == C02PacketUseEntity.Action.ATTACK));
    }

    @Test
    public void antiFireballIgnoresNearFirstSeenAndAttacksFarFireballs() {
        AntiFireball anti = Myau.modules().getModule(AntiFireball.class);
        anti.rotations.setValue(false);
        anti.setEnabled(true);
        EntityLargeFireball near = new EntityLargeFireball(mc.theWorld, mc.thePlayer, 0, 0, 0);
        near.setPosition(0, 0, 2);
        mc.theWorld.addEntityToWorld(74, near);
        walkUpdate();
        assertFalse("first observed near fireball remains ignored",
                drainPackets().stream().anyMatch(packet
                        -> packet instanceof C02PacketUseEntity
                                && ((C02PacketUseEntity) packet).getAction()
                                        == C02PacketUseEntity.Action.ATTACK));

        EntityLargeFireball far = new EntityLargeFireball(mc.theWorld, mc.thePlayer, 0, 0, 0);
        far.setPosition(0, 0, 5.5);
        mc.theWorld.addEntityToWorld(75, far);
        walkUpdate();
        List<Object> fireballPackets = drainPackets();
        int attackIndex = firstUseAction(fireballPackets, C02PacketUseEntity.Action.ATTACK);
        int swingIndex = indexOf(fireballPackets, net.minecraft.network.play.client.C0APacketAnimation.class);
        int movementIndex = indexOf(fireballPackets, C03PacketPlayer.class);
        assertTrue("Fireball swing and attack precede current C03",
                swingIndex >= 0 && attackIndex > swingIndex && movementIndex > attackIndex);
        assertTrue("far fireball is attacked through shared owner",
                fireballPackets.stream()
                        .filter(C02PacketUseEntity.class ::isInstance)
                        .map(C02PacketUseEntity.class ::cast)
                        .anyMatch(packet -> packet.getAction() == C02PacketUseEntity.Action.ATTACK));
    }

    @Test
    public void globalTargetFilterAppliesToAimAssistAndAura() {
        Myau.settings().targetPlayers.setValue(false);
        AimAssist aim = Myau.modules().getModule(AimAssist.class);
        aim.weaponOnly.setValue(false);
        aim.fovMax.setValue(180F);
        aim.setEnabled(true);
        Myau.input(mc.gameSettings.keyBindAttack.getKeyCode(), true);
        walkUpdate();
        assertFalse("global player targeting disables AimAssist", Myau.rotations().ownsRotation(aim));

        Aura aura = Myau.modules().getModule(Aura.class);
        aura.rotations.setValue(0);
        aura.weaponsOnly.setValue(false);
        aura.setEnabled(true);
        walkUpdate();
        assertNull("global player targeting disables Aura", aura.getTarget());
        assertFalse(drainPackets().stream().anyMatch(packet
                -> packet instanceof C02PacketUseEntity
                        && ((C02PacketUseEntity) packet).getAction() == C02PacketUseEntity.Action.ATTACK));
    }

    @Test
    public void overriddenMultiModuleActionsKeepTheRotationOwnershipRequirement() {
        Aura aura = Myau.modules().getModule(Aura.class);
        aura.rotations.setValue(2);
        aura.autoBlock.setValue(1); // VANILLA
        var overrides = aura.sharedOverrides();
        overrides.set(myau.config.ClientSettings.MULTI_MODULE_ACTIONS, false);
        aura.setSharedOverrides(overrides);
        aura.setEnabled(true);
        EventManager.register(new Object() {
            @EventTarget(Priority.HIGHEST)
            public void preempt(UpdateEvent event) {
                if (event.getType() == EventType.PRE)
                    event.requestRotation(this, 180.0F, 0.0F, 10);
            }
        });

        walkUpdate();

        List<Object> packets = drainPackets();
        assertFalse("rejected rotation cannot attack",
                packets.stream().anyMatch(packet
                        -> packet instanceof C02PacketUseEntity
                                && ((C02PacketUseEntity) packet).getAction()
                                        == C02PacketUseEntity.Action.ATTACK));
        assertFalse("rejected rotation cannot start autoblock",
                packets.stream().anyMatch(C08PacketPlayerBlockPlacement.class ::isInstance));
        assertFalse(mc.thePlayer.isUsingItem());
        aura.setEnabled(false);
        overrides = aura.sharedOverrides();
        overrides.inherit(myau.config.ClientSettings.MULTI_MODULE_ACTIONS);
        aura.setSharedOverrides(overrides);
    }

    @Test
    public void auraCleanupPreservesAReplacementManualUse() {
        Aura aura = Myau.modules().getModule(Aura.class);
        aura.rotations.setValue(0);
        aura.autoBlock.setValue(1); // VANILLA
        aura.setEnabled(true);
        walkUpdate();
        assertTrue("Aura starts its owned sword block", mc.thePlayer.isUsingItem());

        ItemStack apple = new ItemStack(Items.apple);
        mc.thePlayer.inventory.mainInventory[0] = apple;
        mc.thePlayer.setItemInUse(apple, 100);
        aura.setEnabled(false);

        assertSame("disable preserves the user's replacement item", apple, mc.thePlayer.getItemInUse());
        assertTrue(mc.thePlayer.isUsingItem());
    }

    @Test
    public void functionalAutoBlockModesUseOwnedPacketsAndRestoreLocalUse() {
        Aura aura = Myau.modules().getModule(Aura.class);
        playerTarget.setPosition(0, 0, 2);
        aura.rotations.setValue(0);
        mc.thePlayer.inventory.mainInventory[1] = new ItemStack(Items.iron_sword);
        aura.setEnabled(true);

        for (int mode = 1; mode <= 6; mode++) {
            aura.autoBlock.setValue(mode);
            drainPackets();
            walkUpdate();
            List<Object> packets = drainPackets();
            assertTrue("mode " + mode + " should still attack",
                    packets.stream()
                            .filter(C02PacketUseEntity.class ::isInstance)
                            .map(C02PacketUseEntity.class ::cast)
                            .anyMatch(packet -> packet.getAction() == C02PacketUseEntity.Action.ATTACK));
            if (mode == 1) {
                assertTrue("vanilla block mode owns local use", mc.thePlayer.isUsingItem());
            } else {
                assertTrue("mode " + mode + " emits its block packet",
                        packets.stream().anyMatch(C08PacketPlayerBlockPlacement.class ::isInstance));
            }
            if (mode == 2) {
                assertTrue("slot-spoof/swap modes use the hotbar owner",
                        packets.stream().anyMatch(C09PacketHeldItemChange.class ::isInstance));
            }
            if (mode == 5 || mode == 6) {
                assertTrue("interact/swap modes preserve the post-hit interaction",
                        packets.stream()
                                .filter(C02PacketUseEntity.class ::isInstance)
                                .map(C02PacketUseEntity.class ::cast)
                                .anyMatch(
                                        packet -> packet.getAction() == C02PacketUseEntity.Action.INTERACT));
            }
            for (int cycle = 0; cycle < 3; cycle++) walkUpdate();
            assertSame("mode " + mode + " keeps its target across repeated cycles", playerTarget,
                    aura.getTarget());
            aura.autoBlock.setValue(0);
            walkUpdate();
            drainPackets();
            assertFalse("mode change releases Aura-owned local use", mc.thePlayer.isUsingItem());
        }
    }

    @Test
    public void lowCpsAutoBlockPreservesHypixelReleaseAndSwapSlotStages() {
        Aura aura = Myau.modules().getModule(Aura.class);
        playerTarget.setPosition(0, 0, 2);
        aura.rotations.setValue(0);
        aura.targetCPS.setValue(1);
        aura.setEnabled(true);

        aura.autoBlock.setValue(3);
        walkUpdate();
        assertTrue(drainPackets().stream().anyMatch(C08PacketPlayerBlockPlacement.class ::isInstance));
        walkUpdate();
        List<Object> hypixelStageOne = drainPackets();
        assertTrue("HYPIXEL keeps its stage-one release buffered until reblocking", hypixelStageOne.isEmpty());
        assertFalse("HYPIXEL still releases local sword use on stage one", mc.thePlayer.isUsingItem());

        aura.autoBlock.setValue(0);
        walkUpdate(); // Tear down the HYPIXEL phase before entering SWAP.
        drainPackets();
        aura.autoBlock.setValue(6); // SWAP blocks with the original sword, then swaps at the attack deadline.
        mc.thePlayer.inventory.mainInventory[1] = new ItemStack(Items.iron_sword);
        walkUpdate();
        List<Object> swapInitial = drainPackets();
        assertTrue("SWAP initially blocks with the selected sword",
                swapInitial.stream().anyMatch(C08PacketPlayerBlockPlacement.class ::isInstance));
        List<Object> swapDeadline = new ArrayList<>();
        for (int tick = 0; tick < 20; tick++) {
            walkUpdate();
            swapDeadline.addAll(drainPackets());
            if (swapDeadline.stream().anyMatch(packet
                        -> packet instanceof C09PacketHeldItemChange
                                && ((C09PacketHeldItemChange) packet).getSlotId() == 1))
                break;
        }
        int slot = indexOf(swapDeadline, C09PacketHeldItemChange.class);
        int release = indexOf(swapDeadline, net.minecraft.network.play.client.C07PacketPlayerDigging.class);
        int block = indexOf(swapDeadline, C08PacketPlayerBlockPlacement.class);
        assertTrue("SWAP changes the server slot and blocks without an extra release",
                slot >= 0 && slot < block && release < 0);
        assertEquals("SWAP keeps the local selected slot unchanged", 0, mc.thePlayer.inventory.currentItem);
        aura.setEnabled(false);
    }

    private static int firstUseAction(List<Object> packets, C02PacketUseEntity.Action action) {
        for (int i = 0; i < packets.size(); i++) {
            Object packet = packets.get(i);
            if (packet instanceof C02PacketUseEntity && ((C02PacketUseEntity) packet).getAction() == action)
                return i;
        }
        return -1;
    }

    private static int indexOf(List<Object> packets, Class<?> type) {
        for (int i = 0; i < packets.size(); i++)
            if (type.isInstance(packets.get(i)))
                return i;
        return -1;
    }
}
