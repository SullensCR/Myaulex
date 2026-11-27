package myau;

import static org.junit.Assert.*;

import myau.module.ModuleCategory;
import myau.module.modules.movement.KeepSprint;
import myau.module.modules.movement.Sprint;
import myau.module.modules.player.Scaffold;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MovementInputFromOptions;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

/** Real player updates against vanilla sprint decisions; no window, GL, server or login. */
public class SprintIntegrationTest {
    private CombatFoundationIntegrationTest fixture;
    private Minecraft mc;
    private Sprint sprint;

    @BeforeClass
    public static void minecraft() throws Exception {
        CombatFoundationIntegrationTest.createMinecraft();
    }

    @Before
    public void setup() throws Exception {
        fixture = new CombatFoundationIntegrationTest();
        fixture.setup();
        mc = Minecraft.getMinecraft();
        sprint = Myau.modules().getModule(Sprint.class);
        sprint.omnidirectional.setValue(false);
        sprint.alwaysSprint.setValue(false);
        sprint.disableWhenInvisible.setValue(false);
        sprint.setEnabled(true);
        mc.thePlayer.movementInput = new MovementInputFromOptions(mc.gameSettings);
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.diamond_sword);
        for (int x = 5; x <= 12; x++) {
            for (int z = 5; z <= 12; z++) {
                mc.theWorld.setBlockState(new BlockPos(x, 63, z), Blocks.stone.getDefaultState(), 2);
            }
        }
        prepareForStart(false, false, false, false, false);
    }

    @After
    public void cleanup() {
        try {
            var scaffold = Myau.modules() != null ? Myau.modules().getModule(Scaffold.class) : null;
            if (scaffold != null) scaffold.setEnabled(false);
        } catch (Exception ignored) {
        }
        fixture.cleanup();
    }

    private void press(boolean forward, boolean back, boolean left, boolean right, boolean sneak) {
        mc.gameSettings.keyBindForward.myauSetPressed(forward);
        mc.gameSettings.keyBindBack.myauSetPressed(back);
        mc.gameSettings.keyBindLeft.myauSetPressed(left);
        mc.gameSettings.keyBindRight.myauSetPressed(right);
        mc.gameSettings.keyBindSneak.myauSetPressed(sneak);
        mc.gameSettings.keyBindJump.myauSetPressed(false);
    }

    private void resetSprintTimer() throws Exception {
        var field = EntityPlayerSP.class.getDeclaredField("sprintToggleTimer");
        field.setAccessible(true);
        field.setInt(mc.thePlayer, 0);
        mc.thePlayer.sprintingTicksLeft = 0;
    }

    private void prepareForStart(boolean forward, boolean back, boolean left, boolean right, boolean sneak)
            throws Exception {
        var player = mc.thePlayer;
        player.setPosition(8.5, 64, 8.5);
        player.onGround = true;
        player.motionX = 0;
        player.motionY = 0;
        player.motionZ = 0;
        player.setSprinting(false);
        resetSprintTimer();
        player.isCollidedHorizontally = false;
        player.getFoodStats().setFoodLevel(20);
        player.removePotionEffectClient(Potion.invisibility.id);
        player.removePotionEffectClient(Potion.blindness.id);
        player.setInvisible(false);
        player.clearItemInUse();
        press(forward, back, left, right, sneak);
    }

    private boolean updateSprinting() {
        Myau.tick(true);
        mc.thePlayer.onUpdate();
        Myau.tick(false);
        return mc.thePlayer.isSprinting();
    }

    @Test
    public void defaultsAndRegistration() {
        var fresh = new Sprint();
        assertTrue(fresh.isEnabled());
        assertFalse(fresh.omnidirectional.getValue());
        assertFalse(fresh.alwaysSprint.getValue());
        assertFalse(fresh.disableWhenInvisible.getValue());
        assertFalse(fresh.allowSprintWhileInteracting.getValue());
        assertFalse(fresh.sprintWhileColliding.getValue());
        assertEquals("omnidirectional", fresh.omnidirectional.getName());
        assertEquals("always-sprint", fresh.alwaysSprint.getName());
        assertEquals("disable-when-invisible", fresh.disableWhenInvisible.getName());
        assertEquals(ModuleCategory.MOVEMENT, sprint.category());
        var modules = Myau.modules().modules().toArray(myau.module.Module[]::new);
        assertSame(sprint, modules[0]);
        var properties = Myau.properties().propertiesFor(sprint);
        assertEquals(5, properties.size());
        assertNotNull(Myau.properties().getProperty(sprint, "omnidirectional"));
        assertNotNull(Myau.properties().getProperty(sprint, "always-sprint"));
        assertNotNull(Myau.properties().getProperty(sprint, "disable-when-invisible"));
        assertNotNull(Myau.properties().getProperty(sprint, "allow-sprint-while-interacting"));
        assertNotNull(Myau.properties().getProperty(sprint, "sprint-while-colliding"));
        assertFalse(sprint.omnidirectional.getValue());
        assertFalse(sprint.alwaysSprint.getValue());
        assertFalse(sprint.disableWhenInvisible.getValue());
        assertFalse(sprint.allowSprintWhileInteracting.getValue());
        assertFalse(sprint.sprintWhileColliding.getValue());
    }

    @Test
    public void forwardOnlyByDefault() throws Exception {
        prepareForStart(true, false, false, false, false);
        assertTrue(updateSprinting());
        prepareForStart(false, true, false, false, false);
        assertFalse(updateSprinting());
        prepareForStart(false, false, true, false, false);
        assertFalse(updateSprinting());
        prepareForStart(false, false, false, true, false);
        assertFalse(updateSprinting());
        prepareForStart(false, false, false, false, false);
        assertFalse(updateSprinting());
    }

    @Test
    public void omnidirectionalAllowsSidewaysAndBackwards() throws Exception {
        sprint.omnidirectional.setValue(true);
        prepareForStart(true, false, false, false, false);
        assertTrue(updateSprinting());
        prepareForStart(false, true, false, false, false);
        assertTrue(updateSprinting());
        prepareForStart(false, false, true, false, false);
        assertTrue(updateSprinting());
        prepareForStart(false, false, false, true, false);
        assertTrue(updateSprinting());
        prepareForStart(true, false, true, false, false);
        assertTrue(updateSprinting());
        prepareForStart(false, false, false, false, false);
        assertFalse(updateSprinting());
    }

    @Test
    public void alwaysSprintStaysSprintingWhileStationary() throws Exception {
        sprint.alwaysSprint.setValue(true);
        prepareForStart(false, false, false, false, false);
        assertTrue(updateSprinting());
        sprint.omnidirectional.setValue(true);
        prepareForStart(false, false, false, false, false);
        assertTrue(updateSprinting());
        sprint.alwaysSprint.setValue(false);
        prepareForStart(false, false, false, false, false);
        assertFalse(updateSprinting());
    }

    @Test
    public void keepSprintRetentionYieldsToSuppression() {
        KeepSprint keep = Myau.modules().getModule(KeepSprint.class);
        keep.mode.setValue(0);
        keep.groundOnly.setValue(false);
        keep.reachOnly.setValue(false);
        keep.setEnabled(true);
        var player = mc.thePlayer;
        assertTrue(Myau.sprint().retain(keep));
        assertTrue(Myau.keepSprint(player));
        Object blocker = new Object();
        assertTrue(Myau.sprint().suppress(blocker));
        assertFalse(Myau.keepSprint(player));
        assertFalse(Myau.sprint().holdingInput());
        Myau.sprint().release(blocker);
        assertTrue(Myau.keepSprint(player));
        keep.setEnabled(false);
        assertFalse(Myau.keepSprint(player));
    }

    @Test
    public void alwaysSprintDoesNotEnableOmnidirectional() throws Exception {
        sprint.alwaysSprint.setValue(true);
        for (boolean[] input : new boolean[][] {
                {false, true, false, false},
                {false, false, true, false},
                {false, false, false, true}}) {
            prepareForStart(input[0], input[1], input[2], input[3], false);
            assertFalse(updateSprinting());
        }
        sprint.omnidirectional.setValue(true);
        prepareForStart(false, true, false, false, false);
        assertTrue(updateSprinting());
    }

    @Test
    public void disableWhenInvisibleStopsAllSprinting() throws Exception {
        sprint.omnidirectional.setValue(true);
        sprint.alwaysSprint.setValue(true);
        sprint.disableWhenInvisible.setValue(true);
        var player = mc.thePlayer;
        player.addPotionEffect(new PotionEffect(Potion.invisibility.id, 100, 0));
        prepareForStart(true, false, false, false, false);
        player.addPotionEffect(new PotionEffect(Potion.invisibility.id, 100, 0));
        assertFalse(updateSprinting());
        assertFalse(Myau.sprint().holdingInput());
        prepareForStart(false, false, true, false, false);
        player.addPotionEffect(new PotionEffect(Potion.invisibility.id, 100, 0));
        assertFalse(updateSprinting());
        prepareForStart(false, false, false, false, false);
        player.addPotionEffect(new PotionEffect(Potion.invisibility.id, 100, 0));
        assertFalse(updateSprinting());
        // Existing sprint stops when the potion arrives.
        player.removePotionEffectClient(Potion.invisibility.id);
        prepareForStart(true, false, false, false, false);
        assertTrue(updateSprinting());
        player.addPotionEffect(new PotionEffect(Potion.invisibility.id, 100, 0));
        assertFalse(updateSprinting());
    }

    @Test
    public void disableWhenInvisibleBlocksManualSprintOnlyWhileOperational() throws Exception {
        sprint.disableWhenInvisible.setValue(true);
        var player = mc.thePlayer;
        // Manual sprint is blocked while Sprint is operational and the potion is active.
        prepareForStart(true, false, false, false, false);
        player.addPotionEffect(new PotionEffect(Potion.invisibility.id, 100, 0));
        Myau.tick(true);
        mc.gameSettings.keyBindSprint.myauSetPressed(true);
        player.onUpdate();
        Myau.tick(false);
        assertFalse(player.isSprinting());
        // With Sprint disabled the same potion does not block manual sprint.
        sprint.setEnabled(false);
        prepareForStart(true, false, false, false, false);
        player.addPotionEffect(new PotionEffect(Potion.invisibility.id, 100, 0));
        Myau.tick(true);
        mc.gameSettings.keyBindSprint.myauSetPressed(true);
        player.onUpdate();
        Myau.tick(false);
        assertTrue(player.isSprinting());
    }

    @Test
    public void cosmeticInvisibilityDoesNotSuppress() throws Exception {
        sprint.omnidirectional.setValue(true);
        sprint.alwaysSprint.setValue(true);
        sprint.disableWhenInvisible.setValue(true);
        var player = mc.thePlayer;
        prepareForStart(true, false, false, false, false);
        player.setInvisible(true);
        assertTrue(player.isInvisible());
        assertFalse(player.isPotionActive(Potion.invisibility));
        assertTrue(updateSprinting());
        prepareForStart(false, false, false, false, false);
        player.setInvisible(true);
        assertTrue(updateSprinting());
        // Potion active with the option off does not suppress either.
        sprint.disableWhenInvisible.setValue(false);
        prepareForStart(true, false, false, false, false);
        player.addPotionEffect(new PotionEffect(Potion.invisibility.id, 100, 0));
        player.setInvisible(true);
        assertTrue(player.isPotionActive(Potion.invisibility));
        assertTrue(updateSprinting());
    }

    @Test
    public void restrictionsArePreservedWithPermissiveOptions() throws Exception {
        sprint.omnidirectional.setValue(true);
        sprint.alwaysSprint.setValue(true);
        var player = mc.thePlayer;
        prepareForStart(false, false, false, false, false);
        player.getFoodStats().setFoodLevel(6);
        assertFalse(updateSprinting());
        prepareForStart(true, false, false, false, false);
        player.getFoodStats().setFoodLevel(6);
        assertFalse(updateSprinting());
        prepareForStart(false, false, false, false, false);
        player.addPotionEffect(new PotionEffect(Potion.blindness.id, 100, 0));
        assertFalse(updateSprinting());
        prepareForStart(true, false, false, false, false);
        player.addPotionEffect(new PotionEffect(Potion.blindness.id, 100, 0));
        assertFalse(updateSprinting());
        prepareForStart(false, false, false, false, true);
        assertFalse(updateSprinting());
        prepareForStart(true, false, false, false, true);
        assertFalse(updateSprinting());
        prepareForStart(false, false, false, false, false);
        player.setItemInUse(player.inventory.getCurrentItem(), 100);
        assertFalse(updateSprinting());
        prepareForStart(true, false, false, false, false);
        player.setItemInUse(player.inventory.getCurrentItem(), 100);
        assertFalse(updateSprinting());
        prepareForStart(false, false, false, false, false);
        player.isCollidedHorizontally = true;
        assertFalse(updateSprinting());
        prepareForStart(true, false, false, false, false);
        player.isCollidedHorizontally = true;
        assertFalse(updateSprinting());
    }

    @Test
    public void scaffoldBlockingIsRespected() throws Exception {
        sprint.omnidirectional.setValue(true);
        sprint.alwaysSprint.setValue(true);
        var scaffold = Myau.modules().getModule(Scaffold.class);
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Blocks.stone, 32);
        mc.thePlayer.setPosition(8.5, 64, 8.5);
        scaffold.setEnabled(true);
        prepareForStart(true, false, false, false, false);
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Blocks.stone, 32);
        // Re-apply floor/position after Scaffold setup; hold Sprint first.
        mc.thePlayer.setPosition(8.5, 64, 8.5);
        mc.thePlayer.onGround = true;
        assertFalse(updateSprinting());
        prepareForStart(false, false, false, false, false);
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Blocks.stone, 32);
        mc.thePlayer.setPosition(8.5, 64, 8.5);
        mc.thePlayer.onGround = true;
        assertFalse(updateSprinting());
        scaffold.sprintMode.setValue(1);
        prepareForStart(true, false, false, false, false);
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Blocks.stone, 32);
        mc.thePlayer.setPosition(8.5, 64, 8.5);
        mc.thePlayer.onGround = true;
        assertTrue(updateSprinting());
        scaffold.setEnabled(false);
    }

    @Test
    public void lifecycleReleasesAndRestores() throws Exception {
        sprint.omnidirectional.setValue(true);
        prepareForStart(false, false, true, false, false);
        assertTrue(updateSprinting());
        assertTrue(mc.gameSettings.keyBindSprint.isKeyDown());
        assertTrue(Myau.sprint().holdingInput());
        sprint.setEnabled(false);
        assertFalse(mc.gameSettings.keyBindSprint.isKeyDown());
        assertFalse(Myau.sprint().holdingInput());
        prepareForStart(false, false, true, false, false);
        // Keep keys pressed for the disabled sideways check; Tick must not re-hold.
        assertFalse(updateSprinting());
        // Manual forward sprint still works while Sprint is disabled.
        prepareForStart(true, false, false, false, false);
        Myau.tick(true);
        mc.gameSettings.keyBindSprint.myauSetPressed(true);
        mc.thePlayer.onUpdate();
        Myau.tick(false);
        assertTrue(mc.thePlayer.isSprinting());
        // Session reset releases the hold without clearing the saved toggle.
        sprint.setEnabled(true);
        Myau.tick(true);
        assertTrue(mc.gameSettings.keyBindSprint.isKeyDown());
        Myau.resetSession();
        assertTrue(sprint.isEnabled());
        assertFalse(mc.gameSettings.keyBindSprint.isKeyDown());
        Myau.tick(true);
        assertTrue(mc.gameSettings.keyBindSprint.isKeyDown());
        // GUI / focus loss releases the hold.
        mc.currentScreen = new net.minecraft.client.gui.GuiScreen() {};
        Myau.tick(true);
        assertFalse(mc.gameSettings.keyBindSprint.isKeyDown());
        mc.currentScreen = null;
        mc.inGameHasFocus = false;
        Myau.tick(true);
        assertFalse(mc.gameSettings.keyBindSprint.isKeyDown());
        mc.inGameHasFocus = true;
        Myau.tick(true);
        assertTrue(mc.gameSettings.keyBindSprint.isKeyDown());
        // Focus clearing discards the synthetic hold.
        KeyBinding.unPressAllKeys();
        assertFalse(mc.gameSettings.keyBindSprint.isKeyDown());
        Myau.tick(true);
        assertTrue(mc.gameSettings.keyBindSprint.isKeyDown());
    }

    @Test
    public void settingChangesTakeEffectNextUpdate() throws Exception {
        prepareForStart(false, false, false, false, false);
        assertFalse(updateSprinting());
        sprint.alwaysSprint.setValue(true);
        assertTrue(updateSprinting());
        sprint.alwaysSprint.setValue(false);
        prepareForStart(false, false, false, false, false);
        assertFalse(updateSprinting());
        prepareForStart(true, false, false, false, false);
        mc.thePlayer.addPotionEffect(new PotionEffect(Potion.invisibility.id, 100, 0));
        assertTrue(updateSprinting());
        sprint.disableWhenInvisible.setValue(true);
        mc.thePlayer.setSprinting(false);
        resetSprintTimer();
        press(true, false, false, false, false);
        assertFalse(updateSprinting());
        sprint.disableWhenInvisible.setValue(false);
        mc.thePlayer.setSprinting(false);
        resetSprintTimer();
        press(true, false, false, false, false);
        assertTrue(updateSprinting());
    }

    @Test
    public void alwaysSprintStopsWhenGuiOwnsInput() throws Exception {
        sprint.alwaysSprint.setValue(true);
        prepareForStart(false, false, false, false, false);
        assertTrue(updateSprinting());
        mc.currentScreen = new net.minecraft.client.gui.GuiScreen() {};
        press(false, false, false, false, false);
        assertFalse(updateSprinting());
        assertFalse(mc.gameSettings.keyBindSprint.isKeyDown());
        mc.currentScreen = null;
        prepareForStart(false, false, false, false, false);
        assertTrue(updateSprinting());
    }

    @Test
    public void foreignOwnershipIsRespected() throws Exception {
        prepareForStart(true, false, false, false, false);
        Object foreign = new Object();
        assertTrue(Myau.inputs().request(foreign, mc.gameSettings.keyBindSprint, false));
        Myau.tick(true);
        assertTrue(Myau.inputs().ownedBy(foreign, mc.gameSettings.keyBindSprint));
        assertFalse("the shared sprint service must not steal a foreign binding",
                Myau.sprint().holdingInput());
        assertFalse(mc.gameSettings.keyBindSprint.isKeyDown());
        Myau.inputs().releaseOwner(foreign);
        Myau.tick(true);
        assertTrue(Myau.sprint().holdingInput());
        assertTrue(mc.gameSettings.keyBindSprint.isKeyDown());
    }
}
