package myau.module.modules.player;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import myau.CombatFoundationIntegrationTest;
import myau.Myau;
import myau.event.EventManager;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.PacketEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C0BPacketEntityAction;
import net.minecraft.network.play.client.C0DPacketCloseWindow;
import net.minecraft.network.play.client.C0EPacketClickWindow;
import net.minecraft.util.MovementInputFromOptions;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

public class InventoryMoveIntegrationTest {
    private CombatFoundationIntegrationTest fixture;
    private Minecraft mc;
    private final List<Object> sent = new ArrayList<>();

    @BeforeClass public static void createMinecraft() throws Exception {
        CombatFoundationIntegrationTest.createMinecraft();
    }

    @Before public void setup() throws Exception {
        fixture = new CombatFoundationIntegrationTest();
        fixture.setup();
        mc = Minecraft.getMinecraft();
        EventManager.register(this);
    }

    @After public void cleanup() {
        mc.currentScreen = null;
        fixture.cleanup();
    }

    @EventTarget public void packet(PacketEvent event) {
        if (event.getType() == EventType.SEND) sent.add(event.getPacket());
    }

    @Test public void defaultsExposeAllMovementKindsAndHideTheChildWithSprint() {
        InventoryMove module = Myau.modules().getModule(InventoryMove.class);
        assertNotNull(module);
        assertFalse(module.isEnabled());
        assertTrue(module.allowJump.getValue());
        assertTrue(module.allowSprint.getValue());
        assertTrue(module.allowSneak.getValue());
        assertFalse(module.cancelOnAction.getValue());
        assertTrue(module.cancelOnAction.isVisible());
        module.allowSprint.setValue(false);
        assertFalse(module.cancelOnAction.isVisible());
    }

    @Test public void openScreensKeepHeldMovementKeysAndOptionsGateJumpAndSneak() {
        Set<Integer> down = new HashSet<>();
        InventoryMove module = new InventoryMove(down::contains);
        EventManager.register(module);
        module.setEnabled(true);
        module.start();
        mc.currentScreen = new GuiScreen() {};
        Myau.tick(true);

        down.add(mc.gameSettings.keyBindForward.getKeyCode());
        down.add(mc.gameSettings.keyBindJump.getKeyCode());
        down.add(mc.gameSettings.keyBindSneak.getKeyCode());
        Myau.tick(true);
        assertTrue(mc.gameSettings.keyBindForward.isKeyDown());
        assertTrue(mc.gameSettings.keyBindJump.isKeyDown());
        assertTrue(mc.gameSettings.keyBindSneak.isKeyDown());
        assertTrue(Myau.inputs().ownedBy(module, mc.gameSettings.keyBindForward));

        module.allowJump.setValue(false);
        module.allowSneak.setValue(false);
        Myau.tick(true);
        assertTrue(mc.gameSettings.keyBindForward.isKeyDown());
        assertFalse(mc.gameSettings.keyBindJump.isKeyDown());
        assertFalse(mc.gameSettings.keyBindSneak.isKeyDown());

        mc.currentScreen = null;
        Myau.tick(true);
        assertFalse(mc.gameSettings.keyBindForward.isKeyDown());
        assertFalse(Myau.inputs().ownedBy(module, mc.gameSettings.keyBindForward));
        module.setEnabled(false);
    }

    @Test public void movementStartedBeforeOpeningTheScreenIsNotInterrupted() {
        Set<Integer> down = new HashSet<>();
        InventoryMove module = new InventoryMove(down::contains);
        EventManager.register(module);
        module.allowJump.setValue(false);
        module.allowSprint.setValue(false);
        module.allowSneak.setValue(false);
        module.setEnabled(true);
        module.start();

        down.add(mc.gameSettings.keyBindForward.getKeyCode());
        down.add(mc.gameSettings.keyBindJump.getKeyCode());
        down.add(mc.gameSettings.keyBindSneak.getKeyCode());
        down.add(mc.gameSettings.keyBindSprint.getKeyCode());
        mc.thePlayer.setSprinting(true);
        Myau.tick(true);
        mc.currentScreen = new GuiScreen() {};

        Myau.tick(true);
        assertTrue("walking continues", mc.gameSettings.keyBindForward.isKeyDown());
        assertTrue("an ongoing jump is not cut off", mc.gameSettings.keyBindJump.isKeyDown());
        assertTrue("ongoing sneaking is not cut off", mc.gameSettings.keyBindSneak.isKeyDown());
        assertTrue("a held sprint key keeps working", mc.gameSettings.keyBindSprint.isKeyDown());
        assertTrue("an active sprint is not cancelled", mc.thePlayer.isSprinting());

        down.remove(mc.gameSettings.keyBindJump.getKeyCode());
        down.remove(mc.gameSettings.keyBindSneak.getKeyCode());
        down.remove(mc.gameSettings.keyBindSprint.getKeyCode());
        mc.thePlayer.setSprinting(false);
        Myau.tick(true);
        assertFalse(mc.gameSettings.keyBindJump.isKeyDown());
        assertFalse(mc.gameSettings.keyBindSneak.isKeyDown());
        assertFalse(mc.gameSettings.keyBindSprint.isKeyDown());
        assertFalse(mc.thePlayer.isSprinting());

        down.add(mc.gameSettings.keyBindJump.getKeyCode());
        down.add(mc.gameSettings.keyBindSneak.getKeyCode());
        down.add(mc.gameSettings.keyBindSprint.getKeyCode());
        Myau.tick(true);
        assertTrue("walking still works", mc.gameSettings.keyBindForward.isKeyDown());
        assertFalse("new jump input stays gated", mc.gameSettings.keyBindJump.isKeyDown());
        assertFalse("new sneak input stays gated", mc.gameSettings.keyBindSneak.isKeyDown());
        assertFalse("new sprint input stays gated", mc.gameSettings.keyBindSprint.isKeyDown());
        module.setEnabled(false);
    }

    @Test public void textScreensAndForeignOwnersAreLeftToVanillaInput() {
        Set<Integer> down = new HashSet<>();
        InventoryMove module = new InventoryMove(down::contains);
        EventManager.register(module);
        module.setEnabled(true);
        module.start();
        mc.currentScreen = new GuiScreen() {
            @Override public boolean myauCapturesTextInput() { return true; }
        };
        down.add(mc.gameSettings.keyBindForward.getKeyCode());
        Myau.tick(true);
        assertFalse(mc.gameSettings.keyBindForward.isKeyDown());

        mc.currentScreen = new GuiScreen() {};
        Object owner = new Object();
        assertTrue(Myau.inputs().request(owner, mc.gameSettings.keyBindForward, false));
        Myau.tick(true);
        assertTrue(Myau.inputs().ownedBy(owner, mc.gameSettings.keyBindForward));
        assertFalse(Myau.inputs().ownedBy(module, mc.gameSettings.keyBindForward));
        assertFalse(mc.gameSettings.keyBindForward.isKeyDown());

        Myau.inputs().releaseOwner(owner);
        Myau.tick(true);
        assertTrue(Myau.inputs().ownedBy(module, mc.gameSettings.keyBindForward));
        assertTrue(mc.gameSettings.keyBindForward.isKeyDown());
        module.setEnabled(false);
    }

    @Test public void cancelOnActionSendsTheSprintStopBeforeTheQueuedContainerClick() {
        InventoryMove module = Myau.modules().getModule(InventoryMove.class);
        module.cancelOnAction.setValue(true);
        module.setEnabled(true);
        InventoryBasic chest = new InventoryBasic("Test", true, 9);
        chest.setInventorySlotContents(0, new ItemStack(Blocks.stone, 2));
        GuiChest screen = new GuiChest(mc.thePlayer.inventory, chest);
        screen.setWorldAndResolution(mc, 320, 240);
        mc.currentScreen = screen;
        mc.thePlayer.movementInput = new MovementInputFromOptions(mc.gameSettings);
        mc.gameSettings.keyBindForward.myauSetPressed(true);
        mc.thePlayer.onGround = true;
        mc.thePlayer.setSprinting(true);
        Myau.tick(true);
        update();

        sent.clear();
        Slot slot = screen.inventorySlots.getSlot(0);
        assertTrue(Myau.deferContainerAction(screen, slot, 0, 0, 0));
        assertFalse("sprint must stop with the action", mc.thePlayer.isSprinting());
        assertFalse("the physical sprint key is suppressed until the replay",
                mc.gameSettings.keyBindSprint.isKeyDown());
        assertFalse("the container action is queued, not sent",
                sent.stream().anyMatch(C0EPacketClickWindow.class::isInstance));

        update();
        Myau.tick(true);
        update();

        int stop = indexOfAction(C0BPacketEntityAction.Action.STOP_SPRINTING);
        int click = indexOfType(C0EPacketClickWindow.class);
        int start = indexOfAction(C0BPacketEntityAction.Action.START_SPRINTING);
        assertTrue("sprint stop was sent", stop >= 0);
        assertTrue("the queued container action was replayed", click >= 0);
        assertTrue("the sprint stop precedes the container action", stop < click);
        assertTrue("sprint is restored after the action", start > click);
        assertTrue(mc.thePlayer.isSprinting());
    }

    @Test public void cancelOnActionOutranksForcedSprint() {
        var sprint = Myau.modules().getModule(myau.module.modules.movement.Sprint.class);
        sprint.omnidirectional.setValue(true);
        sprint.alwaysSprint.setValue(true);
        Myau.settings().allowModulesOnOverlays.setValue(true);
        sprint.setEnabled(true);
        InventoryMove module = Myau.modules().getModule(InventoryMove.class);
        module.cancelOnAction.setValue(true);
        module.setEnabled(true);
        InventoryBasic chest = new InventoryBasic("Test", true, 9);
        GuiChest screen = new GuiChest(mc.thePlayer.inventory, chest);
        screen.setWorldAndResolution(mc, 320, 240);
        mc.currentScreen = screen;
        mc.thePlayer.setSprinting(true);
        Myau.tick(true);
        assertTrue("Always Sprint forces the binding while modules run on overlays",
                Myau.sprint().holdingInput());

        assertTrue(Myau.deferContainerAction(screen, screen.inventorySlots.getSlot(0), 0, 0, 0));
        assertFalse("the container action stops sprint despite the forced hold",
                mc.thePlayer.isSprinting());
        assertFalse(mc.gameSettings.keyBindSprint.isKeyDown());
        assertTrue(Myau.sprint().suppressed());

        Myau.tick(true);
        assertTrue("sprint resumes once the action was replayed", mc.thePlayer.isSprinting());
        assertFalse(Myau.sprint().suppressed());
        module.setEnabled(false);
        sprint.setEnabled(false);
        Myau.settings().allowModulesOnOverlays.setValue(false);
    }

    @Test public void openingAScreenWhileSprintingDoesNotStopSprintForOneTick() {
        Set<Integer> down = new HashSet<>();
        InventoryMove module = new InventoryMove(down::contains);
        EventManager.register(module);
        module.setEnabled(true);
        module.start();

        down.add(mc.gameSettings.keyBindForward.getKeyCode());
        down.add(mc.gameSettings.keyBindSprint.getKeyCode());
        mc.thePlayer.movementInput = new MovementInputFromOptions(mc.gameSettings);
        mc.thePlayer.setSprinting(true);
        Myau.tick(true);

        // displayGuiScreen releases every binding, makes the screen current, then the player updates in the same frame.
        GuiScreen screen = new GuiScreen() {};
        KeyBinding.unPressAllKeys();
        mc.currentScreen = screen;
        Myau.screenOpened(screen);
        update();
        assertTrue("the player update after the open keeps sprint", mc.thePlayer.isSprinting());

        Myau.tick(true);
        update();
        assertTrue("sprint stays active on later ticks", mc.thePlayer.isSprinting());

        down.clear();
        module.setEnabled(false);
    }

    @Test public void cancelClosePacketDropsOnlyTheServerCloseWindow() {
        InventoryMove module = Myau.modules().getModule(InventoryMove.class);
        assertFalse(module.cancelClosePacket.getValue());
        module.setEnabled(true);
        C0DPacketCloseWindow close = new C0DPacketCloseWindow(0);
        assertFalse("the close packet is sent by default",
                EventManager.call(new PacketEvent(EventType.SEND, close)).isCancelled());

        module.cancelClosePacket.setValue(true);
        assertTrue("the close packet is cancelled",
                EventManager.call(new PacketEvent(EventType.SEND, close)).isCancelled());
        assertFalse("other packets are untouched",
                EventManager.call(new PacketEvent(EventType.SEND,
                        new C0BPacketEntityAction(mc.thePlayer, C0BPacketEntityAction.Action.START_SPRINTING)))
                        .isCancelled());

        module.setEnabled(false);
        assertFalse("a disabled module releases the close packet",
                EventManager.call(new PacketEvent(EventType.SEND, close)).isCancelled());
        module.cancelClosePacket.setValue(false);
    }

    private void update() {
        mc.thePlayer.ticksExisted++;
        mc.thePlayer.onUpdate();
    }

    private int indexOfType(Class<?> type) {
        for (int i = 0; i < sent.size(); i++) {
            if (type.isInstance(sent.get(i))) return i;
        }
        return -1;
    }

    private int indexOfAction(C0BPacketEntityAction.Action action) {
        for (int i = 0; i < sent.size(); i++) {
            if (sent.get(i) instanceof C0BPacketEntityAction packet && packet.getAction() == action) return i;
        }
        return -1;
    }
}
