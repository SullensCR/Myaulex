package myau.module.modules.player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.function.Predicate;
import myau.Myau;
import myau.config.ClientSettings;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.event.types.Priority;
import myau.events.HitBlockEvent;
import myau.events.InputResetEvent;
import myau.events.LeftClickMouseEvent;
import myau.events.MoveInputEvent;
import myau.events.PacketArrivalEvent;
import myau.events.PacketWriteEvent;
import myau.events.PlayerActionEvent;
import myau.events.PlayerPhysicsEvent;
import myau.events.PlayerUpdateEvent;
import myau.events.RightClickMouseEvent;
import myau.events.StrafeEvent;
import myau.events.UpdateEvent;
import myau.management.InteractionManager;
import myau.module.Module;
import myau.property.properties.BooleanProperty;
import myau.property.properties.IntProperty;
import myau.property.properties.ModeProperty;
import myau.property.properties.PercentProperty;
import myau.util.BlockUtil;
import myau.util.ItemUtil;
import myau.util.KeyBindUtil;
import myau.util.MoveUtil;
import myau.util.RotationUtil;
import net.minecraft.block.Block;
import net.minecraft.block.BlockIce;
import net.minecraft.block.BlockPackedIce;
import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C0APacketAnimation;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.potion.Potion;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovementInput;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.MovingObjectPosition.MovingObjectType;
import net.minecraft.util.Vec3i;

/** Functional V1 Scaffold; all actions use V2 resource claims. */
public final class Scaffold extends Module {
    private static Minecraft mc() {
        return Minecraft.getMinecraft();
    }
    private static final int SNAP = 4;
    private static final EnumFacing[] FACES = EnumFacing.values();
    private final ScaffoldSnapRotation snapRotation = new ScaffoldSnapRotation();
    private final ScaffoldSnapHeight snapHeight = new ScaffoldSnapHeight();
    private final ScaffoldSnapMovement snapMovement = new ScaffoldSnapMovement();
    private BlockData snapTarget;
    private boolean snapPlacementReady;
    private Object snapPlayer;
    private final java.util.concurrent.atomic.AtomicBoolean snapCorrection =
            new java.util.concurrent.atomic.AtomicBoolean();
    private record Written(Object epoch, boolean placement, boolean look, float yaw, float pitch) {}
    private final java.util.concurrent.ConcurrentLinkedQueue<Written> written =
            new java.util.concurrent.ConcurrentLinkedQueue<>();
    private volatile Object snapEpoch;
    private boolean hotbarClaimed, manualOverride;
    private BlockData plannedBlock;
    private MovementInput jumpInput;
    private static final double[] placeOffsets =
            new double[] {0.03125, 0.09375, 0.15625, 0.21875, 0.28125, 0.34375, 0.40625, 0.46875, 0.53125,
                    0.59375, 0.65625, 0.71875, 0.78125, 0.84375, 0.90625, 0.96875};
    private int rotationTick = 0;
    private int blockCount = -1;
    private float yaw = -180.0F;
    private float pitch = 0.0F;
    private boolean canRotate = false;
    /** Packet yaw is re-anchored to the camera each tick; keep steps well under AimModulo360's 320°. */
    private static final float MAX_PACKET_YAW_STEP = 200.0F;
    /** First enter tick holds the camera, the rest ease toward the aim. */
    private static final int ENTER_TICKS = 3;
    private static final int FINISH_TICKS = 4;
    private int enterTicks = 0;
    private int finishTicks = 0;
    private Object finishPlayer;
    private int towerTick = 0;
    private int towerDelay = 0;
    private int stage = 0;
    private int startY = 256;
    private boolean shouldKeepY = false;
    private boolean towering = false;
    private boolean towerSelectionActive = false;
    private int towerRestoreSlot = -1;
    private boolean towerRestoreWasIce = false;
    private EnumFacing targetFacing = null;
    public final ModeProperty rotationMode = new ModeProperty(
            "rotations", 2, new String[] {"NONE", "DEFAULT", "BACKWARDS", "SIDEWAYS", "SNAP"});
    public final ModeProperty sprintMode = new ModeProperty("sprint", 0, new String[] {"NONE", "VANILLA"});
    public final PercentProperty groundMotion = new PercentProperty("ground-motion", 100);
    public final PercentProperty airMotion = new PercentProperty("air-motion", 100);
    public final PercentProperty speedMotion = new PercentProperty("speed-motion", 100);
    public final ModeProperty tower =
            new ModeProperty("tower", 0, new String[] {"NONE", "VANILLA", "EXTRA", "TELLY"});
    public final ModeProperty keepY =
            new ModeProperty("keep-y", 0, new String[] {"NONE", "VANILLA", "EXTRA", "TELLY"});
    public final BooleanProperty keepYonPress =
            new BooleanProperty("keep-y-on-press", false, () -> this.keepY.getValue() != 0);
    public final BooleanProperty disableWhileJumpActive =
            new BooleanProperty("no-keep-y-on-jump-potion", false, () -> this.keepY.getValue() != 0);
    public final BooleanProperty tellyDiagonalSlowed =
            new BooleanProperty("telly-diagonal-slowed", true, () -> this.tower.getValue() == 3);
    public final BooleanProperty multiplace =
            new BooleanProperty("multi-place", true, () -> this.rotationMode.getValue() != SNAP);
    public final BooleanProperty safeWalk = new BooleanProperty("safe-walk", true);
    public final BooleanProperty swing = new BooleanProperty("swing", true);
    public final IntProperty switchAmount = new IntProperty("switch", 3, 0, 64);
    public final BooleanProperty avoidIceOnTower = new BooleanProperty("avoid-ice-on-tower", false);

    private boolean shouldStopSprint() {
        if (this.isTowering()) {
            return false;
        } else {
            boolean stage = this.keepY.getValue() == 1 || this.keepY.getValue() == 2;
            return (!stage || this.stage <= 0) && this.sprintMode.getValue() == 0;
        }
    }

    private boolean usable() {
        return isOperational() && mc() != null && mc().thePlayer != null && mc().theWorld != null
                && !mc().thePlayer.isDead && !mc().thePlayer.isRiding()
                && mc().playerController != null
                && Myau.gameplayAllowed(this);
    }

    /** "Unlock interactions" is on: Scaffold does not limit manual interactions while enabled. */
    private boolean manualInteractionsUnlocked() {
        return Myau.interactions().unlocksInteractions(this);
    }

    private boolean canPlace() {
        return usable() && !mc().playerController.getIsHittingBlock()
                && !Myau.packets().playerState.conflictsWith(this);
    }

    private boolean activePhysics() {
        return activeActions() && Myau.movement().owns(this);
    }

    private boolean activeActions() {
        return usable() && Myau.isCurrentPlayerUpdate(mc().thePlayer)
                && (rotationMode.getValue() == 0 || Myau.rotationState().ownsRotation(this)
                        || rotationMode.getValue() == SNAP && !snapRotation.holdsRotation()
                                && !Myau.rotationState().active());
    }

    private static boolean isIceBlock(Block block) {
        return block instanceof BlockIce || block instanceof BlockPackedIce;
    }

    private static boolean isIceBlock(ItemStack stack) {
        return stack != null && stack.getItem() instanceof ItemBlock
                && isIceBlock(((ItemBlock) stack.getItem()).getBlock());
    }

    static boolean shouldSwitch(int remaining, int threshold) {
        return remaining <= threshold;
    }

    private boolean isSelectableBlock(ItemStack stack, boolean avoidIce) {
        return ItemUtil.isBlock(stack) && stack.stackSize > 0 && (!avoidIce || !isIceBlock(stack));
    }

    private int findHotbarSlot(int currentSlot, Predicate<ItemStack> predicate, boolean includeCurrent) {
        int offset = includeCurrent ? 0 : 1;
        for (; offset < 9; offset++) {
            int hotbarSlot = (currentSlot + offset) % 9;
            ItemStack candidate = mc().thePlayer.inventory.getStackInSlot(hotbarSlot);
            if (predicate.test(candidate)) {
                return hotbarSlot;
            }
        }
        return -1;
    }

    private void selectHotbarSlot(int slot) {
        if (slot < 0) {
            return;
        }
        ItemStack candidate = mc().thePlayer.inventory.getStackInSlot(slot);
        if (!ItemUtil.isBlock(candidate)) {
            return;
        }
        if (!Myau.hotbar().select(this, slot, true))
            return;
        this.blockCount = candidate.stackSize;
    }

    private boolean isToweringForBlockSelection() {
        if (this.tower.getValue() == 0 || !mc().gameSettings.keyBindJump.isKeyDown()) {
            return false;
        }
        if (this.tower.getValue() == 3) {
            return this.towering || this.isTowering();
        }
        return this.towerTick > 0;
    }

    private void enterTowerBlockSelection() {
        this.towerRestoreSlot = mc().thePlayer.inventory.currentItem;
        ItemStack current = mc().thePlayer.inventory.getCurrentItem();
        this.towerRestoreWasIce = isIceBlock(current);

        if (this.avoidIceOnTower.getValue() && this.towerRestoreWasIce) {
            int nonIceSlot = this.findHotbarSlot(
                    this.towerRestoreSlot, stack -> this.isSelectableBlock(stack, true), false);
            this.selectHotbarSlot(nonIceSlot);
        }
    }

    private void restoreScaffoldBlockAfterTower() {
        if (this.towerRestoreSlot < 0) {
            return;
        }

        ItemStack saved = mc().thePlayer.inventory.getStackInSlot(this.towerRestoreSlot);
        if ((this.towerRestoreWasIce && isIceBlock(saved))
                || (!this.towerRestoreWasIce && ItemUtil.isBlock(saved))) {
            this.selectHotbarSlot(this.towerRestoreSlot);
            return;
        }

        if (this.towerRestoreWasIce) {
            int iceSlot = this.findHotbarSlot(this.towerRestoreSlot, Scaffold::isIceBlock, false);
            this.selectHotbarSlot(iceSlot);
        }
    }

    private void updateTowerBlockSelection(boolean towerActive) {
        if (towerActive && !this.towerSelectionActive) {
            this.enterTowerBlockSelection();
        } else if (!towerActive && this.towerSelectionActive) {
            this.restoreScaffoldBlockAfterTower();
            this.towerRestoreSlot = -1;
            this.towerRestoreWasIce = false;
        }
        this.towerSelectionActive = towerActive;
    }

    private EnumFacing getBestFacing(BlockPos blockPos1, BlockPos blockPos3) {
        double offset = 0.0;
        EnumFacing enumFacing = null;
        for (EnumFacing facing : FACES) {
            if (facing != EnumFacing.DOWN) {
                BlockPos pos = blockPos1.offset(facing);
                if (pos.getY() <= blockPos3.getY()) {
                    double distance = pos.distanceSqToCenter((double) blockPos3.getX() + 0.5,
                            (double) blockPos3.getY() + 0.5, (double) blockPos3.getZ() + 0.5);
                    if (enumFacing == null || distance < offset
                            || distance == offset && facing == EnumFacing.UP) {
                        offset = distance;
                        enumFacing = facing;
                    }
                }
            }
        }
        return enumFacing;
    }

    private BlockData getBlockData() {
        int startY = MathHelper.floor_double(mc().thePlayer.posY);
        boolean snapMode = this.rotationMode.getValue() == SNAP;
        BlockPos targetPos = new BlockPos(MathHelper.floor_double(mc().thePlayer.posX),
                snapMode
                        ? this.snapHeight.targetY(mc().thePlayer.posY)
                        : (this.stage != 0 && !this.shouldKeepY ? Math.min(startY, this.startY) : startY) - 1,
                MathHelper.floor_double(mc().thePlayer.posZ));
        if (!BlockUtil.isReplaceable(targetPos)) {
            return null;
        } else {
            ArrayList<BlockPos> positions = new ArrayList<>();
            for (int x = -4; x <= 4; x++) {
                for (int y = -4; y <= 0; y++) {
                    for (int z = -4; z <= 4; z++) {
                        BlockPos pos = targetPos.add(x, y, z);
                        if (!BlockUtil.isReplaceable(pos) && !BlockUtil.isInteractable(pos)
                                && !(mc().thePlayer.getDistance((double) pos.getX() + 0.5,
                                             (double) pos.getY() + 0.5, (double) pos.getZ() + 0.5)
                                        > (double) mc().playerController.getBlockReachDistance())
                                && (snapMode || this.stage == 0 || this.shouldKeepY
                                        || pos.getY() < this.startY)) {
                            for (EnumFacing facing : FACES) {
                                if (facing != EnumFacing.DOWN) {
                                    BlockPos blockPos = pos.offset(facing);
                                    if (BlockUtil.isReplaceable(blockPos)) {
                                        positions.add(pos);
                                        break;
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (positions.isEmpty()) {
                return null;
            } else {
                positions.sort(Comparator.comparingDouble(o
                        -> o.distanceSqToCenter((double) targetPos.getX() + 0.5,
                                (double) targetPos.getY() + 0.5, (double) targetPos.getZ() + 0.5)));
                BlockPos blockPos = positions.get(0);
                EnumFacing facing = this.getBestFacing(blockPos, targetPos);
                return facing == null ? null : new BlockData(blockPos, facing);
            }
        }
    }

    private boolean place(BlockPos support, EnumFacing face) {
        boolean manualUnlocked = manualInteractionsUnlocked();
        if (!activeActions() || !canPlace()
                || (!manualUnlocked && !Myau.combatActions().ownsUse(this))
                || (!manualUnlocked && !Myau.hotbar().select(this, mc().thePlayer.inventory.currentItem, true))
                || !ItemUtil.isBlock(mc().thePlayer.getHeldItem()) || blockCount <= 0)
            return false;
        var hit = RotationUtil.rayTrace(mc().thePlayer.rotationYaw, mc().thePlayer.rotationPitch,
                mc().playerController.getBlockReachDistance(), 1F);
        if (!matchesSnapTarget(hit, new BlockData(support, face)))
            return false;
        if (Myau.placements().place(
                    this, hit, () -> activeActions() && canPlace()
                            && (manualUnlocked || Myau.combatActions().ownsUse(this)))) {
            blockCount = Math.max(0, mc().thePlayer.getHeldItem().stackSize);
            if (swing.getValue())
                mc().thePlayer.swingItem();
            else
                mc().thePlayer.sendQueue.addToSendQueue(new C0APacketAnimation());
            return true;
        }
        return false;
    }

    private EnumFacing yawToFacing(float yaw) {
        if (yaw < -135.0F || yaw > 135.0F) {
            return EnumFacing.NORTH;
        } else if (yaw < -45.0F) {
            return EnumFacing.EAST;
        } else {
            return yaw < 45.0F ? EnumFacing.SOUTH : EnumFacing.WEST;
        }
    }

    private double distanceToEdge(EnumFacing enumFacing) {
        switch (enumFacing) {
            case NORTH:
                return mc().thePlayer.posZ - Math.floor(mc().thePlayer.posZ);
            case EAST:
                return Math.ceil(mc().thePlayer.posX) - mc().thePlayer.posX;
            case SOUTH:
                return Math.ceil(mc().thePlayer.posZ) - mc().thePlayer.posZ;
            case WEST:
            default:
                return mc().thePlayer.posX - Math.floor(mc().thePlayer.posX);
        }
    }

    private float getSpeed() {
        if (!mc().thePlayer.onGround) {
            return (float) this.airMotion.getValue() / 100.0F;
        } else {
            return MoveUtil.getSpeedLevel() > 0 ? (float) this.speedMotion.getValue() / 100.0F
                                                : (float) this.groundMotion.getValue() / 100.0F;
        }
    }

    private double getRandomOffset() {
        return 0.2155 - java.util.concurrent.ThreadLocalRandom.current().nextDouble(1.0E-4, 9.0E-4);
    }

    private float getCurrentYaw() {
        return MoveUtil.adjustYaw((Myau.rotationState().active() ? Myau.rotationState().cameraYaw()
                                                                 : mc().thePlayer.rotationYaw),
                (float) MoveUtil.getForwardValue(), (float) MoveUtil.getLeftValue());
    }

    /** One step of a linear ramp that lands exactly on {@code target} after {@code steps} ticks. */
    private static float easeAngle(float from, float target, int steps) {
        return from + MathHelper.wrapAngleTo180_float(target - from) / (float) steps;
    }

    private static float easeValue(float from, float target, int steps) {
        return from + (target - from) / (float) steps;
    }

    /** The yaw the rotation hook will put on the wire for {@code requested}. */
    private static float emittedYaw(float cameraYaw, float requested) {
        return cameraYaw + MathHelper.wrapAngleTo180_float(requested - cameraYaw);
    }

    private boolean isDiagonal(float yaw) {
        float absYaw = Math.abs(yaw % 90.0F);
        return absYaw > 20.0F && absYaw < 70.0F;
    }

    private boolean isTowering() {
        if (mc().thePlayer.onGround && MoveUtil.isForwardPressed() && !hasCollision(0, 1, 0)) {
            boolean keepY = this.keepY.getValue() == 3;
            boolean tower = this.tower.getValue() == 3;

            if (tower && mc().gameSettings.keyBindJump.isKeyDown()) {
                if (this.tellyDiagonalSlowed.getValue() && this.isDiagonal(this.getCurrentYaw())) {
                    return false;
                }
                return true;
            }

            return keepY && this.stage > 0;
        } else {
            return false;
        }
    }

    public Scaffold() {
        super("Scaffold", false);
        keepYonPress.childOf(keepY);
        disableWhileJumpActive.childOf(keepY);
        tellyDiagonalSlowed.childOf(tower);
        useClientSettings(ClientSettings.MOVEMENT_CORRECTION);
    }

    /** This module's Movement correction policy; off keeps physics on the camera yaw. */
    private boolean movementCorrection() {
        return InteractionManager.effective(ClientSettings.MOVEMENT_CORRECTION, this);
    }

    private boolean hasCollision(double x, double y, double z) {
        return !mc().theWorld
                        .getCollidingBoundingBoxes(
                                mc().thePlayer, mc().thePlayer.getEntityBoundingBox().offset(x, y, z))
                        .isEmpty();
    }

    private void resetSnapRotation() {
        this.snapRotation.reset();
        this.snapHeight.reset();
        this.snapMovement.reset();
        this.snapTarget = null;
        this.snapPlacementReady = false;
        this.snapPlayer = mc() == null ? null : mc().thePlayer;
        snapEpoch = null;
        written.clear();
    }

    private void applySnapRotation(UpdateEvent event) {
        this.yaw = this.snapRotation.yaw();
        this.pitch = this.snapRotation.pitch();
        event.requestRotation(this, this.yaw, this.pitch, 3);
        // Snap physics is calculated with the packet yaw; movement correction only controls whether
        // the user's keys are remapped to that yaw.
        event.requestMovementYaw(this,
                Myau.movement().owns(this) ? this.yaw : mc().thePlayer.rotationYaw);
    }

    private boolean matchesSnapTarget(MovingObjectPosition hit, BlockData target) {
        return target != null && hit != null && hit.typeOfHit == MovingObjectType.BLOCK
                && target.blockPos().equals(hit.getBlockPos()) && target.facing() == hit.sideHit
                && BlockUtil.isReplaceable(target.blockPos().offset(target.facing()))
                && !BlockUtil.isInteractable(target.blockPos());
    }

    private float[] findSnapAim(BlockData target, float reportedYaw, boolean pitchOnly) {
        Block block = mc().theWorld.getBlockState(target.blockPos()).getBlock();
        block.setBlockBoundsBasedOnState(mc().theWorld, target.blockPos());
        if (pitchOnly) {
            return this.snapRotation.findPitch(target.blockPos(), target.facing(),
                    block.getSelectedBoundingBox(mc().theWorld, target.blockPos()),
                    mc().thePlayer.getPositionEyes(1.0F),
                    (yaw, pitch)
                            -> RotationUtil.rayTrace(
                                    yaw, pitch, mc().playerController.getBlockReachDistance(), 1.0F));
        }
        return this.snapRotation.findAim(target.blockPos(), target.facing(),
                block.getSelectedBoundingBox(mc().theWorld, target.blockPos()),
                mc().thePlayer.getPositionEyes(1.0F), reportedYaw,
                (yaw, pitch)
                        -> RotationUtil.rayTrace(
                                yaw, pitch, mc().playerController.getBlockReachDistance(), 1.0F));
    }

    private void updateSnapRotation(UpdateEvent event) {
        this.snapRotation.initialize(event.getYaw(), event.getPitch());
        if (this.snapRotation.phase() == ScaffoldSnapRotation.Phase.HOLD) {
            this.applySnapRotation(event);
            return;
        }
        if (this.snapRotation.phase() == ScaffoldSnapRotation.Phase.RETURN)
            return;
        if (!ItemUtil.isBlock(mc().thePlayer.getHeldItem()) || this.blockCount <= 0
                || mc().thePlayer.isRiding() || mc().thePlayer.isDead) {
            this.snapRotation.cancelAim();
            this.snapTarget = null;
            return;
        }
        if (this.snapRotation.phase() == ScaffoldSnapRotation.Phase.IDLE) {
            BlockData target = this.targetFacing == null || this.snapHeight.isLocked()
                    ? this.getBlockData()
                    : new BlockData(new BlockPos(mc().thePlayer.posX, mc().thePlayer.posY - 1.0D,
                                            mc().thePlayer.posZ),
                              this.targetFacing);
            this.targetFacing = null;
            this.snapTarget = null;
            if (target == null)
                return;
            float[] aim = this.findSnapAim(target, event.getYaw(), false);
            if (aim == null)
                return;
            this.snapTarget = target;
            this.snapRotation.aim(aim[0], aim[1]);
        }
        MovingObjectPosition hit = RotationUtil.rayTrace(this.snapRotation.yaw(), this.snapRotation.pitch(),
                mc().playerController.getBlockReachDistance(), 1.0F);
        if (!this.matchesSnapTarget(hit, this.snapTarget)) {
            this.snapRotation.cancelAim();
            this.snapTarget = null;
            return;
        }
        this.applySnapRotation(event);
        this.snapPlacementReady = this.snapRotation.canPlace();
    }

    @EventTarget(Priority.LOWEST)
    public void onWalking(PlayerUpdateEvent event) {
        if (!activeActions() || rotationMode.getValue() != SNAP || snapTarget == null
                || snapRotation.phase() != ScaffoldSnapRotation.Phase.AIM)
            return;
        float[] aim = findSnapAim(snapTarget, snapRotation.yaw(), true);
        if (aim == null) {
            snapRotation.cancelAim();
            return;
        }
        snapRotation.retargetPitch(aim[1]);
        Myau.rotationState().refinePitch(this, snapRotation.pitch());
    }

    @EventTarget
    public void onPacketWrite(PacketWriteEvent event) {
        Object epoch = snapEpoch;
        if (epoch == null)
            return;
        if (event.packet() instanceof C03PacketPlayer packet)
            written.add(new Written(epoch, false, packet.getRotating(), packet.getYaw(), packet.getPitch()));
        else if (event.packet() instanceof C08PacketPlayerBlockPlacement packet
                && packet.getPlacedBlockDirection() != 255)
            written.add(new Written(epoch, true, false, 0, 0));
    }

    @EventTarget
    public void onArrival(PacketArrivalEvent event) {
        if (event.getPacket() instanceof S08PacketPlayerPosLook)
            snapCorrection.set(true);
    }

    private void drainWrites() {
        for (Written next; (next = written.poll()) != null;) {
            if (next.epoch() != snapEpoch)
                continue;
            if (next.placement())
                snapRotation.onPlacementPacket();
            else
                snapRotation.onMovement(next.look(), next.yaw(), next.pitch());
        }
    }

    @EventTarget(Priority.LOWEST)
    public void onUpdate(UpdateEvent event) {
        if (event.getType() != EventType.PRE)
            return;
        if (!isOperational()) {
            advanceFinish(event);
            return;
        }
        releaseInput();
        if (manualOverride)
            return;
        if (hotbarClaimed && !Myau.hotbar().owns(this)) {
            suspend();
            manualOverride = true;
            return;
        }
        plannedBlock = null;
        snapPlacementReady = false;
        if (!usable() || !canPlace()) {
            suspend();
            return;
        }
        boolean manualUnlocked = manualInteractionsUnlocked();
        if (!manualUnlocked
                && (!Myau.combatActions().claimAttack(this)
                        || !Myau.combatActions().claimUse(this)
                        || !Myau.hotbar().select(this, mc().thePlayer.inventory.currentItem, true))) {
            suspend();
            return;
        }
        hotbarClaimed = !manualUnlocked;
        // Movement modules claim in PRE first; placement and rotation do not require physics ownership.
        boolean ownsMovement = !mc().thePlayer.capabilities.isFlying && Myau.movement().claim(this);
        if (!ownsMovement) {
            towerTick = towerDelay = 0;
            towering = false;
            targetFacing = null;
        }
        {
            if (this.rotationMode.getValue() != SNAP || snapCorrection.getAndSet(false)
                    || this.snapPlayer != mc().thePlayer)
                this.resetSnapRotation();
            if (rotationMode.getValue() == SNAP && snapEpoch == null)
                snapEpoch = new Object();
            drainWrites();
            if (this.rotationMode.getValue() == SNAP) {
                this.snapHeight.update(mc().thePlayer.posY, mc().thePlayer.onGround,
                        this.keepY.getValue() != 0
                                && (!this.keepYonPress.getValue()
                                        || KeyBindUtil.isKeyDown(
                                                mc().gameSettings.keyBindUseItem.getKeyCode()))
                                && (!this.disableWhileJumpActive.getValue()
                                        || !mc().thePlayer.isPotionActive(Potion.jump)));
            }
            if (this.rotationTick > 0) {
                this.rotationTick--;
            }
            if (mc().thePlayer.onGround) {
                if (this.stage > 0) {
                    this.stage--;
                }
                if (this.stage < 0) {
                    this.stage++;
                }
                if (this.stage == 0 && this.keepY.getValue() != 0
                        && (!(Boolean) this.keepYonPress.getValue()
                                || KeyBindUtil.isKeyDown(
                                        mc().gameSettings.keyBindUseItem.getKeyCode()))
                        && (!this.disableWhileJumpActive.getValue()
                                || !mc().thePlayer.isPotionActive(Potion.jump))
                        && !mc().gameSettings.keyBindJump.isKeyDown()) {
                    this.stage = 1;
                }
                this.startY = this.shouldKeepY ? this.startY : MathHelper.floor_double(mc().thePlayer.posY);
                this.shouldKeepY = false;
                this.towering = false;
            }
            boolean towerActive = Myau.movement().owns(this) && this.isToweringForBlockSelection();
            this.updateTowerBlockSelection(towerActive);
            if (this.canPlace()) {
                ItemStack stack = mc().thePlayer.getHeldItem();
                int count = ItemUtil.isBlock(stack) ? stack.stackSize : 0;
                boolean avoidIce = this.towerSelectionActive && this.avoidIceOnTower.getValue();
                Predicate<ItemStack> selectable = candidate -> this.isSelectableBlock(candidate, avoidIce);
                boolean wasUninitialized = this.blockCount < 0;
                this.blockCount = wasUninitialized ? count : Math.min(this.blockCount, count);
                if (manualUnlocked) {
                    // Unlocked: the player keeps manual control of the hotbar; Scaffold only places.
                    this.blockCount = Math.max(this.blockCount, 0);
                } else if (wasUninitialized || shouldSwitch(this.blockCount, this.switchAmount.getValue())) {
                    int currentSlot = mc().thePlayer.inventory.currentItem;
                    boolean currentIsSelectable = selectable.test(stack);
                    if (!currentIsSelectable || shouldSwitch(this.blockCount, this.switchAmount.getValue())) {
                        int nextSlot = this.findHotbarSlot(currentSlot, selectable, false);
                        if (nextSlot < 0 && !ItemUtil.isBlock(stack)) {
                            nextSlot = this.findHotbarSlot(
                                    currentSlot, candidate -> ItemUtil.isBlock(candidate), false);
                        }
                        this.selectHotbarSlot(nextSlot);
                    }
                }
                if (this.rotationMode.getValue() == SNAP) {
                    this.updateSnapRotation(event);
                    return;
                }
                float currentYaw = this.getCurrentYaw();
                float yawDiffTo180 = RotationUtil.wrapAngleDiff(currentYaw - 180.0F, event.getYaw());
                float diagonalYaw = this.isDiagonal(currentYaw)
                        ? yawDiffTo180
                        : RotationUtil.wrapAngleDiff(currentYaw
                                          - 135.0F * ((currentYaw + 180.0F) % 90.0F < 45.0F ? 1.0F : -1.0F),
                                  event.getYaw());
                if (!this.canRotate) {
                    switch (this.rotationMode.getValue()) {
                        case 1:
                            if (this.yaw == -180.0F && this.pitch == 0.0F) {
                                this.yaw = RotationUtil.quantizeAngle(diagonalYaw);
                                this.pitch = RotationUtil.quantizeAngle(85.0F);
                            } else {
                                this.yaw = RotationUtil.quantizeAngle(diagonalYaw);
                            }
                            break;
                        case 2:
                            if (this.yaw == -180.0F && this.pitch == 0.0F) {
                                this.yaw = RotationUtil.quantizeAngle(yawDiffTo180);
                                this.pitch = RotationUtil.quantizeAngle(85.0F);
                            } else {
                                this.yaw = RotationUtil.quantizeAngle(yawDiffTo180);
                            }
                            break;
                        case 3:
                            if (this.yaw == -180.0F && this.pitch == 0.0F) {
                                this.yaw = RotationUtil.quantizeAngle(diagonalYaw);
                                this.pitch = RotationUtil.quantizeAngle(85.0F);
                            } else {
                                this.yaw = RotationUtil.quantizeAngle(diagonalYaw);
                            }
                    }
                }
                BlockData blockData = this.getBlockData();
                if (blockData != null) {
                    double[] x = placeOffsets;
                    double[] y = placeOffsets;
                    double[] z = placeOffsets;
                    switch (blockData.facing()) {
                        case NORTH:
                            z = new double[] {0.0};
                            break;
                        case EAST:
                            x = new double[] {1.0};
                            break;
                        case SOUTH:
                            z = new double[] {1.0};
                            break;
                        case WEST:
                            x = new double[] {0.0};
                            break;
                        case DOWN:
                            y = new double[] {0.0};
                            break;
                        case UP:
                            y = new double[] {1.0};
                    }
                    float bestYaw = -180.0F;
                    float bestPitch = 0.0F;
                    float bestDiff = 0.0F;
                    for (double dx : x) {
                        for (double dy : y) {
                            for (double dz : z) {
                                double relX = (double) blockData.blockPos().getX() + dx - mc().thePlayer.posX;
                                double relY = (double) blockData.blockPos().getY() + dy - mc().thePlayer.posY
                                        - (double) mc().thePlayer.getEyeHeight();
                                double relZ = (double) blockData.blockPos().getZ() + dz - mc().thePlayer.posZ;
                                float baseYaw = RotationUtil.wrapAngleDiff(this.yaw, event.getYaw());
                                float[] rotations =
                                        RotationUtil.getRotationsTo(relX, relY, relZ, baseYaw, this.pitch);
                                MovingObjectPosition mop = RotationUtil.rayTrace(rotations[0], rotations[1],
                                        mc().playerController.getBlockReachDistance(), 1.0F);
                                if (mop != null && mop.typeOfHit == MovingObjectType.BLOCK
                                        && mop.getBlockPos().equals(blockData.blockPos())
                                        && mop.sideHit == blockData.facing()) {
                                    float totalDiff = Math.abs(rotations[0] - baseYaw)
                                            + Math.abs(rotations[1] - this.pitch);
                                    if (bestYaw == -180.0F && bestPitch == 0.0F || totalDiff < bestDiff) {
                                        bestYaw = rotations[0];
                                        bestPitch = rotations[1];
                                        bestDiff = totalDiff;
                                    }
                                }
                            }
                        }
                    }
                    if (bestYaw != -180.0F || bestPitch != 0.0F) {
                        this.yaw = bestYaw;
                        this.pitch = bestPitch;
                        this.canRotate = true;
                    }
                }
                if (this.canRotate && MoveUtil.isForwardPressed()
                        && Math.abs(MathHelper.wrapAngleTo180_float(yawDiffTo180 - this.yaw)) < 90.0F) {
                    switch (this.rotationMode.getValue()) {
                        case 2:
                            this.yaw = RotationUtil.quantizeAngle(yawDiffTo180);
                            break;
                        case 3:
                            this.yaw = RotationUtil.quantizeAngle(diagonalYaw);
                    }
                }
                if (this.rotationMode.getValue() != 0) {
                    float targetYaw = this.yaw;
                    float targetPitch = this.pitch;
                    if (this.towering
                            && (mc().thePlayer.motionY > 0.0
                                    || mc().thePlayer.posY > (double) (this.startY + 1))) {
                        float yawDiff = MathHelper.wrapAngleTo180_float(this.yaw - event.getYaw());
                        float tolerance = this.rotationTick >= 2
                                ? java.util.concurrent.ThreadLocalRandom.current().nextFloat(90.0F, 95.0F)
                                : java.util.concurrent.ThreadLocalRandom.current().nextFloat(30.0F, 35.0F);
                        if (Math.abs(yawDiff) > tolerance) {
                            float clampedYaw = RotationUtil.clampAngle(yawDiff, tolerance);
                            targetYaw = RotationUtil.quantizeAngle(event.getYaw() + clampedYaw);
                            this.rotationTick = Math.max(this.rotationTick, 1);
                        }
                    }
                    if (Myau.movement().owns(this) && this.isTowering()) {
                        float yawDelta =
                                MathHelper.wrapAngleTo180_float(mc().thePlayer.rotationYaw - event.getYaw());
                        targetYaw = RotationUtil.quantizeAngle(event.getYaw()
                                + yawDelta
                                        * java.util.concurrent.ThreadLocalRandom.current().nextFloat(
                                                0.98F, 0.99F));
                        targetPitch = RotationUtil.quantizeAngle(
                                java.util.concurrent.ThreadLocalRandom.current().nextFloat(30.0F, 80.0F));
                        this.rotationTick = 3;
                        this.towering = true;
                    }
                    if (this.enterTicks > 0) {
                        float progress = (float) (ENTER_TICKS + 1 - this.enterTicks) / (float) ENTER_TICKS;
                        targetYaw = event.getYaw()
                                + MathHelper.wrapAngleTo180_float(targetYaw - event.getYaw()) * progress;
                        targetPitch = event.getPitch() + (targetPitch - event.getPitch()) * progress;
                        this.enterTicks--;
                    }
                    if (Math.abs(emittedYaw(mc().thePlayer.rotationYaw, targetYaw) - event.getYaw())
                            > MAX_PACKET_YAW_STEP) {
                        // The aim sits across the ±180° representative cut. Let the camera go out for one
                        // tick so the next aim packet is only ~180° away instead of ~360°.
                        targetYaw = mc().thePlayer.rotationYaw;
                    }
                    event.requestRotation(this, targetYaw, targetPitch, 3);
                    // Movement correction moves the player along the yaw the packet reports, so a re-anchored
                    // packet must carry into physics as well.
                    if (movementCorrection() && Myau.movement().owns(this))
                        event.requestMovementYaw(this, targetYaw);
                }
                plannedBlock = blockData;
            } else if (this.rotationMode.getValue() == SNAP) {
                this.snapRotation.cancelAim();
                if (this.snapRotation.holdsRotation())
                    this.applySnapRotation(event);
            }
        }
    }

    @EventTarget(Priority.HIGHEST)
    public void onAction(PlayerActionEvent event) {
        if (!isOperational() || manualOverride)
            return;
        boolean manualUnlocked = manualInteractionsUnlocked();
        if (!activeActions() || !canPlace()
                || (!manualUnlocked && !Myau.combatActions().ownsAttack(this))
                || (!manualUnlocked && !Myau.combatActions().ownsUse(this))) {
            suspend();
            return;
        }
        if (activePhysics()) {
            Myau.movement().policy(
                    this, rotationMode.getValue() != SNAP && safeWalk.getValue(), shouldStopSprint());
            if (Myau.movement().blocksSprint())
                mc().thePlayer.setSprinting(false);
        }
        {
            if (rotationMode.getValue() == SNAP) {
                if (!snapPlacementReady || !snapRotation.canPlace()
                        || !snapRotation.matches(mc().thePlayer.rotationYaw, mc().thePlayer.rotationPitch))
                    return;
                snapPlacementReady = false;
                var hit = RotationUtil.rayTrace(mc().thePlayer.rotationYaw, mc().thePlayer.rotationPitch,
                        mc().playerController.getBlockReachDistance(), 1F);
                if (!matchesSnapTarget(hit, snapTarget)) {
                    snapRotation.cancelAim();
                    return;
                }
                snapRotation.placementAttempt();
                place(snapTarget.blockPos(), snapTarget.facing());
            } else
                placeLegacy();
        }
    }

    private void placeLegacy() {
        if (rotationTick <= 0) {
            BlockData target = plannedBlock;
            int attempts = multiplace.getValue() ? 4 : 1;
            for (int i = 0; i < attempts && target != null; i++) {
                if (!place(target.blockPos(), target.facing()))
                    break;
                target = getBlockData();
            }
        }
        if (targetFacing != null) {
            if (rotationTick <= 0)
                place(new BlockPos(mc().thePlayer.posX, mc().thePlayer.posY - 1, mc().thePlayer.posZ),
                        targetFacing);
            targetFacing = null;
        } else if (keepY.getValue() == 2 && stage > 0 && !mc().thePlayer.onGround
                && MathHelper.floor_double(mc().thePlayer.posY + mc().thePlayer.motionY) <= startY
                && mc().thePlayer.posY > startY + 1) {
            shouldKeepY = true;
            BlockData target = getBlockData();
            if (target != null && rotationTick <= 0)
                place(target.blockPos(), target.facing());
        }
    }

    @EventTarget
    public void onStrafe(StrafeEvent event) {
        if (activePhysics()) {
            if (!mc().thePlayer.isCollidedHorizontally && mc().thePlayer.hurtTime <= 5
                    && !mc().thePlayer.isPotionActive(Potion.jump)
                    && mc().gameSettings.keyBindJump.isKeyDown()
                    && ItemUtil.isBlock(mc().thePlayer.getHeldItem())) {
                int yState = (int) (mc().thePlayer.posY % 1.0 * 100.0);

                switch (this.tower.getValue()) {
                    case 1:
                        switch (this.towerTick) {
                            case 0:
                                if (mc().thePlayer.onGround) {
                                    this.towerTick = 1;
                                    mc().thePlayer.motionY = -0.0784000015258789;
                                }
                                return;
                            case 1:
                                if (yState == 0 && hasCollision(0, -1, 0)) {
                                    this.startY = MathHelper.floor_double(mc().thePlayer.posY);
                                    this.towerTick = 2;
                                    mc().thePlayer.motionY = 0.42F;
                                    if (MoveUtil.isForwardPressed()) {
                                        MoveUtil.setSpeed(MoveUtil.getSpeed(), MoveUtil.getMoveYaw());
                                    } else {
                                        MoveUtil.setSpeed(0.0);
                                        event.setForward(0.0F);
                                        event.setStrafe(0.0F);
                                    }
                                    return;
                                } else {
                                    this.towerTick = 0;
                                    return;
                                }
                            case 2:
                                this.towerTick = 3;
                                mc().thePlayer.motionY = 0.75 - mc().thePlayer.posY % 1.0;
                                return;
                            case 3:
                                this.towerTick = 1;
                                mc().thePlayer.motionY = 1.0 - mc().thePlayer.posY % 1.0;
                                return;
                            default:
                                this.towerTick = 0;
                                return;
                        }
                    case 2:
                        switch (this.towerTick) {
                            case 0:
                                if (mc().thePlayer.onGround) {
                                    this.towerTick = 1;
                                    mc().thePlayer.motionY = -0.0784000015258789;
                                }
                                return;
                            case 1:
                                if (yState == 0 && hasCollision(0, -1, 0)) {
                                    this.startY = MathHelper.floor_double(mc().thePlayer.posY);
                                    if (!MoveUtil.isForwardPressed()) {
                                        this.towerDelay = 2;
                                        MoveUtil.setSpeed(0.0);
                                        event.setForward(0.0F);
                                        event.setStrafe(0.0F);
                                        EnumFacing facing = this.yawToFacing(
                                                MathHelper.wrapAngleTo180_float(this.yaw - 180.0F));
                                        double distance = this.distanceToEdge(facing);
                                        if (distance > 0.1) {
                                            if (mc().thePlayer.onGround) {
                                                Vec3i directionVec = facing.getDirectionVec();
                                                double offset =
                                                        Math.min(this.getRandomOffset(), distance - 0.05);
                                                double jitter =
                                                        java.util.concurrent.ThreadLocalRandom.current()
                                                                .nextDouble(0.02, 0.03);
                                                AxisAlignedBB nextBox =
                                                        mc().thePlayer.getEntityBoundingBox().offset(
                                                                (double) directionVec.getX()
                                                                        * (offset - jitter),
                                                                0.0,
                                                                (double) directionVec.getZ()
                                                                        * (offset - jitter));
                                                if (mc().theWorld
                                                                .getCollidingBoundingBoxes(
                                                                        mc().thePlayer, nextBox)
                                                                .isEmpty()) {
                                                    mc().thePlayer.motionY = -0.0784000015258789;
                                                    mc().thePlayer.setPosition(nextBox.minX
                                                                    + (nextBox.maxX - nextBox.minX) / 2.0,
                                                            nextBox.minY,
                                                            nextBox.minZ
                                                                    + (nextBox.maxZ - nextBox.minZ) / 2.0);
                                                }
                                                return;
                                            }
                                        } else {
                                            this.towerTick = 2;
                                            this.targetFacing = facing;
                                            mc().thePlayer.motionY = 0.42F;
                                        }
                                        return;
                                    } else {
                                        this.towerTick = 2;
                                        this.towerDelay++;
                                        mc().thePlayer.motionY = 0.42F;
                                        MoveUtil.setSpeed(MoveUtil.getSpeed(), MoveUtil.getMoveYaw());
                                        return;
                                    }
                                } else {
                                    this.towerTick = 0;
                                    this.towerDelay = 0;
                                    return;
                                }
                            case 2:
                                this.towerTick = 3;
                                mc().thePlayer.motionY = mc().thePlayer.motionY
                                        - java.util.concurrent.ThreadLocalRandom.current().nextDouble(
                                                0.00101, 0.00109);
                                return;
                            case 3:
                                if (this.towerDelay >= 4) {
                                    this.towerTick = 4;
                                    this.towerDelay = 0;
                                } else {
                                    this.towerTick = 1;
                                    mc().thePlayer.motionY = 1.0 - mc().thePlayer.posY % 1.0;
                                }
                                return;
                            case 4:
                                this.towerTick = 5;
                                return;
                            case 5:
                                if (!hasCollision(0, -1, 0)) {
                                    this.towerTick = 0;
                                } else {
                                    this.towerTick = 1;
                                    mc().thePlayer.motionY -= 0.08;
                                    mc().thePlayer.motionY *= 0.98F;
                                    mc().thePlayer.motionY -= 0.08;
                                    mc().thePlayer.motionY *= 0.98F;
                                }
                                return;
                            default:
                                this.towerTick = 0;
                                this.towerDelay = 0;
                                return;
                        }
                    case 3:
                        if (this.tellyDiagonalSlowed.getValue() && this.isDiagonal(this.getCurrentYaw())) {
                            this.towerTick = 0;
                            this.towerDelay = 0;
                            return;
                        }
                        this.towerTick = 0;
                        this.towerDelay = 0;
                        return;
                    default:
                        this.towerTick = 0;
                        this.towerDelay = 0;
                }
            } else {
                this.towerTick = 0;
                this.towerDelay = 0;
            }
        }
    }

    @EventTarget(Priority.LOW)
    public void onMoveInput(MoveInputEvent event) {
        if (!isOperational()) {
            if (movementCorrection() && Myau.rotationState().ownsRotation(this)
                    && (Myau.movement().owner() == null || Myau.movement().owns(this))
                    && Myau.isCurrentPlayerUpdate(mc().thePlayer)) {
                MoveUtil.fixStrafe(Myau.rotationState().serverYaw(), this);
            }
            return;
        }
        if (!activePhysics())
            return;
        if (movementCorrection() && Myau.rotationState().ownsRotation(this) && MoveUtil.isForwardPressed())
            MoveUtil.fixStrafe(Myau.rotationState().serverYaw(), this);
        if (mc().thePlayer.onGround && stage > 0 && MoveUtil.isForwardPressed()
                && !mc().thePlayer.movementInput.jump
                && Myau.inputs().available(this, mc().gameSettings.keyBindJump)) {
            jumpInput = mc().thePlayer.movementInput;
            jumpInput.jump = true;
        }
        if (rotationMode.getValue() == SNAP) {
            snapMovement.protectEdge(mc().thePlayer.movementInput,
                    safeWalk.getValue() && mc().thePlayer.onGround && mc().thePlayer.motionY <= 0
                            && Myau.inputs().available(this, mc().gameSettings.keyBindSneak),
                    Myau.rotationState().movementYaw(mc().thePlayer.rotationYaw), mc().thePlayer.motionX,
                    mc().thePlayer.motionZ, mc().thePlayer.getAIMoveSpeed(),
                    (x, z) -> !hasCollision(x, -1, z));
            if (snapMovement.ownsInput())
                Myau.inputs().hold(this, mc().gameSettings.keyBindSneak);
        }
    }

    @EventTarget
    public void onPhysics(PlayerPhysicsEvent event) {
        if (!activePhysics())
            return;
        float speed = getSpeed();
        if (speed != 1F) {
            var input = mc().thePlayer.movementInput;
            if (input.moveForward != 0 && input.moveStrafe != 0) {
                input.moveForward /= (float) Math.sqrt(2);
                input.moveStrafe /= (float) Math.sqrt(2);
            }
            input.moveForward *= speed;
            input.moveStrafe *= speed;
        }
    }

    @EventTarget
    public void onLeftClick(LeftClickMouseEvent event) {
        if (usable() && !manualOverride && !manualInteractionsUnlocked()) {
            event.setCancelled(true);
        }
    }

    @EventTarget
    public void onRightClick(RightClickMouseEvent event) {
        if (usable() && !manualOverride && !manualInteractionsUnlocked()) {
            event.setCancelled(true);
        }
    }

    @EventTarget
    public void onHitBlock(HitBlockEvent event) {
        if (usable() && !manualOverride && !manualInteractionsUnlocked()) {
            event.setCancelled(true);
        }
    }

    @EventTarget
    public void onInputReset(InputResetEvent event) {
        if (isOperational() && !manualOverride) suspend();
    }

    private void releaseInput() {
        if (Myau.inputs() == null)
            return;
        Myau.inputs().releaseOwner(this);
        if (jumpInput != null && jumpInput.jump && mc() != null && mc().gameSettings != null)
            jumpInput.jump = mc().gameSettings.keyBindJump.isKeyDown();
        jumpInput = null;
    }

    private void suspend() {
        releaseInput();
        Myau.releaseOwner(this);
        resetState();
    }

    /** A disabled module still finishes its return so the last packet does not drop the aim mid-turn. */
    private void advanceFinish(UpdateEvent event) {
        if (this.finishTicks <= 0)
            return;
        var player = mc() == null ? null : mc().thePlayer;
        if (player == null || player != this.finishPlayer || player.isDead || player.isRiding()
                || this.rotationMode.getValue() == 0) {
            this.finishTicks = 0;
            this.finishPlayer = null;
            return;
        }
        float cameraYaw = player.rotationYaw;
        float yaw = easeAngle(event.getYaw(), cameraYaw, this.finishTicks);
        float pitch = easeValue(event.getPitch(),
                MathHelper.clamp_float(player.rotationPitch, -90.0F, 90.0F), this.finishTicks);
        if (!event.requestRotation(this, yaw, pitch, 0)) {
            // Another owner claimed the rotation; its angles replace ours, so there is nothing to unwind.
            this.finishTicks = 0;
            this.finishPlayer = null;
            return;
        }
        event.requestMovementYaw(this,
                movementCorrection()
                                && (Myau.movement().owner() == null || Myau.movement().owns(this))
                        ? yaw : cameraYaw);
        this.finishTicks--;
    }

    private void resetState() {
        resetSnapRotation();
        hotbarClaimed = manualOverride = false;
        plannedBlock = null;
        blockCount = -1;
        rotationTick = 3;
        yaw = -180F;
        pitch = 0F;
        canRotate = false;
        towerTick = towerDelay = stage = 0;
        startY = 256;
        shouldKeepY = towering = towerSelectionActive = towerRestoreWasIce = false;
        towerRestoreSlot = -1;
        targetFacing = null;
    }

    @Override
    public void onEnabled() {
        this.finishTicks = 0;
        this.finishPlayer = null;
        this.enterTicks =
                this.rotationMode.getValue() != 0 && this.rotationMode.getValue() != SNAP ? ENTER_TICKS + 1 : 0;
        resetState();
    }
    @Override
    public void onDisabled() {
        releaseInput();
        this.enterTicks = 0;
        boolean finish = this.rotationMode.getValue() != 0 && this.rotationMode.getValue() != SNAP
                && mc() != null && mc().thePlayer != null && !mc().thePlayer.isDead
                && !mc().thePlayer.isRiding();
        this.finishTicks = finish ? FINISH_TICKS : 0;
        this.finishPlayer = finish ? mc().thePlayer : null;
        if (finish && !isEnabled()) Myau.preserveHeadPoseOnRelease(this);
        resetState();
    }

    /** Session teardown must not carry a return rotation into the next world. */
    @Override
    public void resetSession() {
        super.resetSession();
        this.enterTicks = 0;
        this.finishTicks = 0;
        this.finishPlayer = null;
    }

    public record BlockData(BlockPos blockPos, EnumFacing facing) {}
}
