package myau;

import static org.junit.Assert.*;

import java.nio.file.Files;
import java.util.*;
import myau.config.Config;
import myau.event.*;
import myau.event.types.*;
import myau.events.*;
import myau.module.modules.player.Scaffold;
import net.minecraft.client.Minecraft;
import net.minecraft.init.*;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.*;
import net.minecraft.util.*;
import org.junit.*;

/** Real player/controller/packet hooks; in-memory world and transport, no game window. */
public class ScaffoldIntegrationTest {
    private CombatFoundationIntegrationTest fixture;
    private Minecraft mc;
    private Scaffold scaffold;
    private final List<Object> sent = new ArrayList<>(), writes = new ArrayList<>();
    @BeforeClass
    public static void minecraft() throws Exception {
        CombatFoundationIntegrationTest.createMinecraft();
    }
    @Before
    public void setup() throws Exception {
        fixture = new CombatFoundationIntegrationTest();
        fixture.setup();
        mc = Minecraft.getMinecraft();
        scaffold = Myau.modules().getModule(Scaffold.class);
        mc.thePlayer.setPosition(8.5, 64, 9.25);
        mc.thePlayer.onGround = true;
        mc.thePlayer.rotationYaw = 0;
        mc.thePlayer.rotationPitch = 0;
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Blocks.stone, 32);
        mc.thePlayer.movementInput = new MovementInputFromOptions(mc.gameSettings);
        mc.theWorld.setBlockState(new BlockPos(8, 63, 8), Blocks.stone.getDefaultState(), 2);
        EventManager.register(new Object() {
            @EventTarget
            public void send(PacketEvent e) {
                if (e.getType() == EventType.SEND)
                    sent.add(e.getPacket());
            }
            @EventTarget
            public void write(PacketWriteEvent e) {
                writes.add(e.packet());
            }
        });
    }
    @After
    public void cleanup() {
        fixture.cleanup();
    }
    private void walk() {
        Myau.tick(true);
        mc.thePlayer.onUpdateWalkingPlayer();
        Myau.tick(false);
    }
    private long placements() {
        return writes.stream().filter(C08PacketPlayerBlockPlacement.class ::isInstance).count();
    }
    private void enable() {
        scaffold.setEnabled(true);
    }
    private void floor() {
        mc.thePlayer.setPosition(8.5, 64, 8.5);
    }
    private void movementCorrection(boolean on) {
        scaffold.movementCorrectionOption.setValue(on);
    }

    @Test
    public void defaultsCommandsValidationAndProfileBindSeparation() throws Exception {
        assertFalse(scaffold.isEnabled());
        assertEquals(myau.module.ModuleCategory.PLAYER, scaffold.category());
        assertEquals("BACKWARDS", scaffold.rotationMode.getModeString());
        assertTrue(scaffold.movementCorrectionOption.getValue());
        assertEquals("NONE", scaffold.sprintMode.getModeString());
        assertTrue(scaffold.safeWalk.getValue());
        assertTrue(scaffold.multiplace.getValue());
        assertEquals(Integer.valueOf(3), scaffold.switchAmount.getValue());
        assertFalse(scaffold.switchAmount.setValue(65));
        assertTrue(Myau.properties().propertiesFor(scaffold).stream()
                .noneMatch(p -> p.getName().contains("motion")));
        var messages = new ArrayList<String>();
        var commands = new myau.command.CommandManager(messages::add);
        assertTrue(commands.intercept(".module Scaffold tower EXTRA"));
        assertEquals("EXTRA", scaffold.tower.getModeString());
        scaffold.setKey(19);
        Config.save("scaffold-test");
        Config.savePersistent();
        scaffold.tower.setValue(0);
        scaffold.setKey(20);
        Config.load("scaffold-test");
        assertEquals("EXTRA", scaffold.tower.getModeString());
        assertEquals(20, scaffold.getKey());
        var field = CombatFoundationIntegrationTest.class.getDeclaredField("configDirectory");
        field.setAccessible(true);
        var dir = (java.nio.file.Path) field.get(fixture);
        assertTrue(Files.readString(dir.resolve("keybinds.json")).contains("Scaffold"));
        assertFalse(Files.readString(dir.resolve("scaffold-test.json")).contains("keybind"));
        assertTrue(Myau.properties().propertiesFor(scaffold).stream().noneMatch(
                p -> p.getName().contains("counter") || p.getName().contains("spoof")));
    }

    @Test
    public void ordinaryPlacementRunsBeforeMovementAndRestoresCamera() {
        enable();
        for (int i = 0; i < 5; i++) walk();
        assertTrue("Should place on the adjacent block", placements() > 0);
        assertEquals(Blocks.stone, mc.theWorld.getBlockState(new BlockPos(8, 63, 9)).getBlock());
        int placed = -1, movement = -1;
        for (int i = 0; i < writes.size(); i++) {
            if (placed < 0 && writes.get(i) instanceof C08PacketPlayerBlockPlacement)
                placed = i;
            else if (placed >= 0 && writes.get(i) instanceof C03PacketPlayer) {
                movement = i;
                break;
            }
        }
        assertTrue(placed >= 0 && movement > placed);
        assertEquals(0, mc.thePlayer.rotationYaw, 0);
        assertEquals(0, mc.thePlayer.rotationPitch, 0);
        long count = placements();
        EventManager.call(new UpdateEvent(EventType.POST, 0, 0, 0, 0));
        assertEquals(count, placements());
    }

    @Test
    public void flightKeepsMovementWhileLegacyAndSnapScaffoldPlace() {
        var flight = Myau.modules().getModule(myau.module.modules.movement.Flight.class);
        for (int rotation : new int[] {1, 4}) {
            for (int mode = 0; mode < 3; mode++) {
                scaffold.setEnabled(false);
                flight.setEnabled(false);
                scaffold.rotationMode.setValue(rotation);
                flight.mode.setValue(mode);
                mc.theWorld.setBlockToAir(new BlockPos(8, 63, 9));
                mc.thePlayer.capabilities.isFlying = mode == 0;
                if (mode == 1) {
                    enable();
                    walk();
                    mc.theWorld.setBlockToAir(new BlockPos(8, 63, 9));
                    flight.setEnabled(true);
                } else {
                    flight.setEnabled(true);
                    enable();
                }
                long before = placements();
                boolean rotated = false;
                for (int i = 0; i < 6; i++) {
                    Myau.tick(true);
                    assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
                    assertTrue(Myau.movement().owns(flight));
                    rotated |= Myau.rotationState().ownsRotation(scaffold);
                    assertFalse(Myau.movement().blocksSprint());
                    assertFalse(Myau.movement().safeWalk());
                    if (mode == 0) assertTrue(Myau.movement().abilityFlight());
                    if (mode == 2) {
                        mc.thePlayer.movementInput.jump = true;
                        MoveEvent move = EventManager.call(new MoveEvent(0, 0, 0));
                        assertEquals(.5, move.y, 0);
                        mc.thePlayer.movementInput.jump = false;
                    }
                    mc.thePlayer.onUpdateWalkingPlayer();
                    Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
                    Myau.tick(false);
                }
                assertTrue("Scaffold still rotates", rotated);
                assertTrue("Flight mode " + mode + ", rotation " + rotation, placements() > before);
                assertTrue(flight.isEnabled());
                assertTrue(scaffold.isEnabled());
            }
        }
        flight.setEnabled(false);
        mc.thePlayer.capabilities.isFlying = false;
        Myau.tick(true);
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
        assertTrue("Scaffold resumes movement without a toggle", Myau.movement().owns(scaffold));
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
    }

    @Test
    public void speedKeepsMovementWithoutScaffoldScalingJumpTowerOrSprintPolicy() {
        var speed = Myau.modules().getModule(myau.module.modules.movement.Speed.class);
        scaffold.keepY.setValue(1);
        scaffold.tower.setValue(1);
        speed.setEnabled(true);
        enable();
        mc.gameSettings.keyBindForward.myauSetPressed(true);
        for (int i = 0; i < 6; i++) {
            Myau.tick(true);
            assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
            assertTrue(Myau.movement().owns(speed));
            assertTrue(Myau.rotationState().ownsRotation(scaffold));
            mc.thePlayer.movementInput.updatePlayerMoveState();
            EventManager.call(new MoveInputEvent());
            assertEquals(1F, mc.thePlayer.movementInput.moveForward, 0);
            assertFalse(mc.thePlayer.movementInput.jump);
            assertFalse(Myau.movement().safeWalk());
            mc.thePlayer.setSprinting(true);
            assertTrue(mc.thePlayer.isSprinting());
            mc.gameSettings.keyBindJump.myauSetPressed(true);
            mc.thePlayer.motionY = .123;
            mc.thePlayer.moveFlying(0, 0, .1F);
            assertEquals(.123, mc.thePlayer.motionY, 0);
            mc.gameSettings.keyBindJump.myauSetPressed(false);
            mc.thePlayer.moveForward = 1;
            MoveEvent move = EventManager.call(new MoveEvent(0, 0, 0));
            assertEquals("Scaffold rotation must not redirect Speed", 0, move.x, .000001);
            assertTrue("Speed follows camera-forward input", move.z > 0);
            mc.thePlayer.onUpdateWalkingPlayer();
            Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
            Myau.tick(false);
        }
        assertTrue(placements() > 0);
        speed.setEnabled(false);
        Myau.tick(true);
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
        assertTrue(Myau.movement().owns(scaffold));
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
    }

    @Test
    public void snapWaitsForAnActualLookWriteAndHoldsThroughPlacementMovement() {
        scaffold.rotationMode.setValue(4);
        enable();
        walk();
        assertEquals(0, placements());
        assertTrue(writes.stream().anyMatch(p -> p instanceof C03PacketPlayer c && c.getRotating()));
        walk();
        assertEquals(1, placements());
        assertEquals(0, mc.thePlayer.rotationYaw, 0);
        var lastMovement = (C03PacketPlayer) writes.stream()
                                   .filter(C03PacketPlayer.class ::isInstance)
                                   .reduce((a, b) -> b)
                                   .orElseThrow();
        assertFalse("Hold uses the already reported aim", lastMovement.getRotating());
        walk();
        assertEquals(1, placements());
    }

    @Test
    public void cancelledOrBufferedMovementCannotMakeSnapReady() {
        scaffold.rotationMode.setValue(4);
        enable();
        Object owner = new Object();
        assertTrue(Myau.packets().blink.acquire(owner));
        walk();
        walk();
        assertEquals(0, placements());
        assertTrue(writes.isEmpty());
        Myau.packets().blink.release(owner, true);
        walk();
        assertEquals(1, placements());
    }

    @Test
    public void cancelledMovementNeverAdvancesTheWriteObserver() {
        EventManager.register(new Object() {
            @EventTarget(Priority.HIGHEST)
            public void cancel(PacketEvent e) {
                if (e.getType() == EventType.SEND && e.getPacket() instanceof C03PacketPlayer)
                    e.setCancelled(true);
            }
        });
        scaffold.rotationMode.setValue(4);
        enable();
        for (int i = 0; i < 5; i++) walk();
        assertEquals(0, placements());
        assertTrue(writes.isEmpty());
    }

    @Test
    public void higherRotationOwnerAndForeignActionsCannotBeOverwritten() {
        Object owner = new Object();
        EventManager.register(new Object() {
            @EventTarget(Priority.LOWEST)
            public void rotate(UpdateEvent e) {
                if (e.getType() == EventType.PRE)
                    e.requestRotation(owner, 40, 30, 5);
            }
        });
        enable();
        for (int i = 0; i < 4; i++) walk();
        assertEquals(0, placements());
        assertFalse(Myau.movement().owns(scaffold));
        scaffold.setEnabled(false);
        EventManager.clear();
        EventManager.register(scaffold);
        enable();
        Myau.tick(true);
        assertTrue(Myau.combatActions().claimUse(owner));
        mc.thePlayer.onUpdateWalkingPlayer();
        assertEquals(0, placements());
        assertTrue(Myau.combatActions().ownsUse(owner));
    }

    @Test
    public void heldHotbarSwallowsManualSelectionAndRestoresItOnDisable() {
        Myau.settings().unlockInteractions.setValue(false);
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.apple);
        mc.thePlayer.inventory.mainInventory[2] = new ItemStack(Blocks.wool, 12);
        enable();
        walk();
        assertEquals(2, mc.thePlayer.inventory.currentItem);
        scaffold.setEnabled(false);
        assertEquals(0, mc.thePlayer.inventory.currentItem);
        enable();
        walk();
        assertEquals(2, mc.thePlayer.inventory.currentItem);
        assertFalse("Scaffold keeps the block slot", Myau.manualHotbarSelection(4));
        assertEquals(2, mc.thePlayer.inventory.currentItem);
        walk();
        walk();
        assertEquals(2, mc.thePlayer.inventory.currentItem);
        assertTrue(EventManager.call(new LeftClickMouseEvent()).isCancelled());
        assertTrue(EventManager.call(new RightClickMouseEvent()).isCancelled());
        assertTrue(EventManager.call(new HitBlockEvent()).isCancelled());
        scaffold.setEnabled(false);
        assertEquals("The deferred slot is restored once Scaffold releases", 4,
                mc.thePlayer.inventory.currentItem);
    }

    @Test
    public void unlockedInteractionsDoNotLimitManualClicksAndClaims() {
        assertTrue("Unlock interactions is the default", Myau.settings().unlockInteractions.getValue());
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.apple);
        mc.thePlayer.inventory.mainInventory[2] = new ItemStack(Blocks.wool, 12);
        enable();
        walk();
        assertEquals(2, mc.thePlayer.inventory.currentItem);
        assertFalse(EventManager.call(new LeftClickMouseEvent()).isCancelled());
        assertFalse(EventManager.call(new RightClickMouseEvent()).isCancelled());
        assertFalse(EventManager.call(new HitBlockEvent()).isCancelled());
        Myau.combatActions().releaseOwner(scaffold);
        Object user = new Object();
        assertTrue(Myau.combatActions().claimUse(user));
        assertTrue(Myau.combatActions().ownsUse(user));
        assertTrue(Myau.hotbar().owns(scaffold));
        Myau.combatActions().releaseOwner(user);
        scaffold.setEnabled(false);
        assertEquals(0, mc.thePlayer.inventory.currentItem);
    }

    @Test
    public void foreignHotbarOwnerAndSettingsCleanupPreserveItsState() {
        Object owner = new Object();
        assertTrue(Myau.hotbar().select(owner, 2, true));
        enable();
        walk();
        assertTrue(Myau.hotbar().owns(owner));
        assertEquals(0, placements());
        scaffold.setEnabled(false);
        assertEquals(2, mc.thePlayer.inventory.currentItem);
        Myau.hotbar().releaseOwner(owner);
        enable();
        walk();
        scaffold.switchAmount.setValue(0);
        assertFalse(Myau.hotbar().owns(scaffold));
    }

    @Test
    public void sprintNoneBlocksPhysicalAndAutomaticSprintButVanillaDoesNot() {
        floor();
        enable();
        Myau.tick(true);
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 0, 0));
        mc.thePlayer.setSprinting(true);
        assertFalse(mc.thePlayer.isSprinting());
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
        assertFalse(Myau.movement().blocksSprint());
        scaffold.sprintMode.setValue(1);
        Myau.tick(true);
        Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
        mc.thePlayer.setSprinting(true);
        assertTrue(mc.thePlayer.isSprinting());
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
    }

    @Test
    public void keepYAndTowerRunAtTheirVanillaBoundaries() {
        floor();
        scaffold.keepY.setValue(1);
        enable();
        mc.gameSettings.keyBindForward.myauSetPressed(true);
        Myau.tick(true);
        Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
        mc.thePlayer.movementInput.updatePlayerMoveState();
        EventManager.call(new MoveInputEvent());
        assertEquals(1F, Math.abs(mc.thePlayer.movementInput.moveForward), .0001F);
        assertTrue(mc.thePlayer.movementInput.jump);
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
        scaffold.keepY.setValue(0);
        scaffold.tower.setValue(1);
        mc.gameSettings.keyBindJump.myauSetPressed(true);
        Myau.tick(true);
        Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
        mc.thePlayer.moveFlying(0, 0, .1F);
        assertEquals(-.0784000015258789, mc.thePlayer.motionY, 0);
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
        Myau.tick(true);
        Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
        mc.thePlayer.moveFlying(0, 0, .1F);
        assertEquals((double) .42F, mc.thePlayer.motionY, 0);
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
    }

    @Test
    public void legacySafeWalkClampsEdgesButDoesNotClampJumpMotion() {
        floor();
        mc.thePlayer.motionZ = 1;
        enable();
        Myau.tick(true);
        Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
        double before = mc.thePlayer.posZ;
        mc.thePlayer.moveEntity(0, 0, 1);
        assertTrue(mc.thePlayer.posZ - before < 1);
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
        mc.thePlayer.setPosition(8.5, 64, 8.5);
        mc.thePlayer.onGround = true;
        mc.thePlayer.motionY = .42;
        Myau.tick(true);
        Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
        before = mc.thePlayer.posZ;
        mc.thePlayer.moveEntity(0, .42, 1);
        assertEquals(1, mc.thePlayer.posZ - before, .000001);
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
    }

    @Test
    public void disabledMissingWorldScreenAndSessionResetDoNotLeaveLeases() {
        Myau.settings().unlockInteractions.setValue(false);
        walk();
        assertEquals(0, placements());
        enable();
        walk();
        assertTrue(Myau.hotbar().owns(scaffold));
        mc.currentScreen = new net.minecraft.client.gui.GuiScreen() {};
        walk();
        assertFalse(Myau.hotbar().owns(scaffold));
        mc.currentScreen = null;
        walk();
        Myau.resetSession();
        assertTrue(scaffold.isEnabled());
        assertFalse(Myau.hotbar().owns(scaffold));
        mc.thePlayer = null;
        scaffold.onUpdate(new UpdateEvent(EventType.PRE, 0, 0, 0, 0));
        assertFalse(Myau.movement().owns(scaffold));
    }
    @Test
    public void sharedRaysFollowVanillaPositivePitchDownAndNegativePitchUp() {
        var below = new AxisAlignedBB(8, 61, 8, 9, 65, 10);
        assertNotNull(myau.util.RotationUtil.rayTrace(below, 0, 80, 4.5));
        assertNull(myau.util.RotationUtil.rayTrace(below, 0, -80, 4.5));
        var hit = myau.util.RotationUtil.rayTrace(180, 82, 4.5, 1);
        assertNotNull(hit);
        assertEquals(MovingObjectPosition.MovingObjectType.BLOCK, hit.typeOfHit);
        assertEquals(new BlockPos(8, 63, 8), hit.getBlockPos());
    }

    @Test
    public void legacyMoveFixNoneRetainsCameraPhysicsAndSilentUsesTheWinningYaw() {
        floor();
        enable();
        for (boolean silent : new boolean[] {false, true}) {
            movementCorrection(silent);
            Myau.tick(true);
            Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
            float expected = silent ? Myau.rotationState().serverYaw() : 0;
            assertEquals(expected, Myau.movementYaw(mc.thePlayer, 0), .0001F);
            Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
        }
        movementCorrection(true);
        for (int tick = 0; tick < 6; tick++) walk();
        Myau.tick(true);
        assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, 120, 0));
        try {
            assertEquals("the turn reaches placement aim without a camera reset", 180F,
                    Myau.rotationState().serverYaw(), .0001F);
            assertEquals(0, MathHelper.wrapAngleTo180_float(
                    Myau.rotationState().serverYaw() - Myau.movementYaw(mc.thePlayer, 0)), .0001F);
        } finally {
            Myau.endPlayerUpdate(mc.thePlayer, 120, 0, true);
        }
    }

    @Test
    public void tellyKeepsItsTakeoffResetWithoutRestartingTheAirborneTurn() {
        floor();
        scaffold.keepY.setValue(3);
        scaffold.sprintMode.setValue(1);
        mc.gameSettings.keyBindForward.myauSetPressed(true);
        mc.gameSettings.keyBindSprint.myauSetPressed(true);
        enable();
        for (boolean correction : new boolean[] {false, true}) {
            movementCorrection(correction);
            floor();
            mc.thePlayer.onGround = true;
            mc.thePlayer.motionY = 0;
            for (int tick = 0; tick < 4; tick++) walk();
            for (float previousYaw : new float[] {-180, 180}) {
                float lastYaw = previousYaw;
                float lastPitch = 80;
                mc.thePlayer.setPosition(8.5, 64, 8.5);
                mc.thePlayer.onGround = true;
                mc.thePlayer.motionY = 0;
                long before = placements();
                for (int tick = 0; tick < 8; tick++) {
                    if (tick > 0) {
                        mc.thePlayer.setPosition(8.5, 65.2, 9.25);
                        mc.thePlayer.onGround = false;
                        mc.thePlayer.motionY = .1;
                    }
                    Myau.tick(true);
                    assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, lastYaw, lastPitch));
                    try {
                        assertTrue(Myau.rotationState().ownsRotation(scaffold));
                        float yaw = Myau.rotationState().serverYaw();
                        float pitch = Myau.rotationState().serverPitch();
                        float distance = Math.abs(MathHelper.wrapAngleTo180_float(yaw));
                        assertTrue("packet yaw stays continuous", Math.abs(yaw - lastYaw) <= 180.001F);
                        if (tick == 0) {
                            assertTrue("Telly still faces forward for takeoff: yaw=" + yaw
                                    + ", previous=" + previousYaw + ", correction=" + correction, distance < 5);
                            assertEquals("takeoff still delays placement", before, placements());
                        } else {
                            assertTrue("airborne turn must not reset toward the camera",
                                    distance + .02F >= Math.abs(MathHelper.wrapAngleTo180_float(lastYaw)));
                        }
                        mc.thePlayer.movementInput.updatePlayerMoveState();
                        EventManager.call(new MoveInputEvent());
                        assertEquals(tick == 0, mc.thePlayer.movementInput.jump);
                        assertEquals(0, MathHelper.wrapAngleTo180_float(
                                Myau.movementYaw(mc.thePlayer, 0) - (correction ? yaw : 0)), .001F);
                        mc.thePlayer.onUpdateWalkingPlayer();
                        C03PacketPlayer packet = (C03PacketPlayer) writes.stream()
                                .filter(C03PacketPlayer.class::isInstance).reduce((a, b) -> b).orElseThrow();
                        if (packet.getRotating())
                            assertEquals(yaw, packet.getYaw(), 0);
                        else {
                            assertEquals(lastYaw, yaw, 0);
                            assertEquals(lastPitch, pitch, 0);
                        }
                        lastYaw = yaw;
                        lastPitch = pitch;
                    } finally {
                        Myau.endPlayerUpdate(mc.thePlayer, lastYaw, lastPitch, true);
                        Myau.tick(false);
                    }
                    assertEquals(0, mc.thePlayer.rotationYaw, 0);
                    assertEquals(0, mc.thePlayer.rotationPitch, 0);
                }
                assertEquals("Telly returns to backwards aim", 180,
                        Math.abs(MathHelper.wrapAngleTo180_float(lastYaw)), .02F);
            }
        }
        assertTrue("placement still runs after the turn", placements() > 0);
    }

    @Test
    public void disableReturnUsesSilentInputCorrectionOnlyWhenConfigured() {
        net.minecraft.client.settings.KeyBinding.setKeyBindState(mc.gameSettings.keyBindForward.getKeyCode(), true);
        for (boolean silent : new boolean[] {false, true}) {
            movementCorrection(silent);
            enable();
            scaffold.setEnabled(false);
            float lastYaw = 120;
            for (int tick = 0; tick < 5; tick++) {
                assertTrue(Myau.beginPlayerUpdate(mc.thePlayer, lastYaw, 0));
                try {
                    assertEquals(tick < 4, Myau.rotationState().ownsRotation(scaffold));
                    float serverYaw = Math.max(0, 90 - 30 * tick);
                    assertEquals(serverYaw, Myau.rotationState().serverYaw(), 0);
                    assertEquals(silent ? serverYaw : 0, Myau.movementYaw(mc.thePlayer, 0), 0);

                    mc.thePlayer.movementInput.updatePlayerMoveState();
                    EventManager.call(new MoveInputEvent());
                    assertEquals(silent && tick == 0 ? 0 : 1, mc.thePlayer.movementInput.moveForward, 0);
                    assertEquals(silent && tick < 3 ? 1 : 0, mc.thePlayer.movementInput.moveStrafe, 0);
                    assertFalse(Myau.movement().owns(scaffold));
                    lastYaw = serverYaw;
                } finally {
                    Myau.endPlayerUpdate(mc.thePlayer, lastYaw, 0, true);
                }
            }
        }
    }

    @Test
    public void slotSyncCallbacksCannotActivateOrPlaceIntoAnOldSession() {
        mc.thePlayer.inventory.currentItem = 2;
        mc.thePlayer.inventory.mainInventory[2] = new ItemStack(Blocks.stone, 16);
        var hit = new MovingObjectPosition(new Vec3(8.5, 63.8, 9), EnumFacing.SOUTH, new BlockPos(8, 63, 8));
        Object owner = new Object();
        EventManager.register(new Object() {
            @EventTarget
            public void replace(PacketEvent e) {
                if (e.getType() == EventType.SEND && e.getPacket() instanceof C09PacketHeldItemChange)
                    mc.theWorld = null;
            }
        });
        assertFalse(Myau.placements().place(owner, hit, () -> mc.theWorld != null));
        assertEquals(0, placements());
    }

    @Test
    public void placementCallbacksCannotMutateReplacementInventoryOrAnimateAfterDisable() {
        scaffold.rotationMode.setValue(4);
        enable();
        walk();
        ItemStack stack = mc.thePlayer.getHeldItem();
        EventManager.register(new Object() {
            @EventTarget
            public void disable(PacketEvent e) {
                if (e.getType() == EventType.SEND && e.getPacket() instanceof C08PacketPlayerBlockPlacement)
                    scaffold.setEnabled(false);
            }
        });
        walk();
        assertEquals(32, stack.stackSize);
        assertEquals(Blocks.air, mc.theWorld.getBlockState(new BlockPos(8, 63, 9)).getBlock());
        assertFalse(writes.stream().anyMatch(C0APacketAnimation.class ::isInstance));
        assertFalse(Myau.hotbar().owns(scaffold));
    }

    @Test
    public void edgePolicyIsEvaluatedAfterAccelerationAndRespectsForeignMovementOwner() {
        mc.thePlayer.setPosition(8.5, 64, 9.25);
        mc.thePlayer.motionZ = 0;
        enable();
        movementCorrection(false);
        Myau.tick(true);
        Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
        mc.thePlayer.moveFlying(0, 1, .2F);
        double before = mc.thePlayer.posZ;
        mc.thePlayer.moveEntity(mc.thePlayer.motionX, 0, mc.thePlayer.motionZ);
        assertTrue(mc.thePlayer.posZ - before < .2);
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
        Object owner = new Object();
        EventManager.register(new Object() {
            @EventTarget(Priority.HIGHEST)
            public void move(UpdateEvent e) {
                if (e.getType() == EventType.PRE)
                    Myau.movement().claim(owner);
            }
        });
        Myau.tick(true);
        Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
        assertTrue(Myau.movement().owns(owner));
        assertFalse(Myau.movement().owns(scaffold));
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
    }

    @Test
    public void pitchRefinementCannotStealYawOrOwnerAndCameraRestoresOnFailure() {
        Object owner = new Object();
        EventManager.register(new Object() {
            @EventTarget(Priority.LOWEST)
            public void rotate(UpdateEvent e) {
                if (e.getType() == EventType.PRE) {
                    e.requestRotation(owner, 80, 10, 8);
                    e.requestMovementYaw(owner, 80);
                }
            }
        });
        EventManager.register(new Object() {
            @EventTarget
            public void refine(PlayerUpdateEvent e) {
                assertFalse(Myau.rotationState().refinePitch(scaffold, 30));
                assertTrue(Myau.rotationState().refinePitch(owner, 45));
            }
        });
        walk();
        var move = (C03PacketPlayer) writes.stream()
                           .filter(C03PacketPlayer.class ::isInstance)
                           .findFirst()
                           .orElseThrow();
        assertEquals(80, move.getYaw(), 0);
        assertEquals(45, move.getPitch(), 0);
        assertEquals(0, mc.thePlayer.rotationYaw, 0);
        assertEquals(0, mc.thePlayer.rotationPitch, 0);
    }

    @Test
    public void vanillaSprintDecisionWithScaffoldEnabled() {
        floor();
        scaffold.rotationMode.setValue(0);
        scaffold.sprintMode.setValue(1);
        mc.gameSettings.keyBindForward.myauSetPressed(true);
        mc.gameSettings.keyBindSprint.myauSetPressed(true);
        enable();
        Myau.tick(true);
        mc.thePlayer.onUpdate();
        Myau.tick(false);
        assertTrue(mc.thePlayer.isSprinting());
        assertEquals(1F, mc.thePlayer.movementInput.moveForward, .00001F);
    }

    @Test
    public void allLegacyRotationModesAndNoSwingUseNormalPlacement() {
        for (int mode = 0; mode < 4; mode++) {
            mc.theWorld.setBlockToAir(new BlockPos(8, 63, 9));
            scaffold.setEnabled(false);
            scaffold.rotationMode.setValue(mode);
            scaffold.swing.setValue(false);
            mc.thePlayer.rotationYaw = 180;
            mc.thePlayer.rotationPitch = 82;
            enable();
            long before = placements();
            for (int i = 0; i < 4; i++) walk();
            assertTrue("Missing placement in rotation mode " + mode, placements() > before);
            assertEquals(180, mc.thePlayer.rotationYaw, 0);
            assertEquals(82, mc.thePlayer.rotationPitch, 0);
            assertFalse(mc.thePlayer.isSwingInProgress);
        }
        assertTrue(writes.stream().anyMatch(C0APacketAnimation.class ::isInstance));
    }

    @Test
    public void keepYModesRetainSourceAutoJumpAndJumpPotionGate() {
        floor();
        mc.gameSettings.keyBindForward.myauSetPressed(true);
        for (int mode = 1; mode < 4; mode++) {
            scaffold.keepY.setValue(mode);
            enable();
            Myau.tick(true);
            Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
            mc.thePlayer.movementInput.updatePlayerMoveState();
            EventManager.call(new MoveInputEvent());
            assertTrue("keep-y mode " + mode, mc.thePlayer.movementInput.jump);
            Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
            scaffold.setEnabled(false);
        }
        scaffold.disableWhileJumpActive.setValue(true);
        mc.thePlayer.addPotionEffect(
                new net.minecraft.potion.PotionEffect(net.minecraft.potion.Potion.jump.id, 100, 1));
        enable();
        Myau.tick(true);
        Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
        mc.thePlayer.movementInput.updatePlayerMoveState();
        EventManager.call(new MoveInputEvent());
        assertFalse(mc.thePlayer.movementInput.jump);
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
    }

    @Test
    public void towerModesAndIceSelectionPreserveTheirStateTransitions() {
        floor();
        mc.gameSettings.keyBindJump.myauSetPressed(true);
        for (int mode = 0; mode < 4; mode++) {
            scaffold.tower.setValue(mode);
            enable();
            mc.thePlayer.onGround = true;
            mc.thePlayer.motionY = 0;
            Myau.tick(true);
            Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
            mc.thePlayer.moveFlying(0, 0, .1F);
            assertEquals(mode == 1 || mode == 2 ? -.0784000015258789 : 0, mc.thePlayer.motionY, 0);
            Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
            scaffold.setEnabled(false);
        }
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Blocks.ice, 32);
        mc.thePlayer.inventory.mainInventory[2] = new ItemStack(Blocks.stone, 32);
        scaffold.tower.setValue(1);
        scaffold.avoidIceOnTower.setValue(true);
        enable();
        Myau.tick(true);
        Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
        mc.thePlayer.moveFlying(0, 0, .1F);
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
        Myau.tick(true);
        Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
        assertEquals(2, mc.thePlayer.inventory.currentItem);
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
        mc.gameSettings.keyBindJump.myauSetPressed(false);
        walk();
        assertEquals(0, mc.thePlayer.inventory.currentItem);
    }

    @Test
    public void bridgeAndAuraKeepTheirPreferencesAndCannotReplaceScaffoldClaims() {
        Myau.settings().unlockInteractions.setValue(false);
        var bridge = Myau.modules().getModule(myau.module.modules.utilities.BridgeAssist.class);
        var aura = Myau.modules().getModule(myau.module.modules.combat.Aura.class);
        bridge.selectBlocks.setValue(2);
        bridge.setEnabled(true);
        aura.setEnabled(true);
        enable();
        walk();
        walk();
        assertTrue(Myau.hotbar().owns(scaffold));
        assertTrue(bridge.isEnabled());
        assertTrue(aura.isEnabled());
        assertFalse(writes.stream().anyMatch(C02PacketUseEntity.class ::isInstance));
        scaffold.setEnabled(false);
        assertTrue(bridge.isEnabled());
        assertTrue(aura.isEnabled());
    }

    @Test
    public void correctionInvalidatesBufferedSnapAimBeforeClientProcessing() {
        scaffold.rotationMode.setValue(4);
        enable();
        Object owner = new Object();
        Myau.packets().blink.acquire(owner);
        walk();
        EventManager.call(
                new PacketArrivalEvent(new net.minecraft.network.play.server.S08PacketPlayerPosLook(),
                        mc.theWorld, System.nanoTime()));
        walk();
        assertEquals(0, placements());
        Myau.resetSession();
        assertTrue(scaffold.isEnabled());
        Myau.packets().blink.release(owner, true);
        assertTrue(writes.isEmpty());
    }
    @Test
    public void cancelledLookBeforeEnableRequiresAFreshSuccessfulSnapLook() {
        boolean[] cancel = {true};
        EventManager.register(new Object() {
            @EventTarget(Priority.HIGHEST)
            public void cancel(PacketEvent e) {
                if (cancel[0] && e.getType() == EventType.SEND && e.getPacket() instanceof C03PacketPlayer)
                    e.setCancelled(true);
            }
        });
        scaffold.rotationMode.setValue(4);
        enable();
        walk();
        assertTrue(writes.isEmpty());
        scaffold.setEnabled(false);
        cancel[0] = false;
        enable();
        walk();
        assertEquals(0, placements());
        assertTrue(writes.stream().anyMatch(p -> p instanceof C03PacketPlayer c && c.getRotating()));
        walk();
        assertEquals(1, placements());
    }

    @Test
    public void successfulWriteObserverPrecedesNestedCompletionListenerAndFailedWritesAreIgnored()
            throws Exception {
        var network = mc.thePlayer.sendQueue.getNetworkManager();
        C03PacketPlayer first = new C03PacketPlayer.C05PacketPlayerLook(20, 30, true);
        C0APacketAnimation nested = new C0APacketAnimation();
        network.sendPacket(first, future -> {
            assertTrue(future.isSuccess());
            network.sendPacket(nested);
        });
        assertEquals(List.of(first, nested), writes);
        writes.clear();
        var field = CombatFoundationIntegrationTest.class.getDeclaredField("channel");
        field.setAccessible(true);
        var channel = (io.netty.channel.embedded.EmbeddedChannel) field.get(fixture);
        channel.pipeline().addFirst(
                "failed-write-test", new io.netty.channel.ChannelOutboundHandlerAdapter() {
                    @Override
                    public void write(io.netty.channel.ChannelHandlerContext ctx, Object msg,
                            io.netty.channel.ChannelPromise promise) {
                        promise.setFailure(new java.nio.channels.ClosedChannelException());
                    }
                });
        boolean[] failed = {false};
        network.sendPacket(new C03PacketPlayer(true), future -> failed[0] = !future.isSuccess());
        assertTrue(failed[0]);
        assertTrue(writes.isEmpty());
    }

    @Test
    public void prePlanningAndScopedActionsBothClassifyMovementFromTheCamera() {
        floor();
        mc.thePlayer.rotationYaw = 65;
        mc.gameSettings.keyBindForward.myauSetPressed(true);
        scaffold.tower.setValue(3);
        mc.gameSettings.keyBindJump.myauSetPressed(true);
        enable();
        final float[] observed = {Float.NaN, Float.NaN};
        EventManager.register(new Object() {
            private float currentYaw() {
                try {
                    var method = Scaffold.class.getDeclaredMethod("getCurrentYaw");
                    method.setAccessible(true);
                    return (float) method.invoke(scaffold);
                } catch (Exception ex) {
                    throw new AssertionError(ex);
                }
            }
            @EventTarget(Priority.LOWEST)
            public void pre(UpdateEvent e) {
                if (e.getType() == EventType.PRE)
                    observed[0] = currentYaw();
            }
            @EventTarget(Priority.LOWEST)
            public void action(PlayerActionEvent e) {
                observed[1] = currentYaw();
            }
        });
        walk();
        assertEquals(65, observed[0], 0);
        assertEquals(65, observed[1], 0);
    }
    @Test
    public void disablingSnapRestoresCurrentMovementInputAfterSyntheticSneak() {
        scaffold.rotationMode.setValue(4);
        mc.gameSettings.keyBindForward.myauSetPressed(true);
        mc.thePlayer.motionZ = .2;
        enable();
        Myau.tick(true);
        Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
        mc.thePlayer.movementInput.updatePlayerMoveState();
        EventManager.call(new MoveInputEvent());
        assertTrue(mc.thePlayer.movementInput.sneak);
        assertTrue(Myau.inputs().ownedBy(scaffold, mc.gameSettings.keyBindSneak));
        scaffold.setEnabled(false);
        assertFalse(mc.gameSettings.keyBindSneak.isKeyDown());
        assertFalse(mc.thePlayer.movementInput.sneak);
        assertEquals(1F, mc.thePlayer.movementInput.moveForward, 0);
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
    }

    @Test
    public void keepYRestoresOnlyItsAutomaticJumpAndHonorsForeignSuppression() {
        floor();
        scaffold.keepY.setValue(1);
        mc.gameSettings.keyBindForward.myauSetPressed(true);
        enable();
        Myau.tick(true);
        Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
        mc.thePlayer.movementInput.updatePlayerMoveState();
        EventManager.call(new MoveInputEvent());
        assertTrue(mc.thePlayer.movementInput.jump);
        assertFalse("Automatic keep-y jump must not activate physical tower input",
                mc.gameSettings.keyBindJump.isKeyDown());
        scaffold.setEnabled(false);
        assertFalse(mc.thePlayer.movementInput.jump);
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
        Object owner = new Object();
        Myau.inputs().request(owner, mc.gameSettings.keyBindJump, false);
        enable();
        Myau.tick(true);
        Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
        mc.thePlayer.movementInput.updatePlayerMoveState();
        EventManager.call(new MoveInputEvent());
        assertFalse(mc.thePlayer.movementInput.jump);
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
        scaffold.setEnabled(false);
        Myau.inputs().releaseOwner(owner);
        enable(); Myau.tick(true); Myau.beginPlayerUpdate(mc.thePlayer,0,0);
        mc.thePlayer.movementInput.updatePlayerMoveState(); EventManager.call(new MoveInputEvent());
        assertTrue(mc.thePlayer.movementInput.jump);
        Myau.inputs().request(owner,mc.gameSettings.keyBindJump,false);
        scaffold.setEnabled(false); assertFalse(mc.thePlayer.movementInput.jump);
        assertTrue(Myau.inputs().ownedBy(owner,mc.gameSettings.keyBindJump));
        Myau.endPlayerUpdate(mc.thePlayer,0,0,true); Myau.inputs().releaseOwner(owner);
        mc.gameSettings.keyBindJump.myauSetPressed(true);
        enable();
        Myau.tick(true);
        Myau.beginPlayerUpdate(mc.thePlayer, 0, 0);
        mc.thePlayer.movementInput.updatePlayerMoveState();
        EventManager.call(new MoveInputEvent());
        scaffold.setEnabled(false);
        assertTrue(mc.thePlayer.movementInput.jump);
        Myau.endPlayerUpdate(mc.thePlayer, 0, 0, true);
    }
    @Test public void pausedControlResetReleasesScaffoldWithoutAPlayerUpdate() throws Exception {
        Myau.settings().unlockInteractions.setValue(false);
        mc.thePlayer.inventory.mainInventory[0] = new ItemStack(Items.apple);
        mc.thePlayer.inventory.mainInventory[2] = new ItemStack(Blocks.stone,16);
        enable(); walk(); assertEquals(2,mc.thePlayer.inventory.currentItem);
        assertTrue(Myau.hotbar().owns(scaffold));
        var paused = Minecraft.class.getDeclaredField("isGamePaused"); paused.setAccessible(true);
        paused.setBoolean(mc,true);
        try {
            mc.currentScreen = new net.minecraft.client.gui.GuiScreen() {};
            Myau.tick(true);
            net.minecraft.client.settings.KeyBinding.unPressAllKeys();
            assertFalse(Myau.hotbar().owns(scaffold)); assertEquals(0,mc.thePlayer.inventory.currentItem);
            assertTrue(scaffold.isEnabled()); assertFalse(mc.gameSettings.keyBindSneak.isKeyDown());
        } finally {paused.setBoolean(mc,false); mc.currentScreen=null;}
    }

}
