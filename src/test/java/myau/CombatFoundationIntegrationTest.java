package myau;

import static org.junit.Assert.*;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import myau.event.EventManager;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.CancelUseEvent;
import myau.events.HitBlockEvent;
import myau.events.UpdateEvent;
import myau.module.modules.combat.Aura;
import myau.util.MoveUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.main.GameConfiguration;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.network.EnumConnectionState;
import net.minecraft.network.EnumPacketDirection;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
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
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.layout.PatternLayout;

/** Real controller/entity hooks with in-memory transport; no window or external server. */
public class CombatFoundationIntegrationTest {
    private static Minecraft minecraft;
    private EmbeddedChannel channel;
    private EntityOtherPlayerMP target;
    private java.nio.file.Path configDirectory;

    @BeforeClass
    public static void createMinecraft() throws Exception {
        net.minecraft.init.Bootstrap.register();
        var directory = Files.createTempDirectory("combat-foundation-").toFile();
        minecraft = new Minecraft(new GameConfiguration(
                new GameConfiguration.UserInformation(
                        new Session("CombatTest", "00000000-0000-0000-0000-000000000001", "0", "legacy"),
                        new PropertyMap(), new PropertyMap(), java.net.Proxy.NO_PROXY),
                new GameConfiguration.DisplayInformation(640, 480, false, false),
                new GameConfiguration.FolderInformation(directory, directory, directory, null),
                new GameConfiguration.GameInformation(false, "test"),
                new GameConfiguration.ServerInformation(null, 0)));
        minecraft.gameSettings = new GameSettings();
    }

    @Before
    public void setup() throws Exception {
        Myau.shutdown();
        configDirectory = Files.createTempDirectory("combat-foundation-config-");
        Myau.initializeServices(configDirectory, Runnable::run);
        var network = new NetworkManager(EnumPacketDirection.CLIENTBOUND);
        channel = new EmbeddedChannel(network);
        var handler = new NetHandlerPlayClient(
                minecraft, null, network, new GameProfile(UUID.randomUUID(), "CombatTest"));
        network.setNetHandler(handler);
        network.setConnectionState(EnumConnectionState.PLAY);
        minecraft.theWorld = new WorldClient(handler,
                new WorldSettings(1, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT), 0,
                EnumDifficulty.NORMAL, minecraft.mcProfiler);
        minecraft.thePlayer =
                new EntityPlayerSP(minecraft, minecraft.theWorld, handler, new StatFileWriter());
        // Fixed fixture entity IDs must never collide with the global player ID counter.
        minecraft.thePlayer.setEntityId(-1);
        minecraft.thePlayer.movementInput = new MovementInput();
        minecraft.thePlayer.setPosition(0, 0, 0);
        minecraft.playerController = new PlayerControllerMP(minecraft, handler);
        minecraft.inGameHasFocus = true;
        minecraft.currentScreen = null;
        Myau.tick(true);
        Myau.modules().modules().forEach(module -> module.setEnabled(false));
        minecraft.theWorld.doPreChunk(0, 0, true);
        var view = Minecraft.class.getDeclaredField("renderViewEntity");
        view.setAccessible(true);
        view.set(minecraft, minecraft.thePlayer);
        target = new EntityOtherPlayerMP(minecraft.theWorld, new GameProfile(UUID.randomUUID(), "Target"));
        target.setPosition(0, 0, 2);
        minecraft.theWorld.addEntityToWorld(73, target);
        assertFalse("Fixture target must not replace the local player", minecraft.thePlayer.isDead);
        packets();
        KeyBinding.unPressAllKeys();
    }

    @After
    public void cleanup() {
        Myau.shutdown();
        channel.finishAndReleaseAll();
        minecraft.thePlayer = null;
        minecraft.theWorld = null;
        EventManager.clear();
        KeyBinding.unPressAllKeys();
    }

    private List<Object> packets() {
        var result = new ArrayList<>();
        for (Object packet; (packet = channel.readOutbound()) != null;) result.add(packet);
        return result;
    }

    private static final class BlockLogs extends AbstractAppender implements AutoCloseable {
        private final Logger logger = (Logger) LogManager.getLogger("Myaulex");
        final List<String> messages = new ArrayList<>();

        BlockLogs() {
            super("autoblock-debug-test", null, PatternLayout.createDefaultLayout(), true,
                    org.apache.logging.log4j.core.config.Property.EMPTY_ARRAY);
            start();
            logger.addAppender(this);
        }

        @Override
        public void append(LogEvent event) {
            String message = event.getMessage().getFormattedMessage();
            if (message.startsWith("Aura Autoblock:"))
                messages.add(message);
        }

        @Override
        public void close() {
            logger.removeAppender(this);
            stop();
        }
    }

    @Test
    public void controllerAndModuleAttacksShareTheSameOwner() {
        Object owner = new Object();
        assertTrue(Myau.combatActions().claimAttack(owner));
        minecraft.playerController.attackEntity(minecraft.thePlayer, target);
        assertTrue(packets().isEmpty());
        assertTrue(Myau.combatActions().attack(owner, target));
        assertEquals(1, packets().stream().filter(C02PacketUseEntity.class ::isInstance).count());
        assertFalse(Myau.combatActions().attack(new Object(), target));
        assertTrue(packets().isEmpty());
        Myau.combatActions().releaseOwner(owner);
        minecraft.playerController.attackEntity(minecraft.thePlayer, target);
        assertEquals(1, packets().stream().filter(C02PacketUseEntity.class ::isInstance).count());
        assertFalse(Myau.combatActions().attack(owner, target));
    }

    @Test
    public void vanillaUseCannotStealClaimAndRemainsUnchangedWithoutClaim() {
        var sword = new ItemStack(Items.diamond_sword);
        minecraft.thePlayer.inventory.mainInventory[0] = sword;
        assertTrue(Myau.combatActions().claimUse(this));
        assertFalse(minecraft.playerController.sendUseItem(minecraft.thePlayer, minecraft.theWorld, sword));
        assertFalse(minecraft.thePlayer.isUsingItem());
        assertTrue(packets().isEmpty());
        Myau.combatActions().releaseOwner(this);
        minecraft.playerController.sendUseItem(minecraft.thePlayer, minecraft.theWorld, sword);
        assertTrue(minecraft.thePlayer.isUsingItem());
        assertTrue(packets().stream().anyMatch(C08PacketPlayerBlockPlacement.class ::isInstance));
        assertFalse(Myau.combatActions().claimUse(this));
        minecraft.thePlayer.ticksExisted++;
        assertFalse(Myau.combatActions().claimUse(this));
        Myau.tick(true);
        assertTrue(Myau.combatActions().claimUse(this));
    }

    @Test
    public void cancelUseHookPreservesOwnedBlockAndVanillaReleaseWorksOtherwise() {
        var sword = new ItemStack(Items.diamond_sword);
        minecraft.thePlayer.inventory.mainInventory[0] = sword;
        minecraft.thePlayer.setItemInUse(sword, 100);
        Object listener = new Object() {
            @EventTarget
            public void cancel(CancelUseEvent event) {
                event.setCancelled(true);
            }
        };
        EventManager.register(listener);
        minecraft.playerController.onStoppedUsingItem(minecraft.thePlayer);
        assertTrue(minecraft.thePlayer.isUsingItem());
        assertTrue(packets().isEmpty());
        EventManager.unregister(listener);
        minecraft.playerController.onStoppedUsingItem(minecraft.thePlayer);
        assertFalse(minecraft.thePlayer.isUsingItem());
        assertTrue(packets().stream().anyMatch(C07PacketPlayerDigging.class ::isInstance));
    }

    @Test
    public void blockDamageCancellationRunsAtVanillaEntry() throws Exception {
        var field = Minecraft.class.getDeclaredField("leftClickCounter");
        field.setAccessible(true);
        var method = Minecraft.class.getDeclaredMethod("sendClickBlockToController", boolean.class);
        method.setAccessible(true);
        Object listener = new Object() {
            @EventTarget
            public void cancel(HitBlockEvent event) {
                event.setCancelled(true);
            }
        };
        field.setInt(minecraft, 5);
        EventManager.register(listener);
        method.invoke(minecraft, false);
        assertEquals(5, field.getInt(minecraft));
        EventManager.unregister(listener);
        method.invoke(minecraft, false);
        assertEquals(0, field.getInt(minecraft));
    }

    @Test
    public void winningMovementYawAffectsOnlyLocalStrafeAndSprintJump() throws Exception {
        var event = new UpdateEvent(EventType.PRE, 0, 0, 0, 0);
        assertTrue(event.requestRotation(this, 90, 0, 1));
        assertTrue(event.requestMovementYaw(this, 90));
        // The legacy previous-yaw API cannot overwrite the explicit owner's movement yaw.
        event.setPervRotation(180, 10);
        Myau.rotationState().begin(0, 0, event);
        minecraft.thePlayer.moveFlying(0, 1, 1);
        assertEquals(-1, minecraft.thePlayer.motionX, 0.001);
        assertEquals(0, minecraft.thePlayer.motionZ, 0.001);
        target.moveFlying(0, 1, 1);
        assertEquals(0, target.motionX, 0.001);
        assertEquals(1, target.motionZ, 0.001);
        Method jump = EntityLivingBase.class.getDeclaredMethod("jump");
        jump.setAccessible(true);
        minecraft.thePlayer.motionX = minecraft.thePlayer.motionZ = 0;
        minecraft.thePlayer.setSprinting(true);
        jump.invoke(minecraft.thePlayer);
        assertEquals(-0.2, minecraft.thePlayer.motionX, 0.001);
        assertEquals(0, minecraft.thePlayer.motionZ, 0.001);
        assertEquals(0, minecraft.thePlayer.rotationYaw, 0);
    }

    @Test
    public void silentInputCorrectionPreservesCameraDirectionAndPreemptionDropsOldFix() {
        var event = new UpdateEvent(EventType.PRE, 0, 0, 0, 0);
        assertTrue(event.requestRotation(this, 90, 0, 1));
        assertTrue(event.requestMovementYaw(this, 90));
        Myau.rotationState().begin(0, 0, event);
        KeyBinding.setKeyBindState(minecraft.gameSettings.keyBindForward.getKeyCode(), true);
        minecraft.thePlayer.movementInput.moveForward = 1;
        MoveUtil.fixStrafe(90);
        minecraft.thePlayer.moveFlying(minecraft.thePlayer.movementInput.moveStrafe,
                minecraft.thePlayer.movementInput.moveForward, 1);
        assertEquals(0, minecraft.thePlayer.motionX, 0.001);
        assertEquals(1, minecraft.thePlayer.motionZ, 0.001);
        Object winner = new Object();
        assertTrue(event.requestRotation(winner, 180, 0, 2));
        assertFalse(event.requestMovementYaw(this, 90));
        Myau.rotationState().begin(0, 0, event);
        assertEquals(0, Myau.movementYaw(minecraft.thePlayer, 0), 0);
        Myau.rotationState().reset();
        assertEquals(30, Myau.movementYaw(minecraft.thePlayer, 30), 0);
    }

    @Test
    public void claimsExpireAcrossTicksSessionsAndDeath() {
        assertTrue(Myau.combatActions().claimAttack(this));
        assertTrue(Myau.combatActions().claimUse(this));
        minecraft.thePlayer.ticksExisted++;
        assertTrue(Myau.combatActions().ownsAttack(this));
        Myau.tick(true);
        assertFalse(Myau.combatActions().ownsAttack(this));
        assertFalse(Myau.combatActions().ownsUse(this));
        assertTrue(Myau.combatActions().claimAttack(this));
        minecraft.thePlayer.isDead = true;
        assertFalse(Myau.combatActions().ownsAttack(this));
        assertFalse(Myau.combatActions().claimUse(this));
        minecraft.thePlayer.isDead = false;
        assertTrue(Myau.combatActions().claimUse(this));
        Myau.resetSession();
        assertFalse(Myau.combatActions().ownsUse(this));
    }
    @Test
    public void manualAttackSurvivesEntityTickIncrementBeforeWalkingModules() {
        minecraft.playerController.attackEntity(minecraft.thePlayer, target);
        assertEquals(1, packets().stream().filter(C02PacketUseEntity.class ::isInstance).count());
        // World increments this between physical clicks and the walking PRE/POST callbacks.
        minecraft.thePlayer.ticksExisted++;
        assertFalse(Myau.combatActions().attack(this, target));
        assertTrue(packets().isEmpty());
        Myau.tick(true);
        assertTrue(Myau.combatActions().attack(this, target));
        assertEquals(1, packets().stream().filter(C02PacketUseEntity.class ::isInstance).count());
    }

    @Test
    public void scheduledPacketWorkRejectsStaleSessionBeforeTouchingGameState() {
        var scheduled = new ArrayList<Runnable>();
        var pipeline = new myau.network.PacketPipeline(scheduled::add);
        var connection = new Object();
        pipeline.bind(connection);
        int[] calls = {0};
        pipeline.executeClient(() -> calls[0]++);
        assertEquals(0, calls[0]);
        pipeline.reset();
        scheduled.remove(0).run();
        assertEquals(0, calls[0]);
        pipeline.executeClient(() -> calls[0]++);
        scheduled.remove(0).run();
        assertEquals(1, calls[0]);
    }

    private myau.module.modules.combat.Aura configuredAura(String mode) {
        var aura = Myau.modules().getModule(myau.module.modules.combat.Aura.class);
        minecraft.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.diamond_sword);
        minecraft.thePlayer.inventory.mainInventory[1] = new ItemStack(Items.iron_sword);
        minecraft.thePlayer.inventory.currentItem = 0;
        Myau.settings().targetPlayers.setValue(true);
        Myau.settings().teams.setValue(false);
        Myau.settings().npcDetection.setValue(false);
        aura.rotations.parseString("NONE");
        assertTrue(aura.autoBlock.parseString(mode));
        aura.setEnabled(true);
        return aura;
    }

    private void clientTick() {
        Myau.tick(true);
        minecraft.playerController.updateController();
        minecraft.thePlayer.ticksExisted++;
        minecraft.thePlayer.onUpdateWalkingPlayer();
        Myau.tick(false);
    }

    private static boolean attackPacket(Object packet) {
        return packet instanceof C02PacketUseEntity use
                && use.getAction() == C02PacketUseEntity.Action.ATTACK;
    }

    private List<String> blockActions() {
        var actions = new ArrayList<String>();
        for (Object packet : packets()) {
            if (packet instanceof C02PacketUseEntity use) actions.add(use.getAction().name());
            else if (packet instanceof C08PacketPlayerBlockPlacement) actions.add("BLOCK");
            else if (packet instanceof C07PacketPlayerDigging digging
                    && digging.getStatus() == C07PacketPlayerDigging.Action.RELEASE_USE_ITEM)
                actions.add("RELEASE");
            else if (packet instanceof net.minecraft.network.play.client.C09PacketHeldItemChange slot)
                actions.add("SLOT:" + slot.getSlotId());
        }
        return actions;
    }

    @Test
    public void existingAutoblockModesMatchV1TransactionsAcrossThreeTicks() {
        var interactBlock = List.of("ATTACK", "INTERACT_AT", "INTERACT", "BLOCK");
        for (String mode : List.of("VANILLA", "SPOOF", "HYPIXEL", "BLINK", "INTERACT", "SWAP")) {
            var aura = configuredAura(mode);
            minecraft.playerController.myauSyncCurrentPlayItem();
            packets();
            List<List<String>> expected = switch (mode) {
                case "VANILLA" -> List.of(List.of("ATTACK", "BLOCK"), List.of(), List.of("ATTACK"));
                case "SPOOF" -> List.of(
                        List.of("SLOT:2", "SLOT:0", "ATTACK", "INTERACT_AT", "INTERACT", "BLOCK"),
                        List.of(),
                        List.of("SLOT:2", "SLOT:0", "ATTACK", "INTERACT_AT", "INTERACT", "BLOCK"));
                case "INTERACT" -> List.of(interactBlock, List.of(),
                        List.of("SLOT:2", "SLOT:0", "ATTACK", "INTERACT_AT", "INTERACT", "BLOCK"));
                case "SWAP" -> List.of(interactBlock, List.of("SLOT:1", "BLOCK"),
                        List.of("SLOT:0", "ATTACK", "INTERACT_AT", "INTERACT", "BLOCK"));
                default -> List.of(interactBlock, List.of(),
                        List.of("RELEASE", "ATTACK", "INTERACT_AT", "INTERACT", "BLOCK"));
            };
            for (int tick = 0; tick < expected.size(); tick++) {
                clientTick();
                assertEquals(mode + " tick " + tick, expected.get(tick), blockActions());
            }
            aura.setEnabled(false);
            Myau.resetSession();
            packets();
        }
    }

    @Test
    public void bufferedReleaseAndSlotChangesWaitForTheNextReblockAtLowCps() {
        for (String mode : List.of("HYPIXEL", "BLINK", "INTERACT")) {
            var aura = configuredAura(mode);
            aura.targetCPS.setValue(1);
            minecraft.playerController.myauSyncCurrentPlayItem();
            packets();
            clientTick();
            assertEquals(List.of("ATTACK", "INTERACT_AT", "INTERACT", "BLOCK"), blockActions());
            for (int tick = 1; tick < 20; tick++) {
                clientTick();
                assertTrue(mode + " must retain its entire release window at tick " + tick, packets().isEmpty());
            }
            clientTick();
            assertEquals(mode, mode.equals("INTERACT")
                            ? List.of("SLOT:2", "SLOT:0", "ATTACK", "INTERACT_AT", "INTERACT", "BLOCK")
                            : List.of("RELEASE", "ATTACK", "INTERACT_AT", "INTERACT", "BLOCK"),
                    blockActions());
            aura.setEnabled(false);
            Myau.resetSession();
            packets();
        }
    }

    @Test
    public void spoofReblocksEverySlotSwitchEvenBeforeTheNextAttack() {
        var aura = configuredAura("SPOOF");
        aura.targetCPS.setValue(1);
        minecraft.playerController.myauSyncCurrentPlayItem();
        packets();
        clientTick();
        blockActions();
        clientTick();
        assertTrue(blockActions().isEmpty());
        clientTick();
        assertEquals(List.of("SLOT:2", "SLOT:0", "BLOCK"), blockActions());
    }

    @Test
    public void slotModesUseV1FallbackWhenEveryHotbarSlotIsOccupied() {
        for (String mode : List.of("SPOOF", "INTERACT")) {
            var aura = configuredAura(mode);
            for (int slot = 1; slot < 9; slot++)
                minecraft.thePlayer.inventory.mainInventory[slot] = new ItemStack(Items.stick);
            minecraft.playerController.myauSyncCurrentPlayItem();
            packets();
            List<String> actions = new ArrayList<>();
            for (int tick = 0; tick < 3; tick++) {
                clientTick();
                actions.addAll(blockActions());
            }
            assertTrue(mode + " must use the first unnamed occupied slot", actions.contains("SLOT:1"));
            assertFalse(mode + " slot cycling must not add releases", actions.contains("RELEASE"));
            assertEquals(mode, 2, actions.stream().filter("ATTACK"::equals).count());
            aura.setEnabled(false);
            Myau.resetSession();
            packets();
        }
    }

    @Test
    public void hypixelNoSlowSlotPairAndReleaseStayInTheNextReblockBatch() {
        var aura = configuredAura("HYPIXEL");
        Myau.modules().getModule(myau.module.modules.movement.NoSlow.class).setEnabled(true);
        minecraft.playerController.myauSyncCurrentPlayItem();
        packets();
        clientTick();
        blockActions();
        clientTick();
        assertTrue(packets().isEmpty());
        clientTick();
        var actions = blockActions();
        assertEquals(7, actions.size());
        assertTrue(actions.get(0).startsWith("SLOT:"));
        assertNotEquals("SLOT:0", actions.get(0));
        assertEquals(List.of("SLOT:0", "RELEASE", "ATTACK", "INTERACT_AT", "INTERACT", "BLOCK"),
                actions.subList(1, actions.size()));
        assertEquals(0, minecraft.thePlayer.inventory.currentItem);
        assertFalse(Myau.hotbar().owns(aura));
    }

    @Test
    public void slotFallbackUsesPreviousSlotWhenAllOtherStacksAreNamed() {
        var aura = configuredAura("SPOOF");
        for (int slot = 1; slot < 9; slot++)
            minecraft.thePlayer.inventory.mainInventory[slot] = new ItemStack(Items.stick).setStackDisplayName("Named");
        minecraft.playerController.myauSyncCurrentPlayItem();
        packets();
        clientTick();
        assertEquals(List.of("SLOT:8", "SLOT:0", "ATTACK", "INTERACT_AT", "INTERACT", "BLOCK"), blockActions());
    }

    @Test
    public void autoblockUsesAnyValidEntityInBlockRangeAsV1Did() {
        var aura = configuredAura("VANILLA");
        aura.attackRange.setValue(6F);
        aura.swingRange.setValue(6F);
        aura.autoBlockRange.setValue(3F);
        aura.sort.parseString("HEALTH");
        target.setPosition(0, 0, 5);
        target.setHealth(1F);
        var nearby = new EntityOtherPlayerMP(minecraft.theWorld, new GameProfile(UUID.randomUUID(), "Nearby"));
        nearby.setPosition(0, 0, 2);
        minecraft.theWorld.addEntityToWorld(74, nearby);
        clientTick();
        assertSame(target, aura.getTarget());
        assertTrue(minecraft.thePlayer.isBlocking());
        assertTrue(blockActions().contains("BLOCK"));
    }

    @Test
    public void interactionReblockRequiresV1sEightBlockRayEvenWithRotationsNone() {
        var aura = configuredAura("BLINK");
        target.setPosition(2, 0, 2);
        clientTick();
        assertEquals(List.of("ATTACK"), blockActions());
        assertFalse(minecraft.thePlayer.isUsingItem());
    }

    @Test
    public void forceVisualBlockKeepsTheRenderPoseWithoutRestartingOrUsingTheSword() {
        var aura = configuredAura("BLINK");
        aura.targetCPS.setValue(1);
        clientTick();
        packets();
        clientTick();
        assertFalse(minecraft.thePlayer.isUsingItem());
        var sword = minecraft.thePlayer.getHeldItem();
        int queued = Myau.packets().blink.size();
        assertFalse(Myau.forceVisualBlock(minecraft.thePlayer, sword));
        aura.forceVisualBlock.setValue(true);
        for (int frame = 0; frame < 10; frame++)
            assertTrue(Myau.forceVisualBlock(minecraft.thePlayer, sword));
        assertFalse(minecraft.thePlayer.isBlocking());
        assertEquals(0, minecraft.thePlayer.getItemInUseCount());
        assertEquals(queued, Myau.packets().blink.size());
        assertTrue(Myau.packets().blink.ownedBy(aura));
        assertTrue(packets().isEmpty());

        aura.forceVisualBlock.setValue(false);
        assertFalse(Myau.forceVisualBlock(minecraft.thePlayer, sword));
        assertEquals(queued, Myau.packets().blink.size());
        assertTrue(packets().isEmpty());
    }

    @Test
    public void forceVisualBlockOnlyAppliesToTheEligibleLocalSword() {
        var aura = configuredAura("BLINK");
        aura.forceVisualBlock.setValue(true);
        clientTick();
        var sword = minecraft.thePlayer.getHeldItem();
        assertTrue(Myau.forceVisualBlock(minecraft.thePlayer, sword));
        assertFalse(Myau.forceVisualBlock(target, sword));
        assertFalse(Myau.forceVisualBlock(minecraft.thePlayer, sword.copy()));
        minecraft.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.apple);
        assertFalse(Myau.forceVisualBlock(minecraft.thePlayer, minecraft.thePlayer.getHeldItem()));
        minecraft.thePlayer.inventory.mainInventory[0] = sword;
        target.setPosition(0, 0, 20);
        assertFalse(Myau.forceVisualBlock(minecraft.thePlayer, sword));
        target.setPosition(0, 0, 2);
        aura.autoBlockRequirePress.setValue(true);
        assertFalse(Myau.forceVisualBlock(minecraft.thePlayer, sword));
        aura.autoBlockRequirePress.setValue(false);
        aura.autoBlock.parseString("NONE");
        assertFalse(Myau.forceVisualBlock(minecraft.thePlayer, sword));
        aura.autoBlock.parseString("BLINK");
        clientTick();
        assertTrue(Myau.forceVisualBlock(minecraft.thePlayer, sword));
        aura.setEnabled(false);
        assertFalse(Myau.forceVisualBlock(minecraft.thePlayer, sword));
    }

    @Test
    public void forceVisualBlockDoesNotChangeAnyAutoblockModesPacketsOrLocalUse() {
        for (String mode : List.of("VANILLA", "SPOOF", "HYPIXEL", "BLINK", "INTERACT", "SWAP", "NCP")) {
            var baseline = new ArrayList<List<String>>();
            for (boolean visual : new boolean[] {false, true}) {
                var aura = configuredAura(mode);
                aura.forceVisualBlock.setValue(visual);
                minecraft.playerController.myauSyncCurrentPlayItem();
                packets();
                for (int tick = 0; tick < 6; tick++) {
                    clientTick();
                    Myau.forceVisualBlock(minecraft.thePlayer, minecraft.thePlayer.getHeldItem());
                    var actions = new ArrayList<>(blockActions());
                    actions.add("LOCAL_USE:" + minecraft.thePlayer.getItemInUseCount());
                    actions.add("QUEUED:" + Myau.packets().blink.size());
                    if (!visual) baseline.add(actions);
                    else assertEquals(mode + " tick " + tick, baseline.get(tick), actions);
                }
                aura.setEnabled(false);
                Myau.resetSession();
                packets();
            }
        }
    }

    @Test
    public void autoblockDebuggingDefaultsOffAndDoesNotChangeBlocking() {
        var aura = configuredAura("VANILLA");
        assertFalse(aura.debugging.getValue());
        assertEquals("debugging", aura.debugging.getName());
        try (var logs = new BlockLogs()) {
            clientTick();
            assertTrue(minecraft.thePlayer.isUsingItem());
            assertTrue(packets().stream().anyMatch(C08PacketPlayerBlockPlacement.class::isInstance));
            clientTick();
            aura.setEnabled(false);
            assertFalse(minecraft.thePlayer.isUsingItem());
            assertTrue(packets().stream().anyMatch(C07PacketPlayerDigging.class::isInstance));
            assertTrue(logs.messages.isEmpty());
        }
    }

    @Test
    public void autoblockDebuggingLogsTransitionsNotTheHurtTimeCountdown() {
        var aura = configuredAura("VANILLA");
        aura.debugging.setValue(true);
        minecraft.thePlayer.hurtTime = 7;
        target.hurtTime = 10;
        try (var logs = new BlockLogs()) {
            clientTick();
            assertEquals(1, logs.messages.size());
            String started = logs.messages.getFirst();
            assertTrue(started.contains("blocking sword (block intent"));
            assertTrue(started.contains("mode=VANILLA"));
            assertTrue(started.contains("hurt-time=7"));
            assertTrue(started.contains("target-hurt-time=10"));
            assertTrue(started.contains("local-sword-use=true"));
            for (int hurtTime = 9; hurtTime >= 0; hurtTime--) {
                minecraft.thePlayer.hurtTime = hurtTime;
                target.hurtTime = hurtTime;
                clientTick();
                assertTrue(minecraft.thePlayer.isUsingItem());
            }
            assertEquals("A retained block does not print once per tick", 1, logs.messages.size());
            aura.setEnabled(false);
            assertEquals(2, logs.messages.size());
            assertTrue(logs.messages.get(1).contains("unblocking sword (module disabled, release-intent=true"));
            assertTrue(logs.messages.get(1).contains("target-hurt-time=0"));
            aura.onDisabled();
            assertEquals("Repeated cleanup is not another unblock transition", 2, logs.messages.size());
        }
    }

    @Test
    public void autoblockDebuggingTogglePreservesTheOwnedBlockAndAttackClock() throws Exception {
        var aura = configuredAura("VANILLA");
        clientTick();
        ItemStack sword = minecraft.thePlayer.getItemInUse();
        var delay = Aura.class.getDeclaredField("attackDelayMs");
        delay.setAccessible(true);
        long scheduled = delay.getLong(aura);
        packets();
        try (var logs = new BlockLogs()) {
            for (boolean enabled : new boolean[] {true, false, true}) {
                assertTrue(aura.debugging.setValue(enabled));
                assertEquals(scheduled, delay.getLong(aura));
                assertSame(sword, minecraft.thePlayer.getItemInUse());
                assertTrue(Myau.combatActions().ownsUse(aura));
                assertTrue(packets().isEmpty());
                assertTrue(logs.messages.isEmpty());
            }
            clientTick();
            assertTrue(logs.messages.isEmpty());
        }
    }

    @Test
    public void ncpDebuggingDistinguishesServerReleaseFromLocalUnblocking() {
        var aura = configuredAura("NCP");
        aura.targetCPS.setValue(1);
        aura.debugging.setValue(true);
        try (var logs = new BlockLogs()) {
            for (int tick = 0; tick < 3; tick++) clientTick();
            assertEquals(5, logs.messages.size());
            assertEquals(3, logs.messages.stream().filter(m -> m.contains("blocking sword (block intent")).count());
            assertEquals(2, logs.messages.stream().filter(m -> m.contains("releasing server block (NCP per-tick cycle")).count());
            assertFalse(logs.messages.stream().anyMatch(m -> m.contains("unblocking sword")));
            assertTrue(logs.messages.get(1).contains("release-intent=true"));
            assertTrue(logs.messages.get(1).contains("attack-delay=950ms"));
            assertTrue(logs.messages.stream().allMatch(m -> m.contains("mode=NCP")));
        }
    }

    @Test
    public void spoofDebuggingIdentifiesSlotChangesWithoutSendingARelease() {
        var aura = configuredAura("SPOOF");
        aura.targetCPS.setValue(1);
        aura.debugging.setValue(true);
        try (var logs = new BlockLogs()) {
            clientTick();
            clientTick();
            assertEquals(1, logs.messages.size());
            packets();
            clientTick();
            assertEquals(3, logs.messages.size());
            assertTrue(logs.messages.get(1).contains("unblocking sword (held slot changed, release-intent=false"));
            assertTrue(logs.messages.get(1).contains("attack-delay=900ms"));
            assertFalse(packets().stream().anyMatch(C07PacketPlayerDigging.class::isInstance));
        }
    }

    @Test
    public void blinkModesDebuggingIdentifiesTheNextBlockPhaseAtLowCps() {
        for (String mode : List.of("HYPIXEL", "BLINK")) {
            var aura = configuredAura(mode);
            aura.targetCPS.setValue(1);
            aura.debugging.setValue(true);
            try (var logs = new BlockLogs()) {
                clientTick();
                assertEquals(1, logs.messages.size());
                clientTick();
                assertEquals(mode, 2, logs.messages.size());
                assertTrue(logs.messages.get(1).contains("unblocking sword (block phase, release-intent=true"));
                assertTrue(logs.messages.get(1).contains("phase=1"));
                assertTrue(logs.messages.get(1).contains("attack-delay=950ms"));
                aura.setEnabled(false);
                assertEquals("Already released phase has no duplicate cleanup log", 2, logs.messages.size());
            }
        }
    }

    @Test
    public void autoblockDebuggingObservesExternalLocalUseLossWithoutRepairingIt() throws Exception {
        var aura = configuredAura("VANILLA");
        aura.debugging.setValue(true);
        var block = Aura.class.getDeclaredField("blocking");
        block.setAccessible(true);
        try (var logs = new BlockLogs()) {
            clientTick();
            packets();
            minecraft.thePlayer.clearItemInUse();
            aura.onTick(new myau.events.TickEvent(EventType.POST));
            aura.onTick(new myau.events.TickEvent(EventType.POST));
            assertEquals(2, logs.messages.size());
            assertTrue(logs.messages.get(1).contains("local sword unblocked (item use cleared outside Aura"));
            assertTrue(logs.messages.get(1).contains("release-intent=false"));
            assertTrue(logs.messages.get(1).contains("local-sword-use=false"));
            assertFalse(minecraft.thePlayer.isUsingItem());
            assertTrue("Diagnostics must not reconcile the module's block latch", block.getBoolean(aura));
            assertTrue("Observation must not send a release or reblock packet", packets().isEmpty());
        }
    }

    @Test
    public void autoblockDebuggingPreservesManualReplacementAndReportsSkippedRelease() {
        var aura = configuredAura("VANILLA");
        aura.debugging.setValue(true);
        try (var logs = new BlockLogs()) {
            clientTick();
            packets();
            ItemStack apple = new ItemStack(Items.apple);
            minecraft.thePlayer.inventory.mainInventory[0] = apple;
            minecraft.thePlayer.setItemInUse(apple, 100);
            aura.onTick(new myau.events.TickEvent(EventType.POST));
            aura.setEnabled(false);
            assertEquals(3, logs.messages.size());
            assertTrue(logs.messages.get(1).contains("local sword unblocked (held item changed outside Aura"));
            assertTrue(logs.messages.get(2).contains("unblocking sword (module disabled, release-intent=false"));
            assertSame(apple, minecraft.thePlayer.getItemInUse());
            assertTrue(packets().isEmpty());
        }
    }

    @Test
    public void autoblockDebuggingReportsSessionDiscardWithoutSendingARelease() {
        var aura = configuredAura("VANILLA");
        aura.debugging.setValue(true);
        try (var logs = new BlockLogs()) {
            clientTick();
            packets();
            Myau.resetSession();
            assertEquals(2, logs.messages.size());
            assertTrue(logs.messages.get(1).contains("unblocking sword (session reset, release-intent=false"));
            assertTrue(logs.messages.get(1).contains("attack-delay=100ms"));
            assertFalse(packets().stream().anyMatch(C07PacketPlayerDigging.class::isInstance));
            assertTrue(aura.isEnabled());
            assertTrue(aura.debugging.getValue());
        }
    }

    @Test
    public void autoblockDebuggingReportsModeChangeUsingTheBlockedMode() {
        var aura = configuredAura("VANILLA");
        aura.debugging.setValue(true);
        try (var logs = new BlockLogs()) {
            clientTick();
            aura.autoBlock.parseString("NONE");
            assertEquals(2, logs.messages.size());
            assertTrue(logs.messages.get(1).contains("unblocking sword (autoblock mode changed, release-intent=true"));
            assertTrue(logs.messages.get(1).contains("mode=VANILLA"));
            assertEquals("NONE", aura.autoBlock.getModeString());
            assertFalse(minecraft.thePlayer.isUsingItem());
        }
    }

    @Test
    public void autoblockDebuggingUsesModuleCommandsAndProfilePersistence() throws Exception {
        var aura = configuredAura("VANILLA");
        Myau.commands().intercept(".module Aura debugging true");
        assertTrue(aura.debugging.getValue());
        myau.config.Config.save("block-debug");
        assertTrue(Files.readString(configDirectory.resolve("block-debug.json")).contains("\"debugging\": true"));
        aura.debugging.setValue(false);
        myau.config.Config.load("block-debug");
        assertTrue(aura.debugging.getValue());
    }

    @Test
    public void enabledIdleAuraNeverStopsManualFoodOrBowUse() {
        var aura = configuredAura("NONE");
        aura.weaponsOnly.setValue(false);
        for (var item : new net.minecraft.item.Item[] {Items.apple, Items.bow}) {
            var stack = new ItemStack(item);
            minecraft.thePlayer.inventory.mainInventory[0] = stack;
            minecraft.thePlayer.setItemInUse(stack, 100);
            clientTick();
            assertSame(
                    "Aura must not clear manual use while idle", stack, minecraft.thePlayer.getItemInUse());
            assertFalse(packets().stream().anyMatch(CombatFoundationIntegrationTest::attackPacket));
            minecraft.thePlayer.stopUsingItem();
        }
    }

    @Test
    public void lostRotationUsesTheWinningAimUnlessMultiModuleActionsIsOverriddenOff() {
        var aura = configuredAura("NONE");
        aura.rotations.parseString("SILENT");
        EventManager.register(new Object() {
            @EventTarget(myau.event.types.Priority.HIGHEST)
            public void win(UpdateEvent event) {
                if (event.getType() == EventType.PRE)
                    event.requestRotation(this, 180, 0, 100);
            }
        });
        assertTrue("Multi Module Actions defaults on",
                myau.config.ClientSettings.MULTI_MODULE_ACTIONS.effective(Myau.settings(), aura));
        clientTick();
        assertFalse(Myau.rotationState().ownsRotation(aura));
        assertTrue("A losing module attacks with the winning aim",
                packets().stream().anyMatch(CombatFoundationIntegrationTest::attackPacket));

        aura.setEnabled(false);
        var overrides = aura.sharedOverrides();
        overrides.set(myau.config.ClientSettings.MULTI_MODULE_ACTIONS, false);
        aura.setSharedOverrides(overrides);
        aura.setEnabled(true);
        packets();
        clientTick();
        assertFalse("The override restores the ownership requirement",
                packets().stream().anyMatch(CombatFoundationIntegrationTest::attackPacket));
        overrides = aura.sharedOverrides();
        overrides.inherit(myau.config.ClientSettings.MULTI_MODULE_ACTIONS);
        aura.setSharedOverrides(overrides);
    }

    @Test
    public void guiOrFocusChangeAtWalkingBoundaryPreventsAttackAndUse() {
        var aura = configuredAura("NONE");
        Myau.tick(true);
        minecraft.currentScreen = new net.minecraft.client.gui.GuiScreen() {};
        minecraft.thePlayer.onUpdateWalkingPlayer();
        assertFalse(packets().stream().anyMatch(CombatFoundationIntegrationTest::attackPacket));
        minecraft.currentScreen = null;
        Myau.tick(true);
        minecraft.inGameHasFocus = false;
        minecraft.thePlayer.onUpdateWalkingPlayer();
        assertFalse(packets().stream().anyMatch(CombatFoundationIntegrationTest::attackPacket));
        assertTrue(aura.isEnabled());
    }

    @Test
    public void aimAssistNeedsInputAndRespectsFriendAndClearAirVisibility() throws Exception {
        var aim = Myau.modules().getModule(myau.module.modules.combat.AimAssist.class);
        aim.weaponOnly.setValue(false);
        aim.fovMax.setValue(180F);
        target.setPosition(2, 0, 0);
        aim.requireMousePressed.setValue(true);
        aim.setEnabled(true);
        Myau.tick(true);
        EventManager.call(new myau.events.FrameEvent(1, 0.05, 0, 0));
        assertFalse("No assist before the first attack input", Myau.rotations().ownsRotation(aim));
        KeyBinding.setKeyBindState(minecraft.gameSettings.keyBindAttack.getKeyCode(), true);
        for (int tick = 0; tick < 4; tick++) {
            Myau.tick(true);
            EventManager.call(new myau.events.FrameEvent(1, 0.05, 0, 0));
        }
        assertTrue(
                "Unobstructed air must not count as a solid obstruction", Myau.rotations().ownsRotation(aim));
        Myau.friends().change("add", target.getName());
        Myau.tick(true);
        assertFalse("Adding a friend cancels the prior request", Myau.rotations().ownsRotation(aim));
    }

    @Test
    public void auraModesEmitAttacksBeforeMovementAndNcpReblocksAfterMovement() {
        var intents = new ArrayList<Object>();
        EventManager.register(new Object() {
            @EventTarget
            public void packet(myau.events.PacketEvent event) {
                if (event.getType() == EventType.SEND)
                    intents.add(event.getPacket());
            }
        });
        for (String mode : List.of("NONE", "VANILLA", "SPOOF", "HYPIXEL", "BLINK", "INTERACT", "SWAP", "NCP")) {
            var aura = configuredAura(mode);
            intents.clear();
            for (int tick = 0; tick < 4; tick++) clientTick();
            assertTrue(mode + " must attack through the real walking/controller path",
                    intents.stream().anyMatch(CombatFoundationIntegrationTest::attackPacket));
            if (!mode.equals("NONE")) {
                assertTrue(mode + " must emit C08, not only change local blocking",
                        intents.stream().anyMatch(C08PacketPlayerBlockPlacement.class ::isInstance));
            }
            if (List.of("SPOOF", "INTERACT", "SWAP").contains(mode)) {
                assertTrue(mode + " must emit a server slot change",
                        intents.stream().anyMatch(net.minecraft.network.play.client.C09PacketHeldItemChange
                                        .class ::isInstance));
            }
            int firstMove = -1, firstAttack = -1;
            for (int index = 0; index < intents.size(); index++) {
                if (firstMove < 0
                        && intents.get(index) instanceof net.minecraft.network.play.client.C03PacketPlayer)
                    firstMove = index;
                if (firstAttack < 0 && attackPacket(intents.get(index)))
                    firstAttack = index;
            }
            assertTrue(mode + " attack must follow rotation arbitration but precede its movement packet",
                    firstAttack >= 0 && firstMove > firstAttack);
            aura.setEnabled(false);
            assertFalse(
                    mode + " disable must clear only its owned local use", minecraft.thePlayer.isUsingItem());
            Myau.resetSession();
            packets();
        }
    }

    @Test
    public void swordBlockedBeforeEnablingAuraContinuesFromTheModesBlockedPhase() {
        for (String mode : List.of("VANILLA", "SPOOF", "HYPIXEL", "BLINK", "INTERACT", "SWAP", "NCP")) {
            var aura = configuredAura(mode);
            aura.setEnabled(false);
            var sword = minecraft.thePlayer.getHeldItem();
            minecraft.playerController.sendUseItem(minecraft.thePlayer, minecraft.theWorld, sword);
            assertSame(sword, minecraft.thePlayer.getItemInUse());
            minecraft.thePlayer.onUpdateWalkingPlayer();
            packets();
            aura.setEnabled(true);
            assertSame("Enabling alone must preserve manual use", sword, minecraft.thePlayer.getItemInUse());
            assertTrue(packets().isEmpty());

            List<List<String>> expected = switch (mode) {
                case "VANILLA" -> List.of(List.of("ATTACK"), List.of(), List.of("ATTACK"));
                case "SPOOF" -> List.of(List.of(),
                        List.of("SLOT:2", "SLOT:0", "ATTACK", "INTERACT_AT", "INTERACT", "BLOCK"), List.of());
                case "INTERACT" -> List.of(List.of(),
                        List.of("SLOT:2", "SLOT:0", "ATTACK", "INTERACT_AT", "INTERACT", "BLOCK"), List.of());
                case "SWAP" -> List.of(List.of("SLOT:1", "BLOCK"),
                        List.of("SLOT:0", "ATTACK", "INTERACT_AT", "INTERACT", "BLOCK"), List.of("SLOT:1", "BLOCK"));
                case "NCP" -> List.of(List.of("RELEASE", "ATTACK", "INTERACT_AT", "INTERACT", "BLOCK"),
                        List.of("RELEASE", "INTERACT_AT", "INTERACT", "BLOCK"),
                        List.of("RELEASE", "ATTACK", "INTERACT_AT", "INTERACT", "BLOCK"));
                default -> List.of(List.of(),
                        List.of("RELEASE", "ATTACK", "INTERACT_AT", "INTERACT", "BLOCK"), List.of());
            };
            for (int tick = 0; tick < expected.size(); tick++) {
                clientTick();
                assertEquals(mode + " tick " + tick, expected.get(tick), blockActions());
                if (tick == 0 && (mode.equals("VANILLA") || mode.equals("SPOOF"))) {
                    assertSame(mode + " retains the original block", sword, minecraft.thePlayer.getItemInUse());
                    var cancel = new CancelUseEvent();
                    EventManager.call(cancel);
                    assertTrue(mode + " now owns the manual block", cancel.isCancelled());
                    if (mode.equals("VANILLA"))
                        assertTrue(Myau.inputs().ownedBy(aura, minecraft.gameSettings.keyBindUseItem));
                }
            }
            aura.setEnabled(false);
            assertFalse(mode + " cleanup must clear the handed-off block", minecraft.thePlayer.isUsingItem());
            Myau.resetSession();
            packets();
        }
    }

    @Test
    public void requiredManualPressSurvivesSyntheticHoldAndReleasesOnPhysicalRelease() throws Exception {
        var pressed = new java.util.concurrent.atomic.AtomicBoolean(true);
        var inputs = Myau.class.getDeclaredField("inputs");
        inputs.setAccessible(true);
        inputs.set(null, new myau.management.InputManager(code -> pressed.get()));
        var aura = configuredAura("VANILLA");
        aura.autoBlockRequirePress.setValue(true);
        clientTick();
        assertTrue(minecraft.thePlayer.isUsingItem());
        assertTrue(Myau.inputs().ownedBy(aura, minecraft.gameSettings.keyBindUseItem));
        packets();
        pressed.set(false);
        clientTick();
        assertFalse(minecraft.thePlayer.isUsingItem());
        assertTrue(packets().stream().anyMatch(packet -> packet instanceof C07PacketPlayerDigging digging
                && digging.getStatus() == C07PacketPlayerDigging.Action.RELEASE_USE_ITEM));
    }

    @Test
    public void adoptedManualBlockUsesTheModesBufferForItsFirstReleaseOrSlotChange() throws Exception {
        var inputs = Myau.class.getDeclaredField("inputs");
        inputs.setAccessible(true);
        inputs.set(null, new myau.management.InputManager(code -> true));
        for (String mode : List.of("HYPIXEL", "BLINK", "INTERACT")) {
            var aura = configuredAura(mode);
            aura.setEnabled(false);
            aura.autoBlockRequirePress.setValue(true);
            var sword = minecraft.thePlayer.getHeldItem();
            minecraft.thePlayer.setItemInUse(sword, sword.getMaxItemUseDuration());
            var buffered = new ArrayList<Boolean>();
            Object observer = new Object() {
                @EventTarget
                public void packet(myau.events.PacketEvent event) {
                    if (event.getType() == EventType.SEND
                            && (event.getPacket() instanceof C07PacketPlayerDigging digging
                                    && digging.getStatus() == C07PacketPlayerDigging.Action.RELEASE_USE_ITEM
                                || event.getPacket() instanceof net.minecraft.network.play.client.C09PacketHeldItemChange))
                        buffered.add(Myau.packets().blink.ownedBy(aura));
                }
            };
            EventManager.register(observer);
            aura.setEnabled(true);
            clientTick();
            assertEquals(mode, List.of(true), buffered);
            assertTrue(mode + " defers its first release window until the next block phase", packets().isEmpty());
            EventManager.unregister(observer);
            aura.setEnabled(false);
            Myau.resetSession();
            packets();
        }
    }

    @Test
    public void manualSwordBlockIsPreservedUntilAutoblockCanTakeOwnership() {
        for (String condition : List.of("NONE", "PRESS", "RANGE", "OWNER", "NO_TARGET", "BUFFER", "HOTBAR",
                "NO_SECOND_SWORD", "INPUT", "HYPIXEL_HOTBAR")) {
            var aura = configuredAura(switch (condition) {
                case "NONE" -> "NONE";
                case "BUFFER" -> "BLINK";
                case "HOTBAR" -> "SPOOF";
                case "NO_SECOND_SWORD" -> "SWAP";
                case "INPUT" -> "VANILLA";
                case "HYPIXEL_HOTBAR" -> "HYPIXEL";
                default -> "NCP";
            });
            aura.setEnabled(false);
            var sword = minecraft.thePlayer.getHeldItem();
            minecraft.thePlayer.setItemInUse(sword, sword.getMaxItemUseDuration());
            if (condition.equals("NO_SECOND_SWORD")) minecraft.thePlayer.inventory.mainInventory[1] = null;
            if (condition.equals("HYPIXEL_HOTBAR"))
                Myau.modules().getModule(myau.module.modules.movement.NoSlow.class).setEnabled(true);
            aura.autoBlockRequirePress.setValue(condition.equals("PRESS"));
            aura.attackRange.setValue(5F);
            aura.swingRange.setValue(5F);
            target.setPosition(0, 0, condition.equals("RANGE") ? 4 : 2);
            aura.autoBlockRange.setValue(3F);
            if (condition.equals("NO_TARGET")) Myau.settings().targetPlayers.setValue(false);
            var intents = new ArrayList<Object>();
            Object observer = new Object() {
                @EventTarget(myau.event.types.Priority.HIGHEST)
                public void reserve(myau.events.PlayerActionEvent event) {
                    if (condition.equals("OWNER")) assertTrue(Myau.combatActions().claimUse(this));
                    if (condition.equals("HOTBAR")) assertTrue(Myau.hotbar().select(this, 0, true));
                    if (condition.equals("HYPIXEL_HOTBAR")) assertTrue(Myau.hotbar().select(this, 0, true));
                    if (condition.equals("INPUT")) assertTrue(Myau.inputs().hold(this, minecraft.gameSettings.keyBindUseItem));
                }
                @EventTarget
                public void packet(myau.events.PacketEvent event) {
                    if (event.getType() == EventType.SEND) intents.add(event.getPacket());
                }
            };
            EventManager.register(observer);
            if (condition.equals("BUFFER")) assertTrue(Myau.packets().lag.acquire(observer, -1));
            aura.setEnabled(true);
            clientTick();
            if (condition.equals("RANGE")) assertNotNull(aura.getTarget());
            assertSame(condition, sword, minecraft.thePlayer.getItemInUse());
            assertFalse(condition, intents.stream().anyMatch(packet -> attackPacket(packet)
                    || packet instanceof C07PacketPlayerDigging || packet instanceof C08PacketPlayerBlockPlacement));
            assertFalse(condition + " must not retain a partial use claim", Myau.combatActions().ownsUse(aura));
            assertFalse(condition + " must not retain a partial hotbar claim", Myau.hotbar().owns(aura));
            assertFalse(condition + " must not retain a partial buffer claim", Myau.packets().blink.ownedBy(aura));
            assertFalse(condition + " must not retain a partial input claim",
                    Myau.inputs().ownedBy(aura, minecraft.gameSettings.keyBindUseItem));
            aura.setEnabled(false);
            assertSame(condition + " disable must preserve unclaimed use", sword, minecraft.thePlayer.getItemInUse());
            EventManager.unregister(observer);
            Myau.modules().getModule(myau.module.modules.movement.NoSlow.class).setEnabled(false);
            minecraft.thePlayer.stopUsingItem();
            Myau.settings().targetPlayers.setValue(true);
            Myau.resetSession();
            packets();
        }
    }

    @Test
    public void ncpReblocksEveryTickWithSigmaInteractionPairEvenBetweenAttacks() {
        var aura = configuredAura("NCP");
        var localBlockStates = new ArrayList<Boolean>();
        EventManager.register(new Object() {
            @EventTarget
            public void packet(myau.events.PacketEvent event) {
                if (event.getType() == EventType.SEND && (event.getPacket() instanceof C07PacketPlayerDigging
                        || event.getPacket() instanceof C08PacketPlayerBlockPlacement
                        || event.getPacket() instanceof net.minecraft.network.play.client.C03PacketPlayer)) {
                    localBlockStates.add(minecraft.thePlayer.isBlocking());
                }
            }
        });
        int attacks = 0;
        for (int tick = 0; tick < 6; tick++) {
            clientTick();
            var sent = packets();
            int release = -1, attack = -1, interactAt = -1, interact = -1, block = -1, movement = -1;
            int blocks = 0;
            for (int index = 0; index < sent.size(); index++) {
                Object packet = sent.get(index);
                if (packet instanceof C07PacketPlayerDigging digging
                        && digging.getStatus() == C07PacketPlayerDigging.Action.RELEASE_USE_ITEM) release = index;
                if (attackPacket(packet)) { attack = index; attacks++; }
                if (packet instanceof C02PacketUseEntity use) {
                    if (use.getAction() == C02PacketUseEntity.Action.INTERACT_AT) {
                        interactAt = index;
                        var hit = use.getHitVec();
                        assertTrue(hit.xCoord >= -0.5 && hit.xCoord <= 0.5);
                        assertTrue(hit.yCoord >= 0 && hit.yCoord <= 2);
                        assertTrue(hit.zCoord >= -0.5 && hit.zCoord <= 0.5);
                    } else if (use.getAction() == C02PacketUseEntity.Action.INTERACT) interact = index;
                }
                if (packet instanceof C08PacketPlayerBlockPlacement) { block = index; blocks++; }
                if (packet instanceof net.minecraft.network.play.client.C03PacketPlayer) movement = index;
            }
            assertEquals("Exactly one reblock each tick", 1, blocks);
            assertTrue(movement >= 0 && interactAt > movement && interact > interactAt && block > interact);
            if (tick > 0) assertTrue(release >= 0 && release < movement);
            if (attack >= 0) {
                assertTrue(attack < interactAt);
                if (tick > 0) assertTrue(release < attack);
            }
            assertTrue(minecraft.thePlayer.isUsingItem());
        }
        assertTrue("CPS still leaves non-attack ticks", attacks > 0 && attacks < 6);
        assertFalse(localBlockStates.isEmpty());
        assertTrue("Local sword use must survive the entire NCP packet cycle",
                localBlockStates.stream().allMatch(Boolean::booleanValue));
        aura.autoBlock.parseString("NONE");
        assertFalse(minecraft.thePlayer.isUsingItem());
        assertTrue(packets().stream().anyMatch(packet -> packet instanceof C07PacketPlayerDigging));
    }

    @Test
    public void ncpNeverReblocksAfterDisableOrSwordReplacementDuringMovement() {
        for (boolean disable : new boolean[] {true, false}) {
            var aura = configuredAura("NCP");
            var replacement = new ItemStack(Items.iron_sword);
            Object observer = new Object() {
                @EventTarget
                public void packet(myau.events.PacketEvent event) {
                    if (event.getType() == EventType.SEND
                            && event.getPacket() instanceof net.minecraft.network.play.client.C03PacketPlayer) {
                        if (disable) aura.setEnabled(false);
                        else {
                            minecraft.thePlayer.inventory.mainInventory[0] = replacement;
                            minecraft.thePlayer.setItemInUse(replacement, replacement.getMaxItemUseDuration());
                        }
                    }
                }
            };
            EventManager.register(observer);
            clientTick();
            EventManager.unregister(observer);
            assertFalse(packets().stream().anyMatch(packet -> packet instanceof C08PacketPlayerBlockPlacement));
            if (disable) assertFalse(minecraft.thePlayer.isUsingItem());
            else assertSame(replacement, minecraft.thePlayer.getItemInUse());
            aura.setEnabled(false);
            minecraft.thePlayer.stopUsingItem();
            Myau.resetSession();
            packets();
        }
    }

    @Test
    public void ncpRespectsForeignUseOwnerBeforeSendingAnyCombatTransaction() {
        var aura = configuredAura("NCP");
        Object foreign = new Object();
        EventManager.register(new Object() {
            @EventTarget(myau.event.types.Priority.HIGHEST)
            public void reserve(myau.events.PlayerActionEvent event) {
                assertTrue(Myau.combatActions().claimUse(foreign));
            }
        });
        clientTick();
        assertFalse(packets().stream().anyMatch(packet -> attackPacket(packet)
                || packet instanceof C08PacketPlayerBlockPlacement
                || packet instanceof C02PacketUseEntity));
        assertTrue(Myau.combatActions().ownsUse(foreign));
        aura.setEnabled(false);
        assertTrue(Myau.combatActions().ownsUse(foreign));
        assertFalse(minecraft.thePlayer.isUsingItem());
    }

    @Test
    public void ncpCleanupPreservesManualItemUseAndDoesNotReplayAcrossSessions() {
        var aura = configuredAura("NCP");
        clientTick();
        packets();
        var food = new ItemStack(Items.bread);
        minecraft.thePlayer.inventory.mainInventory[0] = food;
        minecraft.thePlayer.setItemInUse(food, food.getMaxItemUseDuration());
        aura.setEnabled(false);
        assertSame(food, minecraft.thePlayer.getItemInUse());
        assertFalse(packets().stream().anyMatch(packet -> packet instanceof C07PacketPlayerDigging));
        minecraft.thePlayer.stopUsingItem();
        configuredAura("NCP");
        clientTick();
        packets();
        Myau.resetSession();
        assertFalse(packets().stream().anyMatch(packet -> packet instanceof C07PacketPlayerDigging
                || packet instanceof C08PacketPlayerBlockPlacement));
        assertTrue(aura.isEnabled());
    }

    @Test
    public void reblockModesNeverPutUseAfterAttackWithoutInteraction() {
        // Grim's PacketOrderJ flags a use/placement packet that arrives while the order
        // processor still sees this tick's attack and no entity interaction.
        for (String mode : List.of("SPOOF", "HYPIXEL", "BLINK", "INTERACT", "SWAP", "NCP")) {
            var aura = configuredAura(mode);
            List<Object> sent = new ArrayList<>();
            boolean attacking = false, interacting = false, sawBlock = false;
            for (int tick = 0; tick < 12; tick++) {
                clientTick();
                for (Object packet : packets()) {
                    sent.add(packet);
                    if (attackPacket(packet)) {
                        attacking = true;
                    } else if (packet instanceof C02PacketUseEntity) {
                        interacting = true;
                    } else if (packet instanceof C08PacketPlayerBlockPlacement) {
                        assertFalse(mode + " sent use after attack without an interaction packet: " + sent,
                                attacking && !interacting);
                        assertTrue(mode + " must renew its block through the interaction pair",
                                interacting || !attacking);
                        sawBlock = true;
                    } else if (packet instanceof net.minecraft.network.play.client.C03PacketPlayer) {
                        attacking = false;
                        interacting = false;
                    }
                }
            }
            assertTrue(mode + " must still emit its block", sawBlock);
            assertTrue(mode + " must still attack", sent.stream().anyMatch(
                    CombatFoundationIntegrationTest::attackPacket));
            aura.setEnabled(false);
            Myau.resetSession();
            packets();
        }
    }

    @Test
    public void bufferModesNeverBypassForeignOwnerOrEmitPartialActions() {
        var intents = new ArrayList<Object>();
        EventManager.register(new Object() {
            @EventTarget
            public void packet(myau.events.PacketEvent event) {
                if (event.getType() == EventType.SEND)
                    intents.add(event.getPacket());
            }
        });
        Object foreign = new Object();
        for (String mode : List.of("HYPIXEL", "BLINK", "INTERACT")) {
            var aura = configuredAura(mode);
            assertTrue(Myau.packets().lag.acquire(foreign, -1));
            intents.clear();
            clientTick();
            assertFalse(mode + " must skip combat when its required buffer is denied",
                    intents.stream().anyMatch(packet
                            -> attackPacket(packet) || packet instanceof C08PacketPlayerBlockPlacement
                                    || packet
                                            instanceof net.minecraft.network.play.client
                                                    .C09PacketHeldItemChange));
            assertTrue(Myau.packets().lag.ownedBy(foreign));
            assertTrue(mode + " must release its partial use claim", Myau.combatActions().claimUse(foreign));
            Myau.combatActions().releaseOwner(foreign);
            aura.setEnabled(false);
            assertTrue(Myau.packets().lag.ownedBy(foreign));
            Myau.packets().lag.release(foreign, false);
            Myau.resetSession();
            packets();
        }
    }

    @Test
    public void combatProfilesKeepNamedModesSettingsAndIndependentBinds() throws Exception {
        var aura = configuredAura("SWAP");
        var aim = Myau.modules().getModule(myau.module.modules.combat.AimAssist.class);
        var anti = Myau.modules().getModule(myau.module.modules.combat.AntiFireball.class);
        aim.aimRandomization.setValue(73);
        anti.range.setValue(6.5F);
        aura.targetCPS.setValue(13);
        aura.forceVisualBlock.setValue(true);
        aura.setKey(19);
        myau.config.Config.save("combat");
        aura.autoBlock.parseString("NONE");
        aura.targetCPS.setValue(4);
        aura.forceVisualBlock.setValue(false);
        aim.aimRandomization.setValue(12);
        anti.range.setValue(3F);
        aura.setKey(20);
        myau.config.Config.load("combat");
        assertEquals("SWAP", aura.autoBlock.getModeString());
        assertEquals(Integer.valueOf(13), aura.targetCPS.getValue());
        assertTrue(aura.forceVisualBlock.getValue());
        assertEquals(Integer.valueOf(73), aim.aimRandomization.getValue());
        assertEquals(Float.valueOf(6.5F), anti.range.getValue());
        assertEquals(20, aura.getKey());
        assertFalse(List.of(aura.autoBlock.getModes()).contains("FAKE"));
    }

    @Test
    public void attackCadenceCarriesFractionalTickRemainder() {
        var aura = configuredAura("NONE");
        aura.targetCPS.setValue(13);
        int attacks = 0;
        for (int tick = 0; tick < 40; tick++) {
            clientTick();
            attacks += (int) packets().stream().filter(CombatFoundationIntegrationTest::attackPacket).count();
        }
        assertTrue("13 CPS should remain near 26 attacks over 40 ticks, got " + attacks,
                attacks >= 25 && attacks <= 27);
    }

    @Test
    public void slotModesRejectForeignHotbarWithoutPartialCombatActions() {
        Object foreign = new Object();
        var intents = new ArrayList<Object>();
        EventManager.register(new Object() {
            @EventTarget
            public void packet(myau.events.PacketEvent event) {
                if (event.getType() == EventType.SEND)
                    intents.add(event.getPacket());
            }
        });
        for (String mode : List.of("SPOOF", "INTERACT", "SWAP")) {
            var aura = configuredAura(mode);
            assertTrue(Myau.hotbar().select(foreign, 0, true));
            intents.clear();
            for (int tick = 0; tick < 8; tick++) clientTick();
            assertFalse(mode + " must skip combat when its required hotbar is denied",
                    intents.stream().anyMatch(packet
                            -> attackPacket(packet) || packet instanceof C08PacketPlayerBlockPlacement
                                    || packet
                                            instanceof net.minecraft.network.play.client
                                                    .C09PacketHeldItemChange));
            assertTrue(mode + " must release its partial use claim", Myau.combatActions().claimUse(foreign));
            Myau.combatActions().releaseOwner(foreign);
            aura.setEnabled(false);
            assertTrue(Myau.hotbar().select(foreign, 1, true));
            Myau.hotbar().releaseOwner(foreign);
            Myau.resetSession();
            packets();
        }
    }

    @Test
    public void namedTargetsCannotBypassStructuralOrSharedSpeciesFilters() throws Exception {
        var targets = Myau.targetManager();
        assertTrue(targets.isAllowedTarget(target, null, myau.management.TargetManager.Use.ACTION));
        Myau.targets().change("add", target.getName());
        assertTrue(targets.isExplicitTarget(target));
        Myau.settings().targetPlayers.setValue(false);
        assertFalse(targets.isAllowedTarget(target, null, myau.management.TargetManager.Use.ACTION));
        Myau.settings().targetPlayers.setValue(true);
        Myau.targets().change("add", minecraft.thePlayer.getName());
        assertFalse(targets.isValidEntity(minecraft.thePlayer));
        assertFalse(targets.isExplicitTarget(minecraft.thePlayer));
        target.isDead = true;
        assertFalse(targets.isExplicitTarget(target));
        target.isDead = false;
        minecraft.thePlayer.ridingEntity = target;
        assertFalse(targets.isAllowedTarget(target, null, myau.management.TargetManager.Use.ACTION));
        minecraft.thePlayer.ridingEntity = null;
        target.posX = Double.NaN;
        assertFalse(targets.isAllowedTarget(target, null, myau.management.TargetManager.Use.ACTION));
        target.setPosition(0, 0, 2);
        minecraft.theWorld.removeEntityFromWorld(73);
        assertFalse(targets.isExplicitTarget(target));
    }

    @SuppressWarnings("unchecked")
    private void publishTabPlayer(net.minecraft.entity.player.EntityPlayer player) throws Exception {
        var field = NetHandlerPlayClient.class.getDeclaredField("playerInfoMap");
        field.setAccessible(true);
        var players = (java.util.Map<UUID, net.minecraft.client.network.NetworkPlayerInfo>) field.get(
                minecraft.getNetHandler());
        players.put(player.getUniqueID(),
                new net.minecraft.client.network.NetworkPlayerInfo(player.getGameProfile()));
    }

    @Test
    public void sharedNpcAndTeammateChecksFollowLiveTabArmorAndTeamState() throws Exception {
        var targets = Myau.targetManager();
        Myau.settings().npcDetection.setValue(true);
        Myau.settings().npcTablist.setValue(true);
        Myau.settings().npcMotion.setValue(false);
        Myau.settings().npcCloseSpawn.setValue(false);
        targets.resetSession();
        target.ticksExisted = 100;
        assertFalse("the tablist grace tolerates a late entry", targets.isBot(target, null));
        target.ticksExisted = 141;
        assertTrue("tablist detection needs a published tab entry", targets.isBot(target, null));
        publishTabPlayer(target);
        assertFalse(targets.isBot(target, null));
        Myau.settings().npcTablist.setValue(false);
        Myau.settings().npcMotion.setValue(true);
        targets.resetSession();
        target.ticksExisted = 200;
        assertFalse(targets.isBot(target, null));
        target.ticksExisted = 241;
        assertTrue("a settled NPC fails the motion check", targets.isBot(target, null));
        target.setPosition(target.posX + 1, target.posY, target.posZ);
        assertFalse("observed movement clears the motion check", targets.isBot(target, null));
        Myau.settings().npcDetection.setValue(false);
        assertFalse(targets.isBot(target, null));

        Myau.settings().teams.setValue(true);
        Myau.settings().teammateVanillaTeam.setValue(false);
        Myau.settings().teammateNameColor.setValue(false);
        Myau.settings().teammateArmorColor.setValue(false);
        assertFalse("no enabled check excludes anyone",
                targets.excludedAsTeammate(target, null, myau.management.TargetManager.Use.ACTION));
        var ownArmor = new ItemStack(Items.leather_helmet);
        var otherArmor = new ItemStack(Items.leather_helmet);
        ((net.minecraft.item.ItemArmor) ownArmor.getItem()).setColor(ownArmor, 0x334455);
        ((net.minecraft.item.ItemArmor) otherArmor.getItem()).setColor(otherArmor, 0x334455);
        minecraft.thePlayer.inventory.armorInventory[3] = ownArmor;
        target.inventory.armorInventory[3] = otherArmor;
        Myau.settings().teammateArmorColor.setValue(true);
        assertTrue(targets.excludedAsTeammate(target, null, myau.management.TargetManager.Use.ACTION));
        ((net.minecraft.item.ItemArmor) otherArmor.getItem()).setColor(otherArmor, 0x445566);
        assertFalse(targets.excludedAsTeammate(target, null, myau.management.TargetManager.Use.ACTION));
        Myau.settings().teammateArmorColor.setValue(false);

        Myau.settings().teammateNameColor.setValue(true);
        var scoreboard = minecraft.theWorld.getScoreboard();
        var ownTeam = scoreboard.createTeam("own");
        ownTeam.setNamePrefix("§a");
        var otherTeam = scoreboard.createTeam("other");
        otherTeam.setNamePrefix("§a");
        scoreboard.addPlayerToTeam(minecraft.thePlayer.getName(), "own");
        scoreboard.addPlayerToTeam(target.getName(), "other");
        assertTrue(targets.excludedAsTeammate(target, null, myau.management.TargetManager.Use.ACTION));
        otherTeam.setNamePrefix("§c");
        assertFalse(targets.excludedAsTeammate(target, null, myau.management.TargetManager.Use.ACTION));
        Myau.settings().teammateNameColor.setValue(false);

        Myau.settings().teammateVanillaTeam.setValue(true);
        scoreboard.removePlayerFromTeam(target.getName(), otherTeam);
        scoreboard.addPlayerToTeam(target.getName(), "own");
        assertTrue(targets.excludedAsTeammate(target, null, myau.management.TargetManager.Use.ACTION));
        scoreboard.removePlayerFromTeam(target.getName(), ownTeam);
        scoreboard.addPlayerToTeam(target.getName(), "other");
        assertFalse(targets.excludedAsTeammate(target, null, myau.management.TargetManager.Use.ACTION));

        Myau.settings().teams.setValue(false);
        assertFalse(targets.excludedAsTeammate(target, null, myau.management.TargetManager.Use.ACTION));
        Myau.friends().change("add", target.getName());
        assertFalse("Friends stay excluded from shared eligibility",
                targets.isAllowedTarget(target, null, myau.management.TargetManager.Use.ACTION));
        Myau.friends().change("remove", target.getName());
        Myau.settings().teammateVanillaTeam.setValue(false);
    }

    @Test
    public void sharedTargetPreferencesRoundTripInClientFileOnly() throws Exception {
        Myau.settings().npcDetection.setValue(true);
        Myau.settings().npcTablist.setValue(true);
        Myau.settings().targetEntities.setValue(true);
        Myau.settings().entityTargets.select("Zombie", true);
        myau.config.Config.savePersistent();
        String client = Files.readString(configDirectory.resolve("client.json"));
        assertTrue(client.contains("\"npc-detection\": true"));
        assertTrue(client.contains("\"target-entities\": true"));
        assertTrue(client.contains("\"entity-targets\""));
        assertTrue(client.contains("\"Zombie\""));
        myau.config.Config.save("combat");
        assertFalse(Files.readString(configDirectory.resolve("combat.json")).contains("npc-detection"));
        Myau.settings().npcDetection.setValue(false);
        Myau.settings().npcTablist.setValue(false);
        Myau.settings().targetEntities.setValue(false);
        Myau.settings().entityTargets.select("Zombie", false);
        myau.config.Config.initialize(configDirectory);
        assertTrue(Myau.settings().npcDetection.getValue());
        assertTrue(Myau.settings().npcTablist.getValue());
        assertTrue(Myau.settings().targetEntities.getValue());
        assertTrue(Myau.settings().entityTargets.selected("Zombie"));
        Myau.settings().npcDetection.setValue(false);
        Myau.settings().npcTablist.setValue(false);
        Myau.settings().targetEntities.setValue(false);
        Myau.settings().entityTargets.select("Zombie", false);
    }

    @Test
    public void auraUsesSharedEntityTargetSelection() {
        var aura = configuredAura("NONE");
        var zombie = new net.minecraft.entity.monster.EntityZombie(minecraft.theWorld);
        zombie.setPosition(0, 0, 2);
        minecraft.theWorld.addEntityToWorld(221, zombie);
        try {
            Myau.settings().targetPlayers.setValue(false);
            Myau.settings().targetEntities.setValue(true);
            Myau.settings().entityTargets.select("Zombie", true);
            clientTick();
            assertSame(zombie, aura.getTarget());
            Myau.settings().entityTargets.select("Zombie", false);
            clientTick();
            assertNull(aura.getTarget());
        } finally {
            aura.setEnabled(false);
            Myau.settings().targetPlayers.setValue(true);
            Myau.settings().targetEntities.setValue(false);
            Myau.settings().entityTargets.select("Zombie", false);
            minecraft.theWorld.removeEntityFromWorld(221);
        }
    }

    @Test
    public void entityTypeSelectionAndConditionsGateSharedEligibility() {
        var targets = Myau.targetManager();
        Myau.settings().targetEntities.setValue(true);
        Myau.settings().npcDetection.setValue(false);
        var zombie = new net.minecraft.entity.monster.EntityZombie(minecraft.theWorld);
        zombie.setPosition(0, 0, 3);
        minecraft.theWorld.addEntityToWorld(221, zombie);
        try {
            Myau.settings().entityTargets.select("Zombie", false);
            assertFalse("an unselected type is not a shared target",
                    targets.isAllowedTarget(zombie, null, myau.management.TargetManager.Use.ACTION));
            Myau.settings().entityTargets.select("Zombie", true);
            assertTrue(targets.isAllowedTarget(zombie, null, myau.management.TargetManager.Use.ACTION));
            Myau.settings().entityTargets.condition("Zombie",
                    new myau.config.EntityTargets.Condition("", false, true));
            assertFalse("the attacked condition rejects an untouched entity",
                    targets.isAllowedTarget(zombie, null, myau.management.TargetManager.Use.ACTION));
            targets.playerDamaged(zombie);
            assertTrue(targets.isAllowedTarget(zombie, null, myau.management.TargetManager.Use.ACTION));
            Myau.settings().entityTargets.condition("Zombie",
                    new myau.config.EntityTargets.Condition("zomb", false, true));
            assertTrue("the name condition also passes",
                    targets.isAllowedTarget(zombie, null, myau.management.TargetManager.Use.ACTION));
            Myau.settings().entityTargets.condition("Zombie",
                    new myau.config.EntityTargets.Condition("skeleton", false, true));
            assertFalse("every enabled condition must pass",
                    targets.isAllowedTarget(zombie, null, myau.management.TargetManager.Use.ACTION));
        } finally {
            Myau.settings().entityTargets.condition("Zombie", myau.config.EntityTargets.Condition.EMPTY);
            Myau.settings().entityTargets.select("Zombie", false);
            Myau.settings().targetEntities.setValue(false);
            minecraft.theWorld.removeEntityFromWorld(221);
            targets.resetSession();
        }
    }

    @Test
    public void sharedHealthSourceFallsBackAndPredictIgnoresReportedHealth() {
        var health = Myau.health();
        var shared = Myau.settings();
        try {
            shared.healthSource.parseString("ENTITY_METADATA");
            assertEquals(20.0F, health.health(target, null), 0.01F);
            shared.healthSource.parseString("TABLIST");
            assertEquals("a missing objective is not zero health", 20.0F,
                    health.health(target, null), 0.01F);
            shared.healthSource.parseString("PREDICT");
            health.reset();
            float seed = minecraft.thePlayer.getMaxHealth();
            target.setHealth(1.0F);
            assertEquals("Predict never reads reported health", seed,
                    health.health(target, null), 0.01F);
            var eye = new net.minecraft.util.Vec3(minecraft.thePlayer.posX,
                    minecraft.thePlayer.posY + 1.62, minecraft.thePlayer.posZ);
            float[] angles = myau.util.math.RotationMath.angles(eye,
                    new net.minecraft.util.Vec3(target.posX, target.posY, target.posZ));
            health.recordAttack(target, angles[0], angles[1]);
            health.entityHurt(target);
            assertTrue("a matched fresh hurt event spends the estimate",
                    health.health(target, null) < seed);
        } finally {
            target.setHealth(20.0F);
            shared.healthSource.parseString("ENTITY_METADATA");
            health.reset();
        }
    }

    @Test
    public void combatBatchAppendsWithoutReorderingExistingModules() {
        assertEquals(List.of("Sprint", "Keep Sprint", "AutoTool", "FastPlace",
                             "AimAssist", "AntiFireball", "Aura", "AutoClicker", "Backtrack", "Blink", "Bridge Assist", "Scaffold", "Speed", "Phase", "Velocity", "Flight", "NoSlow", "Criticals", "Zoom", "InventoryMove", "ChestStealer", "InventoryManager"),
                Myau.modules().ordinaryModules().stream().map(myau.module.Module::getName).toList());
    }

    @Test
    public void ongoingAuraBlockHonorsForeignUseOwnerAtVanillaInputBoundary() {
        var aura = configuredAura("VANILLA");
        clientTick();
        assertTrue(minecraft.thePlayer.isUsingItem());
        Myau.tick(true);
        minecraft.playerController.onStoppedUsingItem(minecraft.thePlayer);
        assertTrue("Aura may retain its owned block across the normal input boundary",
                minecraft.thePlayer.isUsingItem());
        Myau.tick(true);
        Object foreign = new Object();
        assertTrue(Myau.combatActions().claimUse(foreign));
        minecraft.playerController.onStoppedUsingItem(minecraft.thePlayer);
        assertFalse("A foreign use claim must prevent Aura cancelling release",
                minecraft.thePlayer.isUsingItem());
        assertTrue(Myau.combatActions().ownsUse(foreign));
        aura.setEnabled(false);
        assertTrue(Myau.combatActions().ownsUse(foreign));
    }

    @Test
    public void autoblockCadenceUsesTargetCpsAcrossReleasedPhases() {
        var aura = configuredAura("SPOOF");
        aura.targetCPS.setValue(1);
        int attacks = 0;
        for (int tick = 0; tick < 40; tick++) {
            clientTick();
            attacks += (int) packets().stream().filter(CombatFoundationIntegrationTest::attackPacket).count();
        }
        assertTrue("SPOOF must follow the single target CPS while unblocked, got " + attacks,
                attacks >= 2 && attacks <= 3);
    }

    @Test
    public void packetStateDistinguishesOwnForeignAndMixedInteractionsUntilMovement() {
        var state = Myau.packets().playerState;
        var sword = new ItemStack(Items.diamond_sword);
        var block = new C08PacketPlayerBlockPlacement(sword);
        state.sendOwned(this, block, minecraft.thePlayer.sendQueue::addToSendQueue);
        assertTrue(state.placing);
        assertFalse(state.conflictsWith(this));
        assertTrue(state.conflictsWith(new Object()));
        minecraft.thePlayer.sendQueue.addToSendQueue(new C08PacketPlayerBlockPlacement(sword));
        assertTrue(state.conflictsWith(this));
        state.sendOwned(this, new C08PacketPlayerBlockPlacement(sword),
                minecraft.thePlayer.sendQueue::addToSendQueue);
        assertTrue("An owned send cannot erase an earlier foreign intent", state.conflictsWith(this));
        minecraft.thePlayer.sendQueue.addToSendQueue(new net.minecraft.network.play.client.C03PacketPlayer());
        assertFalse(state.conflictsWith(this));
        var release = new C07PacketPlayerDigging(C07PacketPlayerDigging.Action.RELEASE_USE_ITEM,
                net.minecraft.util.BlockPos.ORIGIN, net.minecraft.util.EnumFacing.DOWN);
        state.sendOwned(this, release, minecraft.thePlayer.sendQueue::addToSendQueue);
        assertFalse(state.conflictsWith(this));
        assertTrue(state.digging);
        Myau.resetSession();
        assertFalse(state.conflictsWith(this));
    }

    @Test
    public void packetOwnershipNeverLeaksToNestedSendsOrAfterExceptions() {
        var state = Myau.packets().playerState;
        var block = new C08PacketPlayerBlockPlacement(new ItemStack(Items.diamond_sword));
        state.sendOwned(this, block, packet -> {
            minecraft.thePlayer.sendQueue.addToSendQueue(
                    new C08PacketPlayerBlockPlacement(new ItemStack(Items.iron_sword)));
            minecraft.thePlayer.sendQueue.addToSendQueue(packet);
        });
        assertTrue("Unrelated nested sends retain their own attribution", state.conflictsWith(this));
        minecraft.thePlayer.sendQueue.addToSendQueue(new net.minecraft.network.play.client.C03PacketPlayer());
        try {
            state.sendOwned(this, block, packet -> { throw new IllegalStateException("sender failed"); });
            fail("expected sender failure");
        } catch (IllegalStateException expected) {
            assertEquals("sender failed", expected.getMessage());
        }
        minecraft.thePlayer.sendQueue.addToSendQueue(block);
        assertTrue("The same packet later sent outside its scope is unowned", state.conflictsWith(this));
    }

    @Test
    public void openingScreenReleasesEarlySlotReservationsBeforeAnySwapMarker() {
        Object foreign = new Object();
        for (String mode : List.of("SWAP", "INTERACT")) {
            configuredAura(mode);
            clientTick();
            assertFalse(mode + " reserves the slot before the next phase",
                    Myau.hotbar().select(foreign, 0, true));
            minecraft.currentScreen = new net.minecraft.client.gui.GuiScreen() {};
            Myau.tick(true);
            assertTrue(mode + " releases its reservation while a screen owns input",
                    Myau.hotbar().select(foreign, 0, true));
            Myau.hotbar().releaseOwner(foreign);
            minecraft.currentScreen = null;
            Myau.modules().getModule(myau.module.modules.combat.Aura.class).setEnabled(false);
            Myau.resetSession();
            packets();
        }
    }

    @Test
    public void playerReplacementBeforeCombatActionsCannotReuseOldRotation() {
        configuredAura("NONE").rotations.parseString("SILENT");
        var original = minecraft.thePlayer;
        var replacement = new EntityPlayerSP(
                minecraft, minecraft.theWorld, original.sendQueue, new StatFileWriter());
        replacement.movementInput = new MovementInput();
        replacement.setPosition(0, 0, 0);
        replacement.inventory.mainInventory[0] = new ItemStack(Items.diamond_sword);
        EventManager.register(new Object() {
            @EventTarget(myau.event.types.Priority.HIGHEST)
            public void replace(myau.events.PlayerActionEvent ignored) {
                minecraft.thePlayer = replacement;
            }
        });
        Myau.tick(true);
        original.onUpdate();
        assertFalse(packets().stream().anyMatch(packet -> attackPacket(packet)
                || packet instanceof net.minecraft.network.play.client.C0APacketAnimation));
        assertFalse(Myau.rotationState().active());
        minecraft.thePlayer = original;
    }

    @Test
    public void auraAttackRangeUsesActualTargetHitbox() {
        var aura = configuredAura("NONE");
        aura.attackRange.setValue(3F);
        aura.swingRange.setValue(3.5F);
        target.setPosition(0, 0, 3.35);
        Myau.tick(true);
        minecraft.thePlayer.onUpdate();
        Myau.tick(false);
        assertFalse("The collision border must not extend attack range", packets().stream().anyMatch(CombatFoundationIntegrationTest::attackPacket));

        target.setPosition(0, 0, 3.25);
        for (int i = 0; i < 5; i++) {
            minecraft.thePlayer.onGround = true;
            minecraft.thePlayer.fallDistance = 0;
            Myau.tick(true);
            minecraft.thePlayer.onUpdate();
            Myau.tick(false);
        }
        assertTrue("A target inside attack range remains attackable", packets().stream().anyMatch(CombatFoundationIntegrationTest::attackPacket));
    }

    @Test
    public void reportedSilentAuraSettingsSwingAndAttackBeforeMovement() throws Exception {
        var aura = configuredAura("NONE");
        publishTabPlayer(target);
        aura.mode.parseString("SINGLE");
        aura.sort.parseString("DISTANCE");
        aura.swingRange.setValue(3.5F);
        aura.attackRange.setValue(3.0F);
        aura.fov.setValue(360);
        aura.targetCPS.setValue(10);
        aura.switchDelay.setValue(150);
        aura.rotations.parseString("SILENT");
        aura.movementCorrectionOption.setValue(true);
        aura.smoothing.setValue(0);
        aura.angleStep.setValue(90);
        minecraft.thePlayer.rotationYaw = 0;
        minecraft.thePlayer.rotationPitch = 0;
        Myau.tick(true);
        minecraft.thePlayer.onUpdate();
        Myau.tick(false);
        var sent = packets();
        int swing = -1, attack = -1, movement = -1;
        for (int index = 0; index < sent.size(); index++) {
            Object packet = sent.get(index);
            if (packet instanceof net.minecraft.network.play.client.C0APacketAnimation && swing < 0)
                swing = index;
            if (attackPacket(packet) && attack < 0)
                attack = index;
            if (packet instanceof net.minecraft.network.play.client.C03PacketPlayer && movement < 0)
                movement = index;
        }
        assertTrue("Aura swing and attack must run before the current movement packet: " + sent,
                swing >= 0 && attack > swing && movement > attack);
        assertFalse("NONE autoblock must not emit placement",
                sent.stream().anyMatch(C08PacketPlayerBlockPlacement.class ::isInstance));
        assertEquals(
                "Silent packet angles must not replace the camera", 0, minecraft.thePlayer.rotationYaw, 0);
        assertEquals(0, minecraft.thePlayer.rotationPitch, 0);
        assertFalse("The completed update must not retain a movement lease", Myau.rotationState().active());
    }

    @Test
    public void removedAutoblockSettingsAreNotRegisteredAndLegacyModesLoadSafely() {
        var aura = Myau.modules().getModule(myau.module.modules.combat.Aura.class);
        assertFalse(Myau.properties().propertiesFor(aura).stream().anyMatch(
                property -> property.getName().startsWith("expo")));
        for (String removed : List.of("LEGIT", "LAG_LEGIT", "LAG", "LAG_NEW")) {
            assertTrue(aura.autoBlock.parseString(removed));
            assertEquals("NONE", aura.autoBlock.getModeString());
        }
        assertTrue("LEGIT camera rotation remains independent", aura.rotations.parseString("LEGIT"));
        assertEquals("LEGIT", aura.rotations.getModeString());
    }

    @Test
    public void realPlayerPhysicsUsesFreshMovementOwnerForModesYawChangesAndRelease() {
        Object owner = new Object();
        boolean[] rotate = {false}, silent = {false};
        float[] yaw = {90};
        List<Boolean> inputOwners = new ArrayList<>();
        List<Float> inputCameraYaws = new ArrayList<>();
        minecraft.thePlayer.movementInput =
                new net.minecraft.util.MovementInputFromOptions(minecraft.gameSettings);
        KeyBinding.setKeyBindState(minecraft.gameSettings.keyBindForward.getKeyCode(), true);
        EventManager.register(new Object() {
            @EventTarget
            public void update(UpdateEvent event) {
                if (event.getType() == EventType.PRE && rotate[0]) {
                    event.requestRotation(owner, yaw[0], 0, 5);
                    event.requestMovementYaw(owner, yaw[0]);
                }
            }
            @EventTarget
            public void input(myau.events.MoveInputEvent event) {
                inputOwners.add(Myau.rotationState().ownsRotation(owner));
                inputCameraYaws.add(minecraft.thePlayer.rotationYaw);
                if (silent[0] && Myau.rotationState().ownsRotation(owner))
                    MoveUtil.fixStrafe(Myau.rotationState().serverYaw());
            }
        });
        for (String mode : List.of("NONE", "SILENT", "STRICT", "CHANGED", "RELEASED")) {
            rotate[0] = !mode.equals("NONE") && !mode.equals("RELEASED");
            silent[0] = mode.equals("SILENT");
            yaw[0] = mode.equals("CHANGED") ? 180 : 90;
            minecraft.thePlayer.setPosition(8, 64, 8);
            minecraft.thePlayer.motionX = minecraft.thePlayer.motionY = minecraft.thePlayer.motionZ = 0;
            minecraft.thePlayer.rotationYaw = minecraft.thePlayer.rotationPitch = 0;
            Myau.tick(true);
            minecraft.thePlayer.onUpdate();
            Myau.tick(false);
            assertEquals("One input refresh per update", 1, inputOwners.size());
            assertEquals(
                    "Current PRE owner must already be available at input", rotate[0], inputOwners.remove(0));
            assertEquals("Camera stays physical during input", 0, inputCameraYaws.remove(0), 0);
            if (mode.equals("STRICT")) {
                assertTrue("STRICT uses the current 90-degree yaw immediately",
                        minecraft.thePlayer.motionX < -0.001);
                assertEquals(0, minecraft.thePlayer.motionZ, 0.00001);
            } else if (mode.equals("CHANGED")) {
                assertTrue("A changed owner angle applies in this physics update",
                        minecraft.thePlayer.motionZ < -0.001);
                assertEquals(0, minecraft.thePlayer.motionX, 0.00001);
            } else {
                assertTrue(
                        mode + " preserves physical forward direction", minecraft.thePlayer.motionZ > 0.001);
                assertEquals(0, minecraft.thePlayer.motionX, 0.00001);
            }
            assertFalse("No stale lease survives the completed update", Myau.rotationState().active());
        }
    }

    @Test
    public void realSprintJumpUsesTheCurrentStrictMovementYaw() {
        Object owner = new Object();
        minecraft.thePlayer.setPosition(8, 64, 8);
        minecraft.thePlayer.movementInput =
                new net.minecraft.util.MovementInputFromOptions(minecraft.gameSettings);
        minecraft.thePlayer.onGround = true;
        KeyBinding.setKeyBindState(minecraft.gameSettings.keyBindForward.getKeyCode(), true);
        KeyBinding.setKeyBindState(minecraft.gameSettings.keyBindSprint.getKeyCode(), true);
        KeyBinding.setKeyBindState(minecraft.gameSettings.keyBindJump.getKeyCode(), true);
        EventManager.register(new Object() {
            @EventTarget
            public void update(UpdateEvent event) {
                if (event.getType() == EventType.PRE) {
                    event.requestRotation(owner, 90, 0, 5);
                    event.requestMovementYaw(owner, 90);
                }
            }
        });
        Myau.tick(true);
        minecraft.thePlayer.onUpdate();
        Myau.tick(false);
        assertTrue("Sprint-jump impulse uses current silent yaw", minecraft.thePlayer.motionX < -0.15);
        assertEquals(0, minecraft.thePlayer.motionZ, 0.005);
        assertTrue(minecraft.thePlayer.motionY > 0.2);
        assertEquals(0, minecraft.thePlayer.rotationYaw, 0);
        assertFalse(Myau.rotationState().active());
    }

    @Test
    public void bufferedModesFlushAtTheirOriginalPhaseAndKeepAttacksBeforeMovement() {
        List<Object> beforePost = new ArrayList<>(), duringPost = new ArrayList<>();
        EventManager.register(new Object() {
            @EventTarget(myau.event.types.Priority.HIGHEST)
            public void before(UpdateEvent event) {
                if (event.getType() == EventType.POST)
                    beforePost.addAll(packets());
            }
            @EventTarget(myau.event.types.Priority.LOWEST)
            public void after(UpdateEvent event) {
                if (event.getType() == EventType.POST)
                    duringPost.addAll(packets());
            }
        });
        for (String mode : List.of("HYPIXEL", "BLINK", "INTERACT")) {
            var aura = configuredAura(mode);
            packets();
            beforePost.clear();
            duringPost.clear();
            clientTick();
            if (mode.equals("HYPIXEL")) {
                assertTrue("HYPIXEL releases its transaction before C03/POST",
                        beforePost.stream().anyMatch(CombatFoundationIntegrationTest::attackPacket));
                assertTrue(beforePost.stream().anyMatch(C08PacketPlayerBlockPlacement.class ::isInstance));
            } else {
                assertFalse(mode + " intentionally waits for POST to flush",
                        beforePost.stream().anyMatch(CombatFoundationIntegrationTest::attackPacket));
                int attack = -1, movement = -1;
                for (int index = 0; index < duringPost.size(); index++) {
                    Object packet = duringPost.get(index);
                    if (attack < 0 && attackPacket(packet))
                        attack = index;
                    if (movement < 0 && packet instanceof net.minecraft.network.play.client.C03PacketPlayer)
                        movement = index;
                }
                assertTrue(
                        mode + " releases its ordered PRE attack then C03", attack >= 0 && movement > attack);
            }
            aura.setEnabled(false);
            Myau.resetSession();
            packets();
        }
    }
}
