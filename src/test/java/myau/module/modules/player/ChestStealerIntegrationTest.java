package myau.module.modules.player;

import static org.junit.Assert.*;

import java.lang.reflect.Field;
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
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.client.resources.I18n;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C0EPacketClickWindow;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

public class ChestStealerIntegrationTest {
    private static Object previousLocale;

    private CombatFoundationIntegrationTest fixture;
    private Minecraft mc;
    private ChestStealer module;
    private final List<Object> sent = new ArrayList<>();

    @BeforeClass public static void createMinecraft() throws Exception {
        CombatFoundationIntegrationTest.createMinecraft();
        Field locale = I18n.class.getDeclaredField("i18nLocale");
        locale.setAccessible(true);
        previousLocale = locale.get(null);
        locale.set(null, new net.minecraft.client.resources.Locale());
    }

    @AfterClass public static void restoreLocale() throws Exception {
        Field locale = I18n.class.getDeclaredField("i18nLocale");
        locale.setAccessible(true);
        locale.set(null, previousLocale);
    }

    @Before public void setup() throws Exception {
        fixture = new CombatFoundationIntegrationTest();
        fixture.setup();
        mc = Minecraft.getMinecraft();
        module = Myau.modules().getModule(ChestStealer.class);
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
        assertFalse(module.autoClose.getValue());
        assertTrue(module.nameCheck.getValue());
        assertTrue(module.skipTrash.getValue());
        assertFalse(module.moreArmor.getValue());
        assertFalse(module.moreSword.getValue());
    }

    @Test public void waitsForOpenDelayThenStealsWithDefaultPacing() {
        module.nameCheck.setValue(false);
        module.minDelay.setValue(0);
        module.maxDelay.setValue(0);
        openChest("container.chest", new ItemStack(Blocks.dirt, 2));
        module.setEnabled(true);

        update();
        assertTrue(sent.isEmpty());
        update();
        assertTrue(sent.isEmpty());
        update();

        C0EPacketClickWindow click = onlyClick();
        assertEquals(0, click.getSlotId());
        assertEquals(1, click.getMode());
    }

    @Test public void nameCheckSkipsForeignInventoriesUntilDisabled() {
        module.minDelay.setValue(0);
        module.maxDelay.setValue(0);
        module.openDelay.setValue(0);
        openChest("Test", new ItemStack(Blocks.dirt, 1));
        module.setEnabled(true);
        for (int i = 0; i < 4; i++) update();
        assertTrue(sent.isEmpty());

        module.nameCheck.setValue(false);
        update();
        assertEquals(0, onlyClick().getSlotId());
    }

    @Test public void skipTrashLeavesOrdinaryItemsForUpgrades() {
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.diamond_sword);
        module.nameCheck.setValue(false);
        module.minDelay.setValue(0);
        module.maxDelay.setValue(0);
        module.openDelay.setValue(0);
        openChest("container.chest", new ItemStack(Items.stick, 1), new ItemStack(Blocks.dirt, 1));
        module.setEnabled(true);
        for (int i = 0; i < 3; i++) update();
        assertEquals("the stick is skipped but the supply block is wanted", 1, onlyClick().getSlotId());

        sent.clear();
        module.skipTrash.setValue(false);
        update();
        assertEquals(0, onlyClick().getSlotId());
    }

    @Test public void fullInventoryStopsStealingWithoutClicking() {
        for (int i = 0; i < mc.thePlayer.inventory.mainInventory.length; i++) {
            mc.thePlayer.inventory.mainInventory[i] = new ItemStack(Blocks.stone, 64);
        }
        module.nameCheck.setValue(false);
        module.minDelay.setValue(0);
        module.maxDelay.setValue(0);
        module.openDelay.setValue(0);
        openChest("container.chest", new ItemStack(Blocks.dirt, 1));
        module.setEnabled(true);
        for (int i = 0; i < 3; i++) update();

        assertTrue(clickPackets().isEmpty());
        assertNotNull(mc.currentScreen);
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

    private void openChest(String name, ItemStack... contents) {
        InventoryBasic chest = new InventoryBasic(name, true, 27);
        for (int i = 0; i < contents.length; i++) {
            chest.setInventorySlotContents(i, contents[i]);
        }
        GuiChest screen = new GuiChest(mc.thePlayer.inventory, chest);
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
