package myau;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import myau.event.EventManager;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.PacketEvent;
import myau.management.ClickActionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C0APacketAnimation;
import net.minecraft.util.MovingObjectPosition;
import org.junit.*;

public class ClickActionIntegrationTest {
    private CombatFoundationIntegrationTest fixture;
    private Minecraft mc;
    private ClickActionManager clicks;
    private final Set<Integer> physical = new HashSet<>();
    private final List<Object> sent = new ArrayList<>();

    @BeforeClass public static void createMinecraft() throws Exception {
        CombatFoundationIntegrationTest.createMinecraft();
    }

    @Before public void setup() throws Exception {
        fixture = new CombatFoundationIntegrationTest();
        fixture.setup();
        mc = Minecraft.getMinecraft();
        clicks = new ClickActionManager(physical::contains);
        mc.objectMouseOver = new MovingObjectPosition(mc.theWorld.getEntityByID(73));
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.diamond_sword);
        physical.add(mc.gameSettings.keyBindAttack.getKeyCode());
        physical.add(mc.gameSettings.keyBindUseItem.getKeyCode());
        EventManager.register(new Object() {
            @EventTarget public void packet(PacketEvent event) {
                if (event.getType() == EventType.SEND) sent.add(event.getPacket());
            }
        });
    }

    @After public void cleanup() {
        clicks.reset();
        fixture.cleanup();
    }

    @Test public void preservesClickEdgesAndRunsNormalClicksBeforeMovementUnderOwner() {
        assertTrue(clicks.acquire(this, true));
        assertTrue(clicks.emit(this, true, true));
        assertTrue(clicks.emit(this, true, false));
        assertTrue(clicks.emit(this, true, true));
        assertTrue(sent.isEmpty());
        clicks.drain();
        mc.thePlayer.onUpdateWalkingPlayer();
        assertEquals(2, sent.stream().filter(C02PacketUseEntity.class::isInstance).count());
        assertEquals(2, sent.stream().filter(C0APacketAnimation.class::isInstance).count());
        assertTrue(Myau.combatActions().ownsAttack(this));
        assertTrue(index(C02PacketUseEntity.class) < index(C03PacketPlayer.class));
    }

    @Test public void rejectsOtherOwnersWithoutPartialSwingAndKeepsChannelsIndependent() {
        Object other = new Object();
        assertTrue(clicks.acquire(this, true));
        assertFalse(clicks.acquire(other, true));
        assertTrue(clicks.acquire(other, false));
        assertTrue(Myau.combatActions().claimAttack(other));
        clicks.emit(this, true, true);
        clicks.drain();
        assertTrue(sent.isEmpty());
        clicks.release(this, true);
        assertFalse(clicks.ownedBy(this, true));
        assertTrue(clicks.ownedBy(other, false));
    }

    @Test public void rightClickUsesNormalControllerAndSharedUseOwner() {
        assertTrue(clicks.acquire(this, false));
        clicks.emit(this, false, true);
        mc.objectMouseOver = new MovingObjectPosition(MovingObjectPosition.MovingObjectType.MISS, new net.minecraft.util.Vec3(0, 0, 0), net.minecraft.util.EnumFacing.UP, net.minecraft.util.BlockPos.ORIGIN);
        clicks.drain();
        assertTrue(sent.stream().anyMatch(C08PacketPlayerBlockPlacement.class::isInstance));
        assertTrue(Myau.combatActions().ownsUse(this));
        assertTrue(mc.thePlayer.isUsingItem());
    }

    @Test public void physicalReleaseAndReplacedSessionDiscardPendingClicks() {
        assertTrue(clicks.acquire(this, true));
        clicks.emit(this, true, true);
        physical.clear();
        clicks.drain();
        assertTrue(sent.isEmpty());
        assertFalse(clicks.ownedBy(this, true));
        physical.add(mc.gameSettings.keyBindAttack.getKeyCode());
        assertTrue(clicks.acquire(this, true));
        clicks.emit(this, true, true);
        mc.thePlayer.isDead = true;
        clicks.drain();
        assertTrue(sent.isEmpty());
    }

    @Test public void inputClaimAndSubsequentManualStateSurviveCleanup() {
        Object other = new Object();
        assertTrue(Myau.inputs().request(other, mc.gameSettings.keyBindAttack, true));
        assertFalse(clicks.acquire(this, true));
        Myau.inputs().releaseOwner(other);
        assertTrue(clicks.acquire(this, true));
        mc.gameSettings.keyBindAttack.myauSetPressed(true);
        clicks.releaseOwner(this);
        assertTrue(mc.gameSettings.keyBindAttack.isKeyDown());
    }

    @Test public void releaseDuringClickCallbackCannotFallBackToVanillaOrSwing() {
        assertTrue(clicks.acquire(this, true));
        clicks.emit(this, true, true);
        EventManager.register(new Object() {
            @EventTarget public void left(myau.events.LeftClickMouseEvent event) {
                clicks.releaseOwner(ClickActionIntegrationTest.this);
            }
        });
        clicks.drain();
        assertTrue(sent.isEmpty());
        assertFalse(Myau.combatActions().ownsAttack(this));
    }

    @Test public void playerReplacementDuringUseCallbackRejectsOldIntent() {
        assertTrue(clicks.acquire(this, false));
        clicks.emit(this, false, true);
        EventManager.register(new Object() {
            @EventTarget public void right(myau.events.RightClickMouseEvent event) {
                var previous = mc.thePlayer;
                mc.thePlayer = new net.minecraft.client.entity.EntityPlayerSP(mc, mc.theWorld,
                        previous.sendQueue, new net.minecraft.stats.StatFileWriter());
            }
        });
        clicks.drain();
        assertTrue(sent.isEmpty());
        assertFalse(Myau.combatActions().ownsUse(this));
    }

    @Test public void pendingUseReadsLiveHotbarAfterManualSelection() {
        assertTrue(clicks.acquire(this, false));
        clicks.emit(this, false, true);
        mc.thePlayer.inventory.mainInventory[1] = new ItemStack(Items.apple);
        mc.thePlayer.inventory.currentItem = 1;
        Myau.manualHotbarSelection();
        mc.objectMouseOver = new MovingObjectPosition(MovingObjectPosition.MovingObjectType.MISS, new net.minecraft.util.Vec3(0, 0, 0), net.minecraft.util.EnumFacing.UP, net.minecraft.util.BlockPos.ORIGIN);
        clicks.drain();
        var place = sent.stream().filter(C08PacketPlayerBlockPlacement.class::isInstance)
                .map(C08PacketPlayerBlockPlacement.class::cast).findFirst().orElseThrow();
        assertSame(Items.apple, place.getStack().getItem());
    }

    @Test public void inventorySuppressionAndQueuedButtonFollowReboundAttackBinding() throws Exception {
        int old = mc.gameSettings.keyBindAttack.getKeyCode();
        clicks = new ClickActionManager(physical::contains, () -> true);
        var container = mc.thePlayer.inventoryContainer;
        var screen = new net.minecraft.client.gui.inventory.GuiContainer(container) {
            @Override protected void drawGuiContainerBackgroundLayer(float partial, int x, int y) {}
        };
        mc.currentScreen = screen;
        mc.thePlayer.inventory.mainInventory[9] = new ItemStack(Items.apple);
        var slot = container.inventorySlots.stream().filter(s -> s.isHere(mc.thePlayer.inventory, 9)).findFirst().orElseThrow();
        var hover = net.minecraft.client.gui.inventory.GuiContainer.class.getDeclaredField("theSlot");
        hover.setAccessible(true);
        hover.set(screen, slot);
        try {
            mc.gameSettings.keyBindAttack.setKeyCode(-99);
            physical.add(-99);
            assertTrue(clicks.acquire(this, true));
            assertTrue(clicks.emitInventory(this, true, screen, slot.slotNumber));
            clicks.drain();
            var click = sent.stream().filter(net.minecraft.network.play.client.C0EPacketClickWindow.class::isInstance)
                    .map(net.minecraft.network.play.client.C0EPacketClickWindow.class::cast).findFirst().orElseThrow();
            assertEquals(1, click.getUsedButton());
            assertEquals(1, click.getMode());
        } finally {
            clicks.reset();
            mc.gameSettings.keyBindAttack.setKeyCode(old);
            net.minecraft.client.settings.KeyBinding.resetKeyBindingArrayAndHash();
        }
    }

    @Test public void scheduledAttackDuringItemUseKeepsTheLocalBlockSwing() {
        var pos = new net.minecraft.util.BlockPos(0, 64, 0);
        mc.theWorld.setBlockState(pos, net.minecraft.init.Blocks.stone.getDefaultState());
        var stack = new ItemStack(Items.diamond_sword);
        mc.thePlayer.inventory.mainInventory[0] = stack;
        mc.thePlayer.setItemInUse(stack, stack.getMaxItemUseDuration());
        mc.objectMouseOver = new MovingObjectPosition(new net.minecraft.util.Vec3(0, 64, 0),
                net.minecraft.util.EnumFacing.UP, pos);
        mc.thePlayer.isSwingInProgress = false;
        assertTrue(clicks.acquire(this, true));
        assertTrue(clicks.emit(this, true, true));
        clicks.drain();
        assertTrue("Scheduled item-use attacks must still play the local swing",
                mc.thePlayer.isSwingInProgress);
        assertSame("Item use must survive the swing", stack, mc.thePlayer.getItemInUse());
        assertTrue("Item-use swings must stay local", sent.isEmpty());
    }

    @Test public void scheduledUseDuringItemUseStaysSuppressed() {
        var stack = new ItemStack(Items.diamond_sword);
        mc.thePlayer.inventory.mainInventory[0] = stack;
        mc.thePlayer.setItemInUse(stack, stack.getMaxItemUseDuration());
        assertTrue(clicks.acquire(this, false));
        assertTrue(clicks.emit(this, false, true));
        clicks.drain();
        assertTrue("Replayed use pulses must not restart the use action", sent.isEmpty());
        assertSame(stack, mc.thePlayer.getItemInUse());
    }

    @Test public void idleSchedulerAllowsFreshManualPressButScheduledDownReplacesIt() {
        assertTrue(clicks.acquire(this, true));
        clicks.drain();
        assertFalse(clicks.suppressPhysical(true));
        if (!clicks.suppressPhysical(true)) mc.myauClick(true);
        assertEquals(1, sent.stream().filter(C02PacketUseEntity.class::isInstance).count());
        Myau.combatActions().beginTick();
        sent.clear();
        assertTrue(clicks.emit(this, true, true));
        clicks.drain();
        assertTrue(clicks.suppressPhysical(true));
        if (!clicks.suppressPhysical(true)) mc.myauClick(true);
        assertEquals(1, sent.stream().filter(C02PacketUseEntity.class::isInstance).count());
        assertTrue(clicks.acquire(this, false));
        assertTrue(clicks.suppressHeldUse());
    }

    @Test public void ownedInventoryChannelPreservesManualPickupAndCursorDrop() throws Exception {
        var container = mc.thePlayer.inventoryContainer;
        var slot = container.inventorySlots.stream().filter(s -> s.isHere(mc.thePlayer.inventory, 9)).findFirst().orElseThrow();
        class Screen extends net.minecraft.client.gui.inventory.GuiContainer {
            int clicks;
            Screen() { super(container); this.mc = ClickActionIntegrationTest.this.mc; }
            @Override protected void drawGuiContainerBackgroundLayer(float partial, int x, int y) {}
            @Override protected void handleMouseClick(net.minecraft.inventory.Slot selected, int id, int button, int mode) {
                assertEquals(slot, selected);
                clicks++;
            }
            void press() throws Exception { mouseClicked(slot.xDisplayPosition + 1, slot.yDisplayPosition + 1, 0); }
            void release() { mouseReleased(slot.xDisplayPosition + 1, slot.yDisplayPosition + 1, 0); }
        }
        Screen pickup = new Screen();
        mc.currentScreen = pickup;
        mc.thePlayer.inventory.mainInventory[9] = new ItemStack(Items.apple);
        assertTrue(Myau.clicks().acquire(this, true));
        pickup.press();
        assertEquals("ordinary pickup must pass through an owned channel", 1, pickup.clicks);
        Myau.clicks().releaseOwner(this);
        Screen drop = new Screen();
        mc.currentScreen = drop;
        mc.thePlayer.inventory.setItemStack(new ItemStack(Items.apple));
        assertTrue(Myau.clicks().acquire(this, true));
        drop.press();
        drop.release();
        assertEquals("cursor-stack drop must pass through an owned channel", 1, drop.clicks);
        mc.thePlayer.inventory.setItemStack(null);
    }

    @Test public void queuedInventoryIntentsRejectChangedScreenAndWindow() throws Exception {
        clicks = new ClickActionManager(physical::contains, () -> true);
        var container = mc.thePlayer.inventoryContainer;
        var screen = new net.minecraft.client.gui.inventory.GuiContainer(container) {
            @Override protected void drawGuiContainerBackgroundLayer(float partial, int x, int y) {}
        };
        mc.currentScreen = screen;
        assertTrue(clicks.acquire(this, true));
        assertTrue(clicks.emitInventory(this, true, screen, 0));
        mc.currentScreen = null;
        clicks.drain();
        assertTrue(sent.isEmpty());
        assertFalse(clicks.ownedBy(this, true));
    }

    @Test public void queuedClicksUseRequestingModuleOverrideRatherThanClientOrRotationOwner() {
        var owner=Myau.modules().getModule(myau.module.modules.combat.AutoClicker.class);
        var other=Myau.modules().getModule(myau.module.modules.player.Scaffold.class);
        var setting=myau.config.ClientSettings.ALLOW_MODULES_ON_OVERLAYS;
        var overrides=owner.sharedOverrides();overrides.set(setting,true);owner.setSharedOverrides(overrides);
        mc.currentScreen=new net.minecraft.client.gui.GuiScreen() {};
        assertFalse(Myau.gameplayAllowed());assertTrue(Myau.gameplayAllowed(owner));assertFalse(Myau.gameplayAllowed(other));
        assertTrue(clicks.acquire(owner,true));clicks.releaseOwner(owner);
        assertFalse(clicks.acquire(other,true));
        mc.currentScreen=null;
        assertTrue(clicks.acquire(owner,true));assertTrue(clicks.emit(owner,true,true));
        mc.inGameHasFocus=false;
        clicks.drain();
        assertEquals(1,sent.stream().filter(C02PacketUseEntity.class::isInstance).count());
        assertTrue(Myau.combatActions().ownsAttack(owner));
    }

    @Test public void liveOverrideChangesDiscardQueuedActionAndReleaseOnlyItsOwner() {
        var owner=Myau.modules().getModule(myau.module.modules.combat.AutoClicker.class);
        var other=Myau.modules().getModule(myau.module.modules.player.Scaffold.class);
        var setting=myau.config.ClientSettings.ALLOW_MODULES_ON_OVERLAYS;
        Myau.settings().allowModulesOnOverlays.setValue(true);
        assertTrue(Myau.inputs().request(other,mc.gameSettings.keyBindSneak,true));
        assertTrue(clicks.acquire(owner,true));assertTrue(clicks.emit(owner,true,true));
        mc.inGameHasFocus=false;
        var values=owner.sharedOverrides();values.set(setting,false);owner.setSharedOverrides(values);
        clicks.drain();
        assertTrue(sent.isEmpty());assertFalse(clicks.ownedBy(owner,true));
        assertTrue(Myau.inputs().ownedBy(other,mc.gameSettings.keyBindSneak));
        assertTrue(Myau.gameplayAllowed());assertFalse(Myau.gameplayAllowed(owner));
    }

    @Test public void pausedTickAndFrameDispatchRespectEachModuleOverride() throws Exception {
        class Allowed extends myau.module.Module {
            int ticks,frames;
            Allowed() {super("OverlayAllowed",true);}
            @EventTarget public void tick(myau.events.TickEvent event) {ticks++;}
            @EventTarget public void frame(myau.events.FrameEvent event) {frames++;}
        }
        class Denied extends myau.module.Module {
            int ticks,frames;
            Denied() {super("OverlayDenied",true);}
            @EventTarget public void tick(myau.events.TickEvent event) {ticks++;}
            @EventTarget public void frame(myau.events.FrameEvent event) {frames++;}
        }
        var allowed=new Allowed();
        var denied=new Denied();
        Myau.modules().register(allowed);Myau.modules().register(denied);
        allowed.start();denied.start();
        EventManager.register(allowed);EventManager.register(denied);
        var values=allowed.sharedOverrides();
        values.set(myau.config.ClientSettings.ALLOW_MODULES_ON_OVERLAYS,true);
        allowed.setSharedOverrides(values);
        assertTrue(Myau.inputs().request(denied,mc.gameSettings.keyBindSneak,true));
        var paused=Minecraft.class.getDeclaredField("isGamePaused");paused.setAccessible(true);
        boolean previous=paused.getBoolean(mc);
        paused.setBoolean(mc,true);
        try {
            Myau.tick(true);
            EventManager.call(new myau.events.FrameEvent(0,0.01,0,0));
            assertEquals(1,allowed.ticks);assertEquals(1,allowed.frames);
            assertEquals(0,denied.ticks);assertEquals(0,denied.frames);
            assertFalse(Myau.inputs().ownedBy(denied,mc.gameSettings.keyBindSneak));
            Myau.settings().allowModulesOnOverlays.setValue(true);
            values=denied.sharedOverrides();
            values.set(myau.config.ClientSettings.ALLOW_MODULES_ON_OVERLAYS,false);
            denied.setSharedOverrides(values);
            Myau.tick(false);
            EventManager.call(new myau.events.FrameEvent(0,0.01,0,0));
            assertEquals(2,allowed.ticks);assertEquals(2,allowed.frames);
            assertEquals(0,denied.ticks);assertEquals(0,denied.frames);
        } finally {
            paused.setBoolean(mc,previous);
            EventManager.unregister(allowed);EventManager.unregister(denied);
            allowed.stop();denied.stop();
        }
    }

    @Test public void dependentPolicyChangesCancelQueuedActionsButPreserveUnrelatedOwners() {
        var parent=myau.config.SharedSetting.bool("policy-parent","Parent",c->c.targetPlayers.getValue(),List.of());
        var child=myau.config.SharedSetting.bool("policy-child","Child",c->true,List.of(parent));
        class Consumer extends myau.module.Module {
            Consumer() {super("PolicyConsumer",true);useClientSettings(parent,child);}
        }
        var owner=new Consumer();Myau.modules().register(owner);owner.start();
        var other=Myau.modules().getModule(myau.module.modules.player.Scaffold.class);
        var values=owner.sharedOverrides();values.set(child,true);owner.setSharedOverrides(values);
        assertTrue(Myau.clicks().acquire(owner,true));assertTrue(Myau.clicks().emit(owner,true,true));
        assertTrue(Myau.inputs().request(other,mc.gameSettings.keyBindSneak,true));
        var output=new ArrayList<String>();
        assertTrue(new myau.command.CommandManager(output::add).intercept(".client target-players false"));
        assertFalse(child.effective(Myau.settings(),owner));assertTrue(owner.sharedOverrides().value(child));
        assertFalse(Myau.clicks().ownedBy(owner,true));
        assertTrue(Myau.inputs().ownedBy(other,mc.gameSettings.keyBindSneak));
        Myau.clicks().drain();assertTrue(sent.isEmpty());
        Myau.settings().targetPlayers.setValue(true);
        assertTrue(child.effective(Myau.settings(),owner));assertTrue(owner.isEnabled());
        assertTrue(Myau.clicks().acquire(owner,true));
        Myau.settings().uiSoundVolume.setValue(0);
        assertTrue(Myau.clicks().ownedBy(owner,true));
        values=owner.sharedOverrides();values.set(parent,false);owner.setSharedOverrides(values);
        assertFalse(Myau.clicks().ownedBy(owner,true));
        assertTrue(Myau.inputs().ownedBy(other,mc.gameSettings.keyBindSneak));
    }

    @Test public void actionHookContextRetainsTheRequesterAndRestoresAfterFailure() {
        var owner=Myau.modules().getModule(myau.module.modules.combat.AutoClicker.class);
        var other=Myau.modules().getModule(myau.module.modules.player.Scaffold.class);
        var actions=Myau.combatActions();
        assertNull(actions.actionOwner(true));
        actions.runInput(owner,true,()->true,()->{
            assertSame(owner,actions.actionOwner(true));
            assertThrows(IllegalStateException.class,()->actions.runInput(other,true,()->true,()->{
                assertSame(other,actions.actionOwner(true));throw new IllegalStateException();
            }));
            assertSame(owner,actions.actionOwner(true));
        });
        assertNull(actions.actionOwner(true));assertNull(actions.actionOwner(false));
    }

    private int index(Class<?> type) {
        for (int index = 0; index < sent.size(); index++) if (type.isInstance(sent.get(index))) return index;
        return -1;
    }
}
