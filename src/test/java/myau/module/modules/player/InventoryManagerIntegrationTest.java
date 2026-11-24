package myau.module.modules.player;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import myau.CombatFoundationIntegrationTest;
import myau.Myau;
import myau.event.EventManager;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.PacketEvent;
import myau.events.UpdateEvent;
import myau.module.ModuleCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C0EPacketClickWindow;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

public class InventoryManagerIntegrationTest {
    private CombatFoundationIntegrationTest fixture;
    private Minecraft mc;
    private InventoryManager module;
    private final List<Object> sent = new ArrayList<>();

    @BeforeClass public static void createMinecraft() throws Exception {
        CombatFoundationIntegrationTest.createMinecraft();
    }

    @Before public void setup() throws Exception {
        fixture = new CombatFoundationIntegrationTest();
        fixture.setup();
        mc = Minecraft.getMinecraft();
        module = Myau.modules().getModule(InventoryManager.class);
        module.setEnabled(false);
        EventManager.register(this);
    }

    @After public void cleanup() {
        mc.currentScreen = null;
        fixture.cleanup();
    }

    @EventTarget public void packet(PacketEvent event) {
        if (event.getType() == EventType.SEND) sent.add(event.getPacket());
    }

    @Test public void defaultsMatchV1AndRegistrationIsPlayerCategory() {
        assertNotNull(module);
        assertFalse(module.isEnabled());
        assertEquals(ModuleCategory.PLAYER, module.category());
        assertEquals(Integer.valueOf(1), module.minDelay.getValue());
        assertEquals(Integer.valueOf(2), module.maxDelay.getValue());
        assertEquals(Integer.valueOf(1), module.openDelay.getValue());
        assertTrue(module.autoArmor.getValue());
        assertEquals(Integer.valueOf(0), module.autoArmorInterval.getValue());
        assertFalse(module.dropTrash.getValue());
        assertTrue(module.checkDurability.getValue());
        assertEquals(Integer.valueOf(1), module.swordSlot.getValue());
        assertEquals(Integer.valueOf(3), module.pickaxeSlot.getValue());
        assertEquals(Integer.valueOf(4), module.shovelSlot.getValue());
        assertEquals(Integer.valueOf(5), module.axeSlot.getValue());
        assertEquals(Integer.valueOf(2), module.blocksSlot.getValue());
        assertEquals(Integer.valueOf(128), module.blocks.getValue());
        assertEquals(Integer.valueOf(7), module.projectileSlot.getValue());
        assertEquals(Integer.valueOf(64), module.projectiles.getValue());
        assertEquals(Integer.valueOf(9), module.goldAppleSlot.getValue());
        assertEquals(Integer.valueOf(256), module.arrow.getValue());
        assertEquals(Integer.valueOf(8), module.bowSlot.getValue());
    }

    @Test public void autoArmorEquipsTheBestAvailablePiece() {
        module.minDelay.setValue(0);
        module.maxDelay.setValue(0);
        module.openDelay.setValue(0);
        mc.thePlayer.inventory.mainInventory[9] = new ItemStack(Items.diamond_helmet);
        openInventory();
        module.setEnabled(true);
        update();
        update();

        C0EPacketClickWindow click = onlyClick();
        assertEquals(9, click.getSlotId());
        assertEquals(0, click.getUsedButton());
        assertEquals(1, click.getMode());
    }

    @Test public void placesTheBestSwordInItsPreferredHotbarSlot() {
        module.autoArmor.setValue(false);
        module.minDelay.setValue(0);
        module.maxDelay.setValue(0);
        module.openDelay.setValue(0);
        mc.thePlayer.inventory.mainInventory[9] = new ItemStack(Items.diamond_sword);
        openInventory();
        module.setEnabled(true);
        update();
        update();

        C0EPacketClickWindow click = onlyClick();
        assertEquals(9, click.getSlotId());
        assertEquals(0, click.getUsedButton());
        assertEquals(2, click.getMode());
    }

    @Test public void dropsOrdinaryJunkButKeepsSpecialItems() {
        module.autoArmor.setValue(false);
        module.dropTrash.setValue(true);
        module.minDelay.setValue(0);
        module.maxDelay.setValue(0);
        module.openDelay.setValue(0);
        mc.thePlayer.inventory.mainInventory[10] = new ItemStack(Items.ender_pearl);
        openInventory();
        module.setEnabled(true);
        update();
        update();
        assertTrue("special items are kept", sent.isEmpty());

        mc.thePlayer.inventory.mainInventory[10] = new ItemStack(Items.stick);
        update();
        C0EPacketClickWindow click = onlyClick();
        assertEquals(10, click.getSlotId());
        assertEquals(1, click.getUsedButton());
        assertEquals(4, click.getMode());
    }

    @Test public void delayBoundsStayOrdered() {
        module.minDelay.setValue(5);
        assertEquals(Integer.valueOf(5), module.maxDelay.getValue());

        module.maxDelay.setValue(2);
        assertEquals(Integer.valueOf(2), module.minDelay.getValue());
        assertEquals(Integer.valueOf(2), module.maxDelay.getValue());

        module.minDelay.setValue(7);
        assertEquals(Integer.valueOf(7), module.maxDelay.getValue());
    }

    private void openInventory() {
        GuiInventory screen = new GuiInventory(mc.thePlayer);
        screen.setWorldAndResolution(mc, 320, 240);
        mc.currentScreen = screen;
        mc.thePlayer.openContainer = screen.inventorySlots;
        sent.clear();
    }

    private void update() {
        EventManager.call(new UpdateEvent(EventType.PRE, 0, 0, 0, 0));
    }

    private List<C0EPacketClickWindow> clickPackets() {
        return sent.stream().filter(C0EPacketClickWindow.class::isInstance)
                .map(C0EPacketClickWindow.class::cast).toList();
    }

    private C0EPacketClickWindow onlyClick() {
        List<C0EPacketClickWindow> clicks = clickPackets();
        assertEquals(1, clicks.size());
        return clicks.get(0);
    }
}
