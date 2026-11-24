package myau.render.character;

import myau.CombatFoundationIntegrationTest;
import myau.Myau;
import net.minecraft.client.Minecraft;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.*;
import net.minecraft.world.WorldSettings;
import org.junit.*;
import static org.junit.Assert.*;

/** Real controller hooks with in-memory transport and CPU-only character state. */
public class CharacterActionHookTest {
    private CombatFoundationIntegrationTest fixture;
    private Minecraft mc;
    private CharacterController controller;
    private final BlockPos support = new BlockPos(8, 63, 8);

    @BeforeClass public static void createMinecraft() throws Exception { CombatFoundationIntegrationTest.createMinecraft(); }

    @Before public void setup() throws Exception {
        CharacterSystem.configureStartup(true);
        fixture = new CombatFoundationIntegrationTest(); fixture.setup();
        mc = Minecraft.getMinecraft();
        mc.thePlayer.setPosition(8.5, 64, 8.5); mc.thePlayer.onGround = true;
        mc.thePlayer.rotationYaw = mc.thePlayer.rotationPitch = 0;
        mc.thePlayer.inventory.currentItem = 0;
        java.util.Arrays.fill(mc.thePlayer.inventory.mainInventory, null);
        mc.thePlayer.capabilities.isCreativeMode = false;
        mc.thePlayer.clearItemInUse(); gameType(WorldSettings.GameType.SURVIVAL);
        CharacterSystem.reset(); controller = CharacterSystem.controllerFor(mc.thePlayer);
        assertNotNull("Prepared Pulchra CPU assets must load without graphics", controller);
        CharacterSystem.tick(mc.thePlayer);
        mc.theWorld.setBlockState(support, Blocks.stone.getDefaultState(), 2);
    }

    @After public void cleanup() throws Exception { CharacterSystem.reset(); CharacterSystem.configureStartup(false); fixture.cleanup(); }

    private void gameType(WorldSettings.GameType type) throws Exception {
        var field = net.minecraft.client.multiplayer.PlayerControllerMP.class.getDeclaredField("currentGameType");
        field.setAccessible(true); field.set(mc.playerController, type);
    }
    private ItemStack hold(Item item, int count) {
        ItemStack stack = new ItemStack(item, count); mc.thePlayer.inventory.mainInventory[0] = stack; return stack;
    }
    private boolean place(ItemStack stack) {
        return mc.playerController.onPlayerRightClick(mc.thePlayer, mc.theWorld, stack,
                support, EnumFacing.EAST, new Vec3(9, 63.5, 8.5));
    }
    private CharacterController.ActionEvent event(String kind, ItemStack stack) {
        var event = CharacterSystem.lastActionEvent(mc.thePlayer);
        assertNotNull(event); assertEquals(kind, event.kind()); assertSame(stack, event.stack());
        assertSame(mc.thePlayer, event.owner()); assertEquals(0, event.slot()); return event;
    }
    private void nextTick() { mc.thePlayer.ticksExisted++; CharacterSystem.tick(mc.thePlayer); }

    @Test public void successfulPlacementCapturesPreUseIdentity() {
        ItemStack stack = hold(Item.getItemFromBlock(Blocks.stone), 5);
        assertTrue(place(stack)); assertEquals(4, stack.stackSize); assertFalse(event("place", stack).consumedLast());
    }
    @Test public void creativePlacementPreservesCountAndRecordsAction() throws Exception {
        gameType(WorldSettings.GameType.CREATIVE);
        ItemStack stack = hold(Item.getItemFromBlock(Blocks.stone), 5);
        assertTrue(place(stack)); assertEquals(5, stack.stackSize); assertFalse(event("place", stack).consumedLast());
    }
    @Test public void lastBlockIsMarkedConsumed() {
        ItemStack stack = hold(Item.getItemFromBlock(Blocks.stone), 1);
        assertTrue(place(stack)); assertTrue(event("place", stack).consumedLast());
    }
    @Test public void openingContainerDoesNotCountAsPlacement() {
        mc.theWorld.setBlockState(support, Blocks.chest.getDefaultState(), 2);
        ItemStack stack = hold(Item.getItemFromBlock(Blocks.stone), 5);
        assertTrue(mc.playerController.onPlayerRightClick(mc.thePlayer, mc.theWorld, stack,
                support, EnumFacing.UP, new Vec3(8.5, 64, 8.5)));
        assertEquals(5, stack.stackSize); assertNull(CharacterSystem.lastActionEvent(mc.thePlayer));
    }
    @Test public void failedAndNonBlockUsesDoNotCountAsPlacement() {
        assertFalse(place(hold(Item.getItemFromBlock(Blocks.stone), 0)));
        assertFalse(place(hold(Items.apple, 1))); assertNull(CharacterSystem.lastActionEvent(mc.thePlayer));
    }
    @Test public void modulePlacementUsesTheSameHook() {
        ItemStack stack = hold(Item.getItemFromBlock(Blocks.stone), 5);
        var hit = new MovingObjectPosition(new Vec3(9, 63.5, 8.5), EnumFacing.EAST, support);
        assertTrue(Myau.placements().place(new Object(), hit, () -> true)); event("place", stack);
    }
    @Test public void survivalThrowCapturesStackBeforeMutation() {
        ItemStack stack = hold(Items.snowball, 5);
        assertTrue(mc.playerController.sendUseItem(mc.thePlayer, mc.theWorld, stack));
        assertEquals(4, stack.stackSize); assertFalse(event("throw", stack).consumedLast());
    }
    @Test public void creativeSnowballStillAnimatesWithoutCountMutation() {
        mc.thePlayer.capabilities.isCreativeMode = true;
        ItemStack stack = hold(Items.snowball, 5);
        assertFalse(mc.playerController.sendUseItem(mc.thePlayer, mc.theWorld, stack));
        assertEquals(5, stack.stackSize); event("throw", stack);
    }
    @Test public void creativePearlDoesNotRecordANonexistentThrow() {
        mc.thePlayer.capabilities.isCreativeMode = true;
        ItemStack stack = hold(Items.ender_pearl, 5);
        assertFalse(mc.playerController.sendUseItem(mc.thePlayer, mc.theWorld, stack));
        assertNull(CharacterSystem.lastActionEvent(mc.thePlayer));
    }
    @Test public void lastThrowableKeepsPreUseIdentity() {
        ItemStack stack = hold(Items.snowball, 1);
        assertTrue(mc.playerController.sendUseItem(mc.thePlayer, mc.theWorld, stack));
        assertNull(mc.thePlayer.getHeldItem()); assertTrue(event("throw", stack).consumedLast());
        nextTick(); assertEquals("throw", controller.activeActionId());
    }
    @Test public void splashPotionThrowsButDrinkPotionDoesNot() {
        ItemStack splash = new ItemStack(Items.potionitem, 1, 0x4000);
        mc.thePlayer.inventory.mainInventory[0] = splash;
        mc.playerController.sendUseItem(mc.thePlayer, mc.theWorld, splash); event("throw", splash);
        CharacterSystem.reset(); controller = CharacterSystem.controllerFor(mc.thePlayer); CharacterSystem.tick(mc.thePlayer);
        ItemStack drink = hold(Items.potionitem, 1);
        mc.playerController.sendUseItem(mc.thePlayer, mc.theWorld, drink);
        assertNull(CharacterSystem.lastActionEvent(mc.thePlayer)); assertTrue(mc.thePlayer.isUsingItem());
    }
    @Test public void switchingToAnotherStackCancelsTheAction() {
        ItemStack first = hold(Items.snowball, 5);
        mc.playerController.sendUseItem(mc.thePlayer, mc.theWorld, first);
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.snowball, 5);
        nextTick(); assertNull(controller.activeActionId());
    }
    @Test public void DroppingTheRemainderIsNotLastItemConsumption() {
        ItemStack stack = hold(Items.snowball, 5);
        mc.playerController.sendUseItem(mc.thePlayer, mc.theWorld, stack);
        mc.thePlayer.inventory.mainInventory[0] = null;
        nextTick(); assertNull(controller.activeActionId());
    }
    @Test public void slotChangeCancelsEvenWithAnEmptyHand() {
        ItemStack stack = hold(Items.snowball, 1);
        mc.playerController.sendUseItem(mc.thePlayer, mc.theWorld, stack);
        mc.thePlayer.inventory.currentItem = 1; nextTick(); assertNull(controller.activeActionId());
    }
    @Test public void sessionResetAndDeathClearActions() {
        ItemStack stack = hold(Items.snowball, 5);
        mc.playerController.sendUseItem(mc.thePlayer, mc.theWorld, stack);
        mc.thePlayer.isDead = true; nextTick(); assertNull(controller.activeActionId());
        CharacterSystem.reset(); assertNull(CharacterSystem.lastActionEvent(mc.thePlayer));
    }
}
