package myau.module.modules.combat;

import myau.Myau;
import myau.config.ClientSettings;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.FrameEvent;
import myau.events.MoveInputEvent;
import myau.events.PlayerActionEvent;
import myau.events.TickEvent;
import myau.events.UpdateEvent;
import myau.management.TargetManager;
import myau.module.Module;
import myau.property.properties.BooleanProperty;
import myau.property.properties.FloatProperty;
import myau.property.properties.ModeProperty;
import myau.property.properties.PercentProperty;
import myau.util.ItemUtil;
import myau.util.KeyBindUtil;
import myau.util.MoveUtil;
import myau.util.math.AimNoise;
import myau.util.math.RotationMath;
import myau.util.math.RotationRandom;
import myau.platform.Mouse;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition.MovingObjectType;
import net.minecraft.util.Vec3;

/** Functional port of Slinky's four-mode Aim Assist. */
public final class AimAssist extends Module {
    private static Minecraft mc() {
        return Minecraft.getMinecraft();
    }

    private final RotationRandom random = RotationRandom.SHARED;
    private final RotationRandom.Smooth pitchDamping = new RotationRandom.Smooth();
    private final RotationRandom.Smooth pitchNoise = new RotationRandom.Smooth();
    private final RotationRandom.Smooth horizontalFactor = new RotationRandom.Smooth();
    private final RotationRandom.Smooth verticalFactor = new RotationRandom.Smooth();
    private final RotationRandom.Smooth speedFactor = new RotationRandom.Smooth();
    private EntityPlayer target;
    private Vec3 previousAim = new Vec3(0, 0, 0);
    private Vec3 currentAim = previousAim;
    private boolean targetActive;
    private boolean silent;
    private int graceTicks;
    private long tieCounter;
    private float silentServerYaw;
    private float silentServerPitch;
    private float yawResidual;
    private float pitchResidual;
    private boolean silentInitialized;
    private boolean blockedByOtherRotation;
    private int lastMode = -1;

    public final ModeProperty mode = new ModeProperty("mode", 0,
            new String[] {"Regular", "Linear", "Lock-on", "Silent"});
    public final FloatProperty hSpeed = new FloatProperty("horizontal-speed", 15F, 0F, 30F,
            () -> mode.getValue() != 2);
    public final FloatProperty vSpeed = new FloatProperty("vertical-speed", 0F, 0F, 30F,
            () -> mode.getValue() != 2);
    public final BooleanProperty lockOnVertical = new BooleanProperty("lock_on_vertical", false,
            () -> mode.getValue() == 2);
    public final BooleanProperty movementCorrectionOption = new BooleanProperty("movement-correction", true);
    public final BooleanProperty silentIgnoreManualAim = new BooleanProperty("silent_ignore_manual_aim", false,
            () -> mode.getValue() == 3);
    public final FloatProperty predict = new FloatProperty("predict", 0F, 0F, 1F);
    public final PercentProperty aimRandomization = new PercentProperty("aim_randomization", 50);
    public final PercentProperty horHitboxCorrect = new PercentProperty("hor_hitbox_correct", 0);
    public final PercentProperty verHitboxCorrect = new PercentProperty("ver_hitbox_correct", 100);
    public final ModeProperty modeTarget = new ModeProperty("mode_target", 0,
            new String[] {"Single", "Switch"});
    public final ModeProperty sortBy = new ModeProperty("sort_by", 0,
            new String[] {"Distance", "Health", "HurtTime", "AimAngle"},
            () -> modeTarget.getValue() == 1);
    public final BooleanProperty allowExceedFov = new BooleanProperty("allow_exceed_fov", false,
            () -> modeTarget.getValue() == 0);
    public final FloatProperty rangeMin = new FloatProperty("range-min", 1F, 0F, 10F);
    public final FloatProperty rangeMax = new FloatProperty("range-max", 4F, 0F, 10F);
    public final FloatProperty fovMin = new FloatProperty("fov-min", 4F, 0F, 180F);
    public final FloatProperty fovMax = new FloatProperty("fov-max", 60F, 0F, 180F);
    public final BooleanProperty requireSprint = new BooleanProperty("require_sprint", false,
            () -> mode.getValue() != 3);
    public final BooleanProperty requireMousePressed = new BooleanProperty("require_mouse_pressed", false);
    public final BooleanProperty requireMouseMoved = new BooleanProperty("require_mouse_moved", false);
    public final BooleanProperty disableOnBlockBreak = new BooleanProperty("disable_on_block_break", false);
    /** Retains the old Java field name while using the upstream persisted setting key. */
    public final BooleanProperty weaponOnly = new BooleanProperty("require_weapon", false);
    public final BooleanProperty allowTools = new BooleanProperty("allow-tools", false,
            weaponOnly::getValue);
    public final BooleanProperty ignoreInvis = new BooleanProperty("ignore_invis", true);
    public final BooleanProperty requireLineOfSight = new BooleanProperty("require_line_of_sight", true);

    public AimAssist() {
        super("AimAssist", false);
        useClientSettings(ClientSettings.TARGET_PLAYERS, ClientSettings.TEAMMATES,
                ClientSettings.NPC_DETECTION);
        movementCorrectionOption.setDisplayName("Movement Correction");
    }

    @Override
    public void onEnabled() {
        clearTarget();
        silent = false;
        graceTicks = 0;
        silentInitialized = false;
        yawResidual = pitchResidual = 0;
        lastMode = mode.getValue();
        blockedByOtherRotation = false;
    }

    @Override
    public void onDisabled() {
        clearTarget();
        silent = false;
        graceTicks = 0;
        silentInitialized = false;
        yawResidual = pitchResidual = 0;
        lastMode = mode.getValue();
        blockedByOtherRotation = false;
    }

    @Override
    public void resetSession() {
        super.resetSession();
        clearTarget();
        silent = false;
        graceTicks = 0;
        silentInitialized = false;
        yawResidual = pitchResidual = 0;
        lastMode = mode.getValue();
        blockedByOtherRotation = false;
    }

    public EntityPlayer currentTarget() {
        return target;
    }

    public boolean targetActive() {
        return targetActive;
    }

    private void clearTarget() {
        target = null;
        targetActive = false;
    }

    private boolean focused() {
        Minecraft minecraft = mc();
        return minecraft != null && minecraft.thePlayer != null && minecraft.theWorld != null
                && !minecraft.thePlayer.isDead && minecraft.currentScreen == null && minecraft.inGameHasFocus;
    }

    private boolean mouseAttack() {
        Minecraft minecraft = mc();
        int key = minecraft.gameSettings.keyBindAttack.getKeyCode();
        return KeyBindUtil.isKeyDown(key)
                || (!Mouse.isCreated() && minecraft.gameSettings.keyBindAttack.isKeyDown());
    }

    /** Resolve a fresh target before this tick's rotation and input arbitration. */
    @EventTarget
    public void onTick(TickEvent event) {
        if (event.getType() != EventType.PRE) {
            return;
        }
        if (!isOperational() || !focused()) {
            Myau.rotations().cancelOwner(this);
            clearTarget();
            silent = false;
            silentInitialized = false;
            blockedByOtherRotation = false;
            yawResidual = pitchResidual = 0;
            return;
        }

        Minecraft minecraft = mc();
        if (requireSprint.getValue() && mode.getValue() != 3 && !minecraft.thePlayer.isSprinting()) {
            targetActive = false;
            return;
        }

        boolean attack = mouseAttack();
        if (requireMousePressed.getValue()) {
            if (!attack) {
                graceTicks = random.chance(0.5F) ? 1 : 2;
                clearTarget();
                return;
            }
            if (graceTicks != 0 && mode.getValue() < 2) {
                graceTicks--;
                clearTarget();
                return;
            }
        }

        if (disableOnBlockBreak.getValue() && attack && minecraft.objectMouseOver != null
                && minecraft.objectMouseOver.typeOfHit == MovingObjectType.BLOCK) {
            targetActive = false;
            return;
        }
        if (weaponOnly.getValue() && !isWeapon(minecraft)) {
            clearTarget();
            return;
        }

        Vec3 eye = new Vec3(minecraft.thePlayer.posX, minecraft.thePlayer.posY + 1.62,
                minecraft.thePlayer.posZ);
        Score best = new Score(rangeMax.getValue(), fovMax.getValue());
        Candidate selected = new Candidate();
        if (modeTarget.getValue() == 0 && target != null) {
                if (consider(target, eye, selectionYaw(), true, best, selected)) {
                previousAim = currentAim;
                currentAim = selected.point;
                return;
            }
            clearTarget();
        }

        EntityPlayer chosen = null;
        for (Object entity : minecraft.theWorld.playerEntities) {
            if (!(entity instanceof EntityPlayer candidate) || candidate == minecraft.thePlayer) {
                continue;
            }
            Candidate result = new Candidate();
            if (consider(candidate, eye, selectionYaw(), false, best, result)) {
                chosen = candidate;
                selected = result;
            }
        }
        if (chosen == null) {
            clearTarget();
        } else {
            previousAim = target == chosen ? currentAim : selected.point;
            currentAim = selected.point;
            targetActive = selected.enabled;
            target = chosen;
        }
    }

    private boolean isWeapon(Minecraft minecraft) {
        return ItemUtil.isCombatWeapon(minecraft.thePlayer.getHeldItem())
                || (allowTools.getValue() && ItemUtil.isTool(minecraft.thePlayer.getHeldItem()));
    }

    private float selectionYaw() {
        if (silent && silentInitialized) {
            return silentServerYaw;
        }
        if (Myau.rotationState().active()) {
            return Myau.rotationState().serverYaw();
        }
        return mc().thePlayer.rotationYaw;
    }

    @EventTarget
    public void onPlayerAction(PlayerActionEvent event) {
        blockedByOtherRotation = Myau.rotationState().active()
                && !Myau.rotationState().ownsRotation(this);
    }

    private boolean consider(EntityPlayer candidate, Vec3 eye, float viewYaw, boolean locked,
            Score best, Candidate result) {
        Minecraft minecraft = mc();
        if (candidate.isDead || candidate.isPlayerSleeping()
                || (ignoreInvis.getValue() && candidate.isInvisibleToPlayer(minecraft.thePlayer))
                || !Myau.targetManager().isTarget(candidate, this, TargetManager.Use.ACTION)) {
            return false;
        }

        Vec3 position = new Vec3(candidate.posX, candidate.posY, candidate.posZ);
        if (predict.getValue() > 0 && candidate instanceof EntityOtherPlayerMP other) {
            position = RotationMath.interpolate(position, other.getServerInterpolationPosition(),
                    predict.getValue());
        }
        AxisAlignedBB box = candidate.getEntityBoundingBox().expand(0.1, 0.1, 0.1);
        Vec3 nearest = new Vec3(
                RotationMath.clamp(box.minX, box.maxX, eye.xCoord),
                RotationMath.clamp(box.minY, box.maxY, eye.yCoord),
                RotationMath.clamp(box.minZ, box.maxZ, eye.zCoord));
        double distance = RotationMath.distance(eye, nearest);
        boolean enabled = rangeMin.getValue() <= distance;
        if (distance > best.distance) {
            return false;
        }

        Vec3 point = aimPoint(eye, position, nearest, distance,
                horHitboxCorrect.getValue() / 100F, verHitboxCorrect.getValue() / 100F,
                aimRandomization.getValue() / 100F);
        float angle = RotationMath.abs(RotationMath.wrap(RotationMath.angles(eye, point)[0] - viewYaw));
        if (angle > best.angle) {
            if (!locked) {
                return false;
            }
            enabled = allowExceedFov.getValue();
        }

        float health = candidate.getHealth();
        if (Float.isNaN(health)) {
            health = 20F;
        }
        if (health > best.health || candidate.hurtTime > best.hurtTime) {
            return false;
        }
        if (requireLineOfSight.getValue()
                && minecraft.theWorld.rayTraceBlocks(eye, point, false, true, true) != null) {
            return false;
        }

        if (modeTarget.getValue() != 0) {
            switch (sortBy.getValue()) {
                case 0 -> best.distance = distance;
                case 1 -> best.health = health;
                case 2 -> {
                    int hash = RotationMath.tieHash(candidate.getEntityId(), tieCounter++);
                    if (candidate.hurtTime == best.hurtTime
                            && Integer.compareUnsigned(hash, best.tieBreak) < 0) {
                        return false;
                    }
                    best.hurtTime = candidate.hurtTime;
                    best.tieBreak = hash;
                }
                case 3 -> best.angle = angle;
                default -> throw new IllegalStateException("target sort");
            }
        } else {
            best.angle = angle;
        }
        result.point = point;
        result.enabled = enabled;
        if (locked) {
            targetActive = enabled;
        }
        return true;
    }

    public static Vec3 aimPoint(Vec3 localEye, Vec3 predicted, Vec3 nearest, double distance,
            float horizontal, float vertical, float randomization) {
        Vec3 targetEye = new Vec3(predicted.xCoord, predicted.yCoord + 1.62, predicted.zCoord);
        double x = targetEye.xCoord;
        double z = targetEye.zCoord;
        if (horizontal > 0) {
            float fraction = distance < 3.5 ? (float) (horizontal * distance / 3.5) : horizontal;
            Vec3 point = RotationMath.interpolate(targetEye, nearest, fraction);
            x = point.xCoord;
            z = point.zCoord;
        }
        double y = targetEye.yCoord + (nearest.yCoord - targetEye.yCoord) * vertical;
        float input = (float) ((localEye.xCoord + localEye.yCoord + localEye.zCoord + x + y + z) * 0.1);
        float scale = randomization * (distance < 3.5
                ? (float) (distance / 3.5 * 0.9 + 0.1) : 1F);
        return new Vec3(
                x + scale * AimNoise.sample(input) * 0.5,
                y + scale * AimNoise.sample(10000 + input) * 0.5,
                z + scale * AimNoise.sample(20000 + input) * 0.5);
    }

    @EventTarget
    public void onFrame(FrameEvent event) {
        if (!isOperational() || !focused()) {
            Myau.rotations().cancelOwner(this);
            clearTarget();
            silent = false;
            silentInitialized = false;
            blockedByOtherRotation = false;
            yawResidual = pitchResidual = 0;
            return;
        }
        Minecraft minecraft = mc();
        float elapsed = (float) Math.min(0.1, Math.max(0, event.elapsedSeconds()));
        if (lastMode != mode.getValue()) {
            if (mode.getValue() != 3) {
                silent = false;
                silentInitialized = false;
            }
            yawResidual = pitchResidual = 0;
            lastMode = mode.getValue();
        }
        if (mode.getValue() == 3 && blockedByOtherRotation) {
            return;
        }
        if (!targetActive) {
            Myau.rotations().cancelOwner(this);
            if (silent && silentInitialized) {
                float restoreYaw = RotationMath.wrap(minecraft.thePlayer.rotationYaw - silentServerYaw);
                float restorePitch = minecraft.thePlayer.rotationPitch - silentServerPitch;
                if (RotationMath.magnitude(restoreYaw, restorePitch) < 10F) {
                    silentServerYaw = minecraft.thePlayer.rotationYaw;
                    silentServerPitch = minecraft.thePlayer.rotationPitch;
                    silent = false;
                    silentInitialized = false;
                    yawResidual = pitchResidual = 0;
                } else {
                    float[] step = aimStep(restoreYaw, restorePitch, elapsed,
                            RotationRandom.now(), event.manualYaw(), event.manualPitch());
                    float[] applied = quantizeStep(step[0], step[1]);
                    applySilentStep(applied);
                }
            }
            return;
        }

        if (mode.getValue() == 3 && !silent) {
            silent = true;
            silentServerYaw = minecraft.thePlayer.rotationYaw;
            silentServerPitch = minecraft.thePlayer.rotationPitch;
            yawResidual = pitchResidual = 0;
            silentInitialized = true;
        }
        if (mode.getValue() == 3 && !silentInitialized) {
            silentServerYaw = minecraft.thePlayer.rotationYaw;
            silentServerPitch = minecraft.thePlayer.rotationPitch;
            silentInitialized = true;
        }
        float currentYaw = mode.getValue() == 3 ? silentServerYaw : minecraft.thePlayer.rotationYaw;
        float currentPitch = mode.getValue() == 3 ? silentServerPitch : minecraft.thePlayer.rotationPitch;
        float partialTicks = event.partialTicks();
        Vec3 eye = RotationMath.interpolate(
                new Vec3(minecraft.thePlayer.prevPosX, minecraft.thePlayer.prevPosY, minecraft.thePlayer.prevPosZ),
                new Vec3(minecraft.thePlayer.posX, minecraft.thePlayer.posY, minecraft.thePlayer.posZ),
                partialTicks).addVector(0, 1.62, 0);
        float[] desired = RotationMath.angles(eye, RotationMath.interpolate(previousAim, currentAim, partialTicks));
        float yaw = RotationMath.wrap(desired[0] - currentYaw);
        float pitch = desired[1] - currentPitch;
        if (mode.getValue() == 3 && !silentIgnoreManualAim.getValue()) {
            float restoreYaw = RotationMath.wrap(minecraft.thePlayer.rotationYaw - currentYaw);
            float restorePitch = minecraft.thePlayer.rotationPitch - currentPitch;
            float targetYaw = RotationMath.wrap(desired[0] - minecraft.thePlayer.rotationYaw);
            float targetPitch = desired[1] - minecraft.thePlayer.rotationPitch;
            if (RotationMath.magnitude(restoreYaw, restorePitch) < 10F
                    && RotationMath.magnitude(targetYaw, targetPitch) < RotationMath.magnitude(yaw, pitch)) {
                silentServerYaw = minecraft.thePlayer.rotationYaw;
                silentServerPitch = minecraft.thePlayer.rotationPitch;
                yawResidual = pitchResidual = 0;
                return;
            }
        }
        float[] step = aimStep(yaw, pitch, elapsed, RotationRandom.now(),
                event.manualYaw(), event.manualPitch());
        if (mode.getValue() == 3) {
            float[] applied = quantizeStep(step[0], step[1]);
            applySilentStep(applied);
        } else {
            float oldYawResidual = yawResidual;
            float oldPitchResidual = pitchResidual;
            float[] applied = quantizeStep(step[0], step[1]);
            if (!Myau.rotations().applyCameraRotation(this,
                    currentYaw + applied[0], currentPitch + applied[1], 0)) {
                yawResidual = oldYawResidual;
                pitchResidual = oldPitchResidual;
            }
        }
    }

    private void applySilentStep(float[] applied) {
        silentServerYaw = RotationMath.wrap(silentServerYaw + applied[0]);
        float requestedPitch = silentServerPitch + applied[1];
        silentServerPitch = RotationMath.clamp(-90F, 90F, requestedPitch);
        if (requestedPitch != silentServerPitch) {
            pitchResidual = 0;
        }
    }

    public float[] quantizeStep(float yaw, float pitch) {
        float sensitivity = mc().gameSettings.mouseSensitivity * 0.6F + 0.2F;
        float quantum = sensitivity * sensitivity * sensitivity * 8F * 0.15F;
        float totalYaw = yaw + yawResidual;
        float totalPitch = pitch + pitchResidual;
        float appliedYaw = (int) (totalYaw / quantum) * quantum;
        float appliedPitch = (int) (totalPitch / quantum) * quantum;
        yawResidual = totalYaw - appliedYaw;
        pitchResidual = totalPitch - appliedPitch;
        return new float[] {appliedYaw, appliedPitch};
    }

    public float[] aimStep(float yaw, float pitch, float time, double now,
            float manualYaw, float manualPitch) {
        float deadZone = fovMin.getValue();
        yaw = yaw > 0 ? RotationMath.max(yaw - deadZone, 0) : RotationMath.min(yaw + deadZone, 0);
        pitch = pitch > 0 ? RotationMath.max(pitch - deadZone, 0) : RotationMath.min(deadZone + pitch, 0);
        int selectedMode = mode.getValue();
        if (selectedMode != 2) {
            float damping = pitchDamping.sample(40F, 120F, 5, now, random);
            pitch *= RotationMath.max((float) (-1.0 / damping * RotationMath.abs(yaw) + 1), 0);
        }
        if (selectedMode == 2) {
            if (!lockOnVertical.getValue()) {
                pitch = 0;
            }
        } else {
            float horizontalSpeed = hSpeed.getValue();
            float verticalSpeed = vSpeed.getValue();
            if (selectedMode == 3) {
                horizontalSpeed = RotationMath.max(5F, horizontalSpeed);
                verticalSpeed = RotationMath.max(5F, verticalSpeed);
            }
            float hHalf = horizontalSpeed * 0.5F;
            float horizontal = horizontalFactor.sample(0.9F, 1.1F, 1, now, random) * hHalf * hHalf;
            float vHalf = verticalSpeed * 0.5F;
            float vertical = verticalFactor.sample(0.9F, 1.1F, 1, now, random) * vHalf * vHalf;
            float global = speedFactor.sample(0.95F, 1.05F, 60, now, random);
            if (selectedMode == 1) {
                float yawStep = horizontal * 5F * global * time;
                yaw = RotationMath.clamp(-yawStep, yawStep, yaw);
                float pitchStep = vertical * 5F * global * time;
                pitch = RotationMath.clamp(-pitchStep, pitchStep, pitch);
            } else {
                float rawYaw = yaw * horizontal * global * time;
                float rawPitch = pitch * vertical * global * time;
                if (RotationMath.abs(rawYaw) <= RotationMath.abs(yaw)) {
                    yaw = rawYaw;
                }
                if (RotationMath.abs(rawPitch) <= RotationMath.abs(pitch)) {
                    pitch = rawPitch;
                }
            }
            float noiseBound = RotationMath.abs(yaw) * 0.1F;
            pitch += pitchNoise.sample(-noiseBound, noiseBound, 1, now, random);
        }

        if (requireMouseMoved.getValue()) {
            float yawMagnitude = RotationMath.abs(yaw);
            float pitchMagnitude = RotationMath.abs(pitch);
            float manualYawMagnitude = RotationMath.abs(manualYaw);
            float manualPitchMagnitude = RotationMath.abs(manualPitch);
            if (manualYawMagnitude < yawMagnitude && yaw != 0) {
                yaw *= manualYawMagnitude / yawMagnitude;
            }
            if (manualPitchMagnitude < pitchMagnitude && pitch != 0) {
                pitch *= manualPitchMagnitude / pitchMagnitude;
            }
        }
        return new float[] {yaw, pitch};
    }

    @EventTarget
    public void onUpdate(UpdateEvent event) {
        if (!isOperational() || !focused() || event.getType() != EventType.PRE) {
            return;
        }
        if (!silent) {
            return;
        }
        float resolvedYaw = silentServerYaw;
        float resolvedPitch = silentServerPitch;
        if (event.requestRotation(this, resolvedYaw, resolvedPitch, 0)
                && movementCorrection() && event.ownsRotation(this)) {
            event.requestMovementYaw(this, resolvedYaw);
        }
    }

    @EventTarget
    public void onMove(MoveInputEvent event) {
        if (isOperational() && silent && movementCorrection()
                && Myau.rotationState().active() && Myau.rotationState().ownsRotation(this)) {
            MoveUtil.fixStrafe(Myau.rotationState().serverYaw(), this);
        }
    }

    private boolean movementCorrection() {
        return movementCorrectionOption.getValue();
    }

    private static final class Candidate {
        private Vec3 point;
        private boolean enabled;
    }

    private static final class Score {
        private double distance;
        private float health = Float.MAX_VALUE;
        private float angle;
        private int hurtTime = Integer.MAX_VALUE;
        private int tieBreak;

        private Score(double range, float fov) {
            distance = range;
            angle = fov;
        }
    }
}
