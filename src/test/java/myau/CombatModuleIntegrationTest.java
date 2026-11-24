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
        aura.autoBlockTargetCPS.setValue(1);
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
