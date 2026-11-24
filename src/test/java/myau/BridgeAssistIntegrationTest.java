package myau;

import static org.junit.Assert.*;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import myau.config.Config;
import myau.event.EventManager;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.LivingUpdateEvent;
import myau.events.PacketEvent;
import myau.management.PlacementManager;
import myau.module.modules.utilities.BridgeAssist;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.util.*;
import org.junit.*;

public class BridgeAssistIntegrationTest {
    private CombatFoundationIntegrationTest fixture;
    private Minecraft mc;
    private BridgeAssist bridge;
    private final List<Object> sent = new ArrayList<>();
    @BeforeClass public static void createMinecraft() throws Exception { CombatFoundationIntegrationTest.createMinecraft(); }
    @Before public void setup() throws Exception {
        fixture = new CombatFoundationIntegrationTest(); fixture.setup();
        mc = Minecraft.getMinecraft();
        mc.thePlayer.setPosition(8.5, 64, 8.5);
        mc.thePlayer.onGround = true;
        mc.thePlayer.rotationYaw = 0; mc.thePlayer.rotationPitch = 70;
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Blocks.stone, 1);
        mc.thePlayer.movementInput = new MovementInputFromOptions(mc.gameSettings);
        mc.gameSettings.keyBindSneak.myauSetPressed(false);
        bridge = Myau.modules().getModule(BridgeAssist.class);
        bridge.randomize.setValue(false);
        EventManager.register(new Object() {
            @EventTarget public void packet(PacketEvent event) {
                if (event.getType() == EventType.SEND) sent.add(event.getPacket());
            }
        });
    }
    @After public void cleanup() { fixture.cleanup(); }
    private void living() { EventManager.call(new LivingUpdateEvent()); }
    private void post() { Myau.tick(false); }

    @Test public void defaultsBoundsAndLocalCommandsMatchThePort() {
        assertFalse(bridge.isEnabled());
        assertEquals(.2F, bridge.edgeOffset.getValue(), 0);
        assertEquals(3F, bridge.unsneakDelay.getValue(), 0);
        assertEquals("ON_DEPLETION", bridge.selectBlocks.getModeString());
        assertFalse(bridge.edgeOffset.setValue(.3F));
        assertFalse(bridge.edgeOffset.setValue(Float.NaN));
        assertFalse(bridge.unsneakDelay.setValue(0F));
        List<String> messages = new ArrayList<>();
        var commands = new myau.command.CommandManager(messages::add);
        assertTrue(commands.intercept(".module BridgeAssist unsneak_delay 2.5"));
        assertEquals(2.5F, bridge.unsneakDelay.getValue(), 0);
        assertTrue(commands.intercept(".toggle BridgeAssist")); assertTrue(bridge.isEnabled());
        assertTrue(commands.intercept(".module BridgeAssist"));
        assertTrue(messages.stream().anyMatch(text -> text.contains("avoid_double_sneak")));
    }

    @Test public void realPlayerHookAppliesSneakBeforeVanillaMovementInputAndDisableCleansIt() {
        mc.gameSettings.keyBindBack.myauSetPressed(true);
        bridge.setEnabled(true);
        Myau.tick(true); mc.thePlayer.onUpdate(); Myau.tick(false);
        assertTrue(mc.thePlayer.movementInput.sneak);
        assertEquals(-.3F, mc.thePlayer.movementInput.moveForward, .00001F);
        assertTrue(Myau.inputs().ownedBy(bridge, mc.gameSettings.keyBindSneak));
        bridge.setEnabled(false);
        assertFalse(mc.gameSettings.keyBindSneak.isKeyDown());
        assertFalse(Myau.inputs().ownedBy(bridge, mc.gameSettings.keyBindSneak));
    }

    @Test public void disabledPathAndSupportedFloorKeepVanillaInput() {
        living(); assertFalse(mc.gameSettings.keyBindSneak.isKeyDown());
        bridge.setEnabled(true);
        mc.theWorld.setBlockState(new BlockPos(8, 63, 8), Blocks.stone.getDefaultState(), 2);
        living(); assertFalse(mc.gameSettings.keyBindSneak.isKeyDown());
        assertTrue(sent.isEmpty());
    }

    @Test public void foreignInputAndHotbarOwnersAreNeverOverwritten() {
        Object owner = new Object();
        assertTrue(Myau.inputs().request(owner, mc.gameSettings.keyBindSneak, false));
        assertTrue(Myau.hotbar().select(owner, 0, true));
        bridge.selectBlocks.setValue(2); bridge.setEnabled(true);
        mc.thePlayer.inventory.mainInventory[2] = new ItemStack(Blocks.wool, 12);
        living(); post();
        assertTrue(Myau.inputs().ownedBy(owner, mc.gameSettings.keyBindSneak));
        assertEquals(0, mc.thePlayer.inventory.currentItem);
        bridge.setEnabled(false);
        assertTrue(Myau.inputs().ownedBy(owner, mc.gameSettings.keyBindSneak));
        assertFalse(Myau.hotbar().select(new Object(), 2, true));
    }

    @Test public void alwaysSelectionRestoresOnlyOwnedSlotAndManualChoiceWins() {
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.apple);
        mc.thePlayer.inventory.mainInventory[2] = new ItemStack(Blocks.stone, 12);
        bridge.selectBlocks.setValue(2); bridge.setEnabled(true);
        living(); post(); assertEquals(2, mc.thePlayer.inventory.currentItem);
        bridge.setEnabled(false); assertEquals(0, mc.thePlayer.inventory.currentItem);
        bridge.setEnabled(true); living(); post();
        Myau.manualHotbarSelection();
        mc.thePlayer.inventory.currentItem = 4;
        living(); post(); assertEquals(4, mc.thePlayer.inventory.currentItem);
        bridge.setEnabled(false); assertEquals(4, mc.thePlayer.inventory.currentItem);
    }

    @Test public void rayResetYieldsSlotClaimToAutoToolAndManualSelectionDoesNotLeaveALock() {
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.apple);
        mc.thePlayer.inventory.mainInventory[2] = new ItemStack(Blocks.stone, 12);
        mc.thePlayer.inventory.mainInventory[3] = new ItemStack(Items.diamond_pickaxe);
        bridge.selectBlocks.setValue(2); bridge.setEnabled(true);
        living(); post(); assertEquals(2, mc.thePlayer.inventory.currentItem);
        Myau.placements().rayReset();
        mc.theWorld.setBlockState(new BlockPos(8, 63, 8), Blocks.stone.getDefaultState(), 2);
        mc.objectMouseOver = new MovingObjectPosition(new Vec3(8.5, 64, 8.5), EnumFacing.UP, new BlockPos(8, 63, 8));
        var tool = Myau.modules().getModule(myau.module.modules.player.AutoTool.class);
        tool.sneakOnly.setValue(false); tool.setEnabled(true);
        mc.gameSettings.keyBindAttack.myauSetPressed(true);
        Myau.tick(true); assertEquals(3, mc.thePlayer.inventory.currentItem);
        bridge.setEnabled(false); assertEquals(3, mc.thePlayer.inventory.currentItem);
        tool.setEnabled(false);
        bridge.setEnabled(true); living(); post();
        Myau.manualHotbarSelection();
        mc.thePlayer.inventory.currentItem = 4;
        Object owner = new Object();
        assertTrue("manual override releases Bridge's active claim", Myau.hotbar().select(owner, 3, true));
        bridge.setEnabled(false); assertEquals(3, mc.thePlayer.inventory.currentItem);
    }

    @Test public void releasedForeignSameSlotSelectionInvalidatesRestorationBookmark() {
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.apple);
        mc.thePlayer.inventory.mainInventory[2] = new ItemStack(Blocks.stone, 12);
        bridge.selectBlocks.setValue(2); bridge.setEnabled(true); living(); post();
        assertEquals(2, mc.thePlayer.inventory.currentItem);
        Myau.placements().rayReset();
        Object foreign = new Object();
        assertTrue(Myau.hotbar().select(foreign, 2, false));
        Myau.hotbar().releaseOwner(foreign);
        bridge.setEnabled(false);
        assertEquals("same-slot foreign intent wins over an old restoration bookmark", 2, mc.thePlayer.inventory.currentItem);
    }

    @Test public void repeatedManualSelectionsRemainProtectedUntilNewBlockInteraction() {
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.apple);
        mc.thePlayer.inventory.mainInventory[2] = new ItemStack(Blocks.stone, 12);
        bridge.selectBlocks.setValue(2); bridge.setEnabled(true); living(); post();
        Myau.manualHotbarSelection(); mc.thePlayer.inventory.currentItem = 3;
        Myau.manualHotbarSelection(); mc.thePlayer.inventory.currentItem = 4;
        living(); post(); assertEquals(4, mc.thePlayer.inventory.currentItem);
        assertFalse(Myau.placements().select(bridge, true));
        mc.thePlayer.inventory.mainInventory[4] = new ItemStack(Blocks.planks, 2);
        var capture = Myau.capturePlacement(); Myau.finishPlacement(capture);
        assertTrue(Myau.placements().select(bridge, true));
    }

    @Test public void centralCleanupReleasesBookmarkEvenWhenModuleCallbackFails() {
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.apple);
        mc.thePlayer.inventory.mainInventory[2] = new ItemStack(Blocks.stone, 12);
        var broken = new myau.module.Module("fixture-placement", false) {
            @Override public void onEnabled() { assertTrue(Myau.placements().select(this, true)); }
            @Override public void onDisabled() { throw new IllegalStateException("fixture cleanup failure"); }
        };
        broken.start(); broken.setEnabled(true);
        assertEquals(2, mc.thePlayer.inventory.currentItem);
        Myau.placements().rayReset();
        assertThrows(IllegalStateException.class, () -> broken.setEnabled(false));
        assertEquals("central finally cleanup restores the still-owned bookmark", 0, mc.thePlayer.inventory.currentItem);
    }

    @Test public void actualRightClickDepletionSelectsMatchingTypeOverHigherRank() {
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Blocks.torch, 1);
        mc.thePlayer.inventory.mainInventory[1] = new ItemStack(Blocks.stone, 12);
        mc.thePlayer.inventory.mainInventory[2] = new ItemStack(Blocks.torch, 12);
        bridge.setEnabled(true); living();
        mc.theWorld.setBlockState(new BlockPos(8, 63, 8), Blocks.stone.getDefaultState(), 2);
        mc.objectMouseOver = new MovingObjectPosition(new Vec3(9, 63.5, 8.5), EnumFacing.EAST, new BlockPos(8, 63, 8));
        // Exercise Minecraft's capture/finally boundary without requiring renderer/audio resources.
        mc.playerController = new PlayerControllerMP(mc, mc.thePlayer.sendQueue) {
            @Override public boolean onPlayerRightClick(net.minecraft.client.entity.EntityPlayerSP player,
                    net.minecraft.client.multiplayer.WorldClient world, ItemStack stack, BlockPos pos, EnumFacing side, Vec3 hit) {
                stack.stackSize--; return true;
            }
        };
        mc.myauClick(false);
        assertNull(mc.thePlayer.inventory.mainInventory[0]);
        post(); assertEquals(2, mc.thePlayer.inventory.currentItem);
        assertEquals(1, sent.stream().filter(net.minecraft.network.play.client.C0APacketAnimation.class::isInstance).count());
    }

    @Test public void placementFilterCancelsActualRightClickBeforeUsePackets() {
        bridge.avoidDoubleSneak.setValue(true); bridge.setEnabled(true);
        mc.gameSettings.keyBindForward.myauSetPressed(true);
        mc.thePlayer.rotationYaw = 45; living();
        mc.objectMouseOver = new MovingObjectPosition(new Vec3(9, 63.5, 8.5), EnumFacing.EAST, new BlockPos(8, 63, 8));
        mc.myauClick(false);
        assertTrue(sent.isEmpty());
        mc.thePlayer.rotationYaw = 0;
        mc.myauClick(false);
        assertEquals(1, sent.stream().filter(C08PacketPlayerBlockPlacement.class::isInstance).count());
    }

    @Test public void exceptionalUseStillFinishesCaptureAndAllowsLaterCaptures() {
        bridge.setEnabled(true); living();
        mc.theWorld.setBlockState(new BlockPos(8, 63, 8), Blocks.stone.getDefaultState(), 2);
        mc.objectMouseOver = new MovingObjectPosition(new Vec3(9, 63.5, 8.5), EnumFacing.EAST, new BlockPos(8, 63, 8));
        mc.playerController = new PlayerControllerMP(mc, mc.thePlayer.sendQueue) {
            @Override public boolean onPlayerRightClick(net.minecraft.client.entity.EntityPlayerSP player,
                    net.minecraft.client.multiplayer.WorldClient world, ItemStack stack, BlockPos pos, EnumFacing side, Vec3 hit) {
                stack.stackSize = 0; throw new IllegalStateException("fixture failure");
            }
        };
        assertThrows(IllegalStateException.class, () -> mc.myauClick(false));
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Blocks.stone, 3);
        var next = Myau.capturePlacement(); assertNotNull(next); Myau.finishPlacement(next);
    }

    @Test public void emptyClickDoesNotRefillAndRayResetExpiresDepletionPreference() {
        bridge.setEnabled(true); living();
        mc.objectMouseOver = new MovingObjectPosition(MovingObjectPosition.MovingObjectType.MISS,
                new Vec3(0, 0, 0), EnumFacing.UP, BlockPos.ORIGIN);
        mc.thePlayer.inventory.mainInventory[1] = new ItemStack(Blocks.stone, 12);
        mc.myauClick(false); post(); assertEquals(0, mc.thePlayer.inventory.currentItem);
        assertEquals(1, sent.stream().filter(C08PacketPlayerBlockPlacement.class::isInstance).count());
        var capture = Myau.capturePlacement(); mc.thePlayer.inventory.mainInventory[0] = null;
        Myau.finishPlacement(capture);
        Myau.placements().rayReset();
        assertFalse(Myau.placements().select(bridge, false));
    }

    @Test public void nestedCaptureAndStaleSessionCannotDoubleCountOrSelect() {
        bridge.setEnabled(true); living();
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Blocks.stone, 2);
        mc.thePlayer.inventory.mainInventory[2] = new ItemStack(Blocks.stone, 12);
        var outer = Myau.capturePlacement(); assertNull(Myau.capturePlacement());
        mc.thePlayer.getHeldItem().stackSize = 1;
        Myau.finishPlacement(null); Myau.finishPlacement(outer); Myau.finishPlacement(outer);
        assertFalse(Myau.placements().select(bridge, false));
        var stale = Myau.capturePlacement();
        Myau.resetSession(); mc.thePlayer.inventory.mainInventory[0] = null;
        Myau.finishPlacement(stale);
        assertFalse(Myau.placements().select(bridge, false));
    }

    @Test public void focusSettingsAndWorldTeardownClearOwnedStateWithoutChangingPreference() {
        bridge.setEnabled(true); living(); assertTrue(mc.gameSettings.keyBindSneak.isKeyDown());
        bridge.unsneakDelay.setValue(2F); assertFalse(mc.gameSettings.keyBindSneak.isKeyDown());
        living(); mc.currentScreen = new net.minecraft.client.gui.GuiScreen() {};
        Myau.tick(true); assertFalse(mc.gameSettings.keyBindSneak.isKeyDown());
        mc.currentScreen = null; living(); assertTrue(mc.gameSettings.keyBindSneak.isKeyDown());
        Myau.worldChanging(); assertFalse(mc.gameSettings.keyBindSneak.isKeyDown());
        assertTrue(bridge.isEnabled());
        mc.thePlayer = null; bridge.onTick(new myau.events.TickEvent(EventType.PRE));
    }

    @Test public void rankingKeepsFirstTieAndStartsAfterDepletedSlot() {
        int[] ids = {1, 0, 3, 50, 0, 0, 0, 0, 0};
        assertEquals(0, PlacementManager.choose(ids, 0, 0, false));
        assertEquals(2, PlacementManager.choose(ids, 0, 0, true));
        assertEquals(3, PlacementManager.choose(ids, 0, 50, true));
    }

    @Test public void profilesAndIndependentBindsPreserveNewSettings() throws Exception {
        bridge.edgeOffset.setValue(.15F); bridge.setKey(19); Config.save("bridge-test"); Config.savePersistent();
        bridge.edgeOffset.setValue(.25F); bridge.setKey(20); Config.load("bridge-test");
        assertEquals(.15F, bridge.edgeOffset.getValue(), 0); assertEquals(20, bridge.getKey());
        var field = CombatFoundationIntegrationTest.class.getDeclaredField("configDirectory"); field.setAccessible(true);
        var folder = (java.nio.file.Path) field.get(fixture);
        assertTrue(Files.readString(folder.resolve("keybinds.json")).contains("Bridge Assist"));
        assertFalse(Files.readString(folder.resolve("bridge-test.json")).contains("keybind"));
    }
}
