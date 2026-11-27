package myau;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import myau.event.EventManager;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.PacketEvent;
import myau.module.modules.movement.NoSlow;
import net.minecraft.client.Minecraft;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MovementInputFromOptions;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

public class NoSlowIntegrationTest {
    private CombatFoundationIntegrationTest fixture;
    private Minecraft mc;
    private NoSlow noSlow;
    private final List<Object> packets = new ArrayList<>();

    @BeforeClass public static void minecraft() throws Exception {
        CombatFoundationIntegrationTest.createMinecraft();
    }

    @Before public void setup() throws Exception {
        fixture = new CombatFoundationIntegrationTest();
        fixture.setup();
        mc = Minecraft.getMinecraft();
        noSlow = Myau.modules().getModule(NoSlow.class);
        noSlow.setEnabled(true);
        mc.thePlayer.movementInput = new MovementInputFromOptions(mc.gameSettings);
        for (int x = 5; x <= 12; x++) {
            for (int z = 5; z <= 12; z++) {
                mc.theWorld.setBlockState(new BlockPos(x, 63, z), Blocks.stone.getDefaultState(), 2);
            }
        }
        EventManager.register(this);
        use(Items.diamond_sword);
    }

    @After public void cleanup() { fixture.cleanup(); }

    @EventTarget public void packet(PacketEvent event) {
        if (event.getType() == EventType.SEND) packets.add(event.getPacket());
    }

    private void use(Item item) {
        mc.thePlayer.clearItemInUse();
        var stack = new ItemStack(item);
        mc.thePlayer.inventory.currentItem = 0;
        mc.thePlayer.inventory.mainInventory[0] = stack;
        mc.thePlayer.setItemInUse(stack, 100);
    }

    private void update() {
        var player = mc.thePlayer;
        player.setPosition(8.5, 64, 8.5);
        player.motionX = player.motionY = player.motionZ = 0;
        player.onGround = true;
        player.isCollidedHorizontally = false;
        player.movementInput.moveForward = 1;
        mc.gameSettings.keyBindForward.myauSetPressed(true);
        mc.gameSettings.keyBindLeft.myauSetPressed(true);
        Myau.tick(true);
        packets.clear();
        // World.updateEntityWithOptionalForce advances this before EntityPlayerSP.onUpdate.
        player.ticksExisted++;
        player.onUpdate();
        Myau.tick(false);
    }

    @Test public void defaultsAndDisabledFallback() {
        assertFalse(new NoSlow().isEnabled());
        assertEquals("Vanilla", noSlow.mode.getModeString());
        assertTrue(noSlow.sword.getValue());
        assertTrue(noSlow.bow.getValue());
        assertTrue(noSlow.consumables.getValue());
        noSlow.setEnabled(false);
        update();
        assertEquals(0.2F, mc.thePlayer.movementInput.moveForward, 0.00001F);
        assertEquals(0.2F, mc.thePlayer.movementInput.moveStrafe, 0.00001F);
    }

    @Test public void vanillaRemovesBothAxesAndGrimAlternates() {
        update();
        assertEquals(1F, mc.thePlayer.movementInput.moveForward, 0);
        assertEquals(1F, mc.thePlayer.movementInput.moveStrafe, 0);
        assertFalse(packets.stream().anyMatch(p -> p instanceof C07PacketPlayerDigging
                || p instanceof C08PacketPlayerBlockPlacement));
        noSlow.mode.setValue(1);
        float previous = -1;
        for (int i = 0; i < 4; i++) {
            update();
            float expected = i % 2 == 0 ? 0.2F : 1F;
            assertEquals(expected, mc.thePlayer.movementInput.moveForward, 0.00001F);
            assertEquals(expected, mc.thePlayer.movementInput.moveStrafe, 0.00001F);
            assertNotEquals(previous, expected, 0);
            previous = expected;
        }
    }

    @Test public void categoriesApplyIndependentlyInEveryMode() {
        for (int mode = 0; mode < 3; mode++) {
            noSlow.mode.setValue(mode);
            mc.thePlayer.ticksExisted = 2;
            for (Item item : new Item[]{Items.diamond_sword, Items.bow, Items.apple,
                    Items.golden_apple, Items.potionitem, Items.milk_bucket}) {
                use(item);
                assertTrue(Myau.removeItemUseSlowdown(mc.thePlayer));
                var toggle = item == Items.diamond_sword ? noSlow.sword
                        : item == Items.bow ? noSlow.bow : noSlow.consumables;
                toggle.setValue(false);
                assertFalse(Myau.removeItemUseSlowdown(mc.thePlayer));
                toggle.setValue(true);
            }
            use(Items.stick);
            assertFalse(Myau.removeItemUseSlowdown(mc.thePlayer));
        }
    }

    @Test public void grimRestartsAfterUseStopsAndCanSlowFinalConsumableTicks() {
        noSlow.mode.setValue(1);
        update();
        assertEquals(0.2F, mc.thePlayer.movementInput.moveForward, 0.00001F);
        mc.thePlayer.clearItemInUse();
        update();
        use(Items.apple);
        update();
        assertEquals(0.2F, mc.thePlayer.movementInput.moveForward, 0.00001F);
        noSlow.lastTickSlowdown.setValue(true);
        mc.thePlayer.clearItemInUse();
        mc.thePlayer.setItemInUse(mc.thePlayer.getHeldItem(), 3);
        assertFalse(Myau.removeItemUseSlowdown(mc.thePlayer));
        update();
        assertEquals(0.2F, mc.thePlayer.movementInput.moveForward, 0.00001F);
        use(Items.apple);
        update();
        assertEquals(0.2F, mc.thePlayer.movementInput.moveForward, 0.00001F);
    }

    @Test public void rewoundBracketsWalkingWithSigmaPackets() {
        noSlow.mode.setValue(2);
        update();
        var release = (C07PacketPlayerDigging) packets.stream()
                .filter(C07PacketPlayerDigging.class::isInstance).findFirst().orElseThrow();
        var reuse = (C08PacketPlayerBlockPlacement) packets.stream()
                .filter(C08PacketPlayerBlockPlacement.class::isInstance).findFirst().orElseThrow();
        var walking = packets.stream().filter(C03PacketPlayer.class::isInstance).findFirst().orElseThrow();
        assertEquals(C07PacketPlayerDigging.Action.RELEASE_USE_ITEM, release.getStatus());
        assertEquals(BlockPos.ORIGIN, release.getPosition());
        assertTrue(packets.indexOf(release) < packets.indexOf(walking));
        assertTrue(packets.indexOf(walking) < packets.indexOf(reuse));
        assertTrue(mc.thePlayer.isBlocking());
        assertEquals(1F, mc.thePlayer.movementInput.moveForward, 0);
    }

    @Test public void rewoundYieldsToForeignInteractionAndDoesNotPacketForOtherItems() {
        noSlow.mode.setValue(2);
        Myau.packets().playerState.handlePacket(new C08PacketPlayerBlockPlacement(mc.thePlayer.getHeldItem()));
        update();
        assertFalse(packets.stream().anyMatch(C07PacketPlayerDigging.class::isInstance));
        Object owner = new Object();
        Myau.tick(true);
        assertTrue(Myau.combatActions().claimUse(owner));
        packets.clear();
        mc.thePlayer.onUpdate();
        assertFalse(packets.stream().anyMatch(C07PacketPlayerDigging.class::isInstance));
        Myau.tick(false);
        for (Item item : new Item[]{Items.bow, Items.apple, Items.potionitem}) {
            use(item);
            update();
            assertFalse(packets.stream().anyMatch(p -> p instanceof C07PacketPlayerDigging
                    || p instanceof C08PacketPlayerBlockPlacement));
            assertEquals(1F, mc.thePlayer.movementInput.moveForward, 0);
        }
    }

    @Test public void rewoundGroundAndMovementGuards() {
        noSlow.mode.setValue(2);
        for (int guard = 0; guard < 4; guard++) {
            var player = mc.thePlayer;
            player.setPosition(8.5, guard == 0 ? 70 : 64, 8.5);
            player.movementInput.moveForward = guard == 1 ? 0 : 1;
            player.movementInput.moveStrafe = 0;
            player.movementInput.sneak = guard == 2;
            player.isCollidedHorizontally = guard == 3;
            Myau.tick(true);
            packets.clear();
            assertTrue(Myau.beginPlayerUpdate(player, 0, 0));
            Myau.endPlayerUpdate(player, 0, 0, true);
            assertTrue(packets.isEmpty());
        }
    }

    @Test public void rewoundReblocksAfterLeavingGroundDuringUpdate() {
        noSlow.mode.setValue(2);
        var player = mc.thePlayer;
        player.setPosition(8.5, 64, 8.5);
        player.movementInput.moveForward = 1;
        Myau.tick(true);
        packets.clear();
        assertTrue(Myau.beginPlayerUpdate(player, 0, 0));
        assertTrue(packets.stream().anyMatch(C07PacketPlayerDigging.class::isInstance));
        player.setPosition(8.5, 65, 8.5);
        Myau.endPlayerUpdate(player, 0, 0, true);
        assertTrue(packets.stream().anyMatch(C08PacketPlayerBlockPlacement.class::isInstance));
        Myau.tick(false);
    }

    @Test public void noStaleReuseAfterDisableSettingsSlotOrSessionChanges() {
        for (int change = 0; change < 4; change++) {
            noSlow.setEnabled(true);
            noSlow.mode.setValue(2);
            use(Items.diamond_sword);
            mc.thePlayer.setPosition(8.5, 64, 8.5);
            mc.thePlayer.movementInput.moveForward = 1;
            Myau.tick(true);
            packets.clear();
            assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
            assertTrue(packets.stream().anyMatch(C07PacketPlayerDigging.class::isInstance));
            switch (change) {
                case 0 -> noSlow.setEnabled(false);
                case 1 -> noSlow.mode.setValue(0);
                case 2 -> mc.thePlayer.inventory.currentItem = 1;
                case 3 -> Myau.resetSession();
            }
            Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
            assertFalse(packets.stream().anyMatch(C08PacketPlayerBlockPlacement.class::isInstance));
            Myau.packets().playerState.reset();
        }
    }
}
