package myau.module.modules.movement;

import myau.Myau;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.event.types.Priority;
import myau.events.MoveEvent;
import myau.events.PlayerCorrectionEvent;
import myau.events.StepEvent;
import myau.events.UpdateEvent;
import myau.module.Module;
import myau.property.properties.BooleanProperty;
import myau.property.properties.ModeProperty;
import myau.util.MoveUtil;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.potion.Potion;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;

/** Sigma 4.11 Bhop's Hypixel mode, adapted to V2's client-thread physics lifecycle. */
public final class Speed extends Module {
    public final ModeProperty mode = new ModeProperty("mode", 0, new String[]{"Hypixel"});
    public final BooleanProperty lagBack = new BooleanProperty("lag-back", false);
    private int stage = 2;
    private double less, stair;
    private boolean collided, lessSlow, shouldSlow;
    private long lastCheck = System.nanoTime() - 500_000_000L;

    public Speed() { super("Speed", false); }
    @Override public String[] getSuffix() { return new String[]{mode.getModeString()}; }
    @Override public void onEnabled() { reset(); }
    @Override public void onDisabled() { reset(); }
    @Override public void resetSession() { super.resetSession(); reset(); }
    private void reset() {
        stage = 2;
        less = stair = 0;
        lessSlow = shouldSlow = collided = false;
        lastCheck = System.nanoTime() - 500_000_000L;
    }

    private boolean available() {
        var mc = Minecraft.getMinecraft();
        return isOperational() && mc.thePlayer != null && mc.theWorld != null
                && !mc.thePlayer.isDead && !mc.thePlayer.isRiding() && Myau.gameplayAllowed(this);
    }

    @EventTarget(Priority.LOW) public void onUpdate(UpdateEvent event) {
        if (event.getType() == EventType.PRE && available() && Myau.movement().claim(this))
            Myau.movement().allowAttackPositionReports(this);
    }

    @EventTarget public void onMove(MoveEvent event) {
        var mc = Minecraft.getMinecraft();
        var p = mc.thePlayer;
        if (!available() || !Myau.movement().claim(this)) return;
        Myau.movement().allowAttackPositionReports(this);
        if (p.isCollidedHorizontally) collided = true;
        if (collided) stage = -1;
        if (stair > 0) stair -= 0.25;
        less = Math.max(0, less - (less > 1 ? 0.12 : 0.11));
        boolean liquid = inLiquid();
        boolean moving = p.moveForward != 0 || p.moveStrafing != 0;
        if (!liquid && !mc.theWorld.getCollidingBoundingBoxes(p,
                p.getEntityBoundingBox().offset(0, -0.01, 0)).isEmpty() && moving) {
            collided = p.isCollidedHorizontally;
            if (stage >= 0 || collided) {
                stage = 0;
                if (stair == 0) {
                    p.jump();
                    var jump = p.getActivePotionEffect(Potion.jump);
                    event.y = p.motionY = 0.407 + (jump == null ? 0 : jump.getAmplifier() + 1) * 0.1;
                }
                less++;
                lessSlow = less > 1 && !lessSlow;
                less = Math.min(less, 1.12);
            }
        }
        int effect = MoveUtil.getSpeedLevel();
        boolean recent = (System.nanoTime() - lastCheck) < 500_000_000L;
        if (stage == 0) shouldSlow = recent;
        double speed = (hypixelSpeed(stage, effect, shouldSlow, recent, collided) + 0.0331) * 0.91;
        if (stair > 0) speed *= 0.7 - effect * 0.1;
        if (stage < 0) speed = baseSpeed(effect);
        if (lessSlow) speed *= 0.95;
        if (liquid) speed = 0.12;
        if (moving) {
            setMotion(event, speed, p.movementInput.moveForward, p.movementInput.moveStrafe,
                    Myau.rotationState().movementYaw(p.rotationYaw));
            stage++;
        }
    }

    @EventTarget public void onStep(StepEvent event) {
        if (!isOperational() || !Myau.movement().owns(this)) return;
        if (event.height() > 0.7) less = 0;
        if (event.height() == 0.5) stair = 0.75;
    }

    @EventTarget public void onCorrection(PlayerCorrectionEvent event) {
        var p = Minecraft.getMinecraft().thePlayer;
        if (!isOperational() || p == null) return;
        long now = System.nanoTime();
        if (lagBack.getValue()) {
            p.onGround = false;
            p.motionX = p.motionZ = 0;
            // Sigma's jumpMovementFactor=0 write outlives disable; leave vanilla air control intact.
            setEnabled(false);
            return;
        }
        if (now - lastCheck >= 300_000_000L) {
            event.yaw = p.rotationYaw;
            event.pitch = p.rotationPitch;
        }
        stage = -4;
        lastCheck = now;
    }

    static double baseSpeed(int effect) { return 0.2873 * (1 + 0.2 * effect); }
    static double hypixelSpeed(int stage, int effect, boolean slow, boolean recent, boolean collided) {
        double value = baseSpeed(effect) + 0.028 * effect + (double) effect / 15;
        double first = 0.4145 + effect / 12.5;
        if (stage == 0) value = 0.64 + (effect + 0.028 * effect) * 0.134;
        else if (stage == 1) value = first;
        else if (stage >= 2) value = first - ((double) stage / 500) * 2;
        if (slow || recent || collided) value = stage == 0 ? 0 : 0.2;
        return Math.max(value, slow ? value : baseSpeed(effect) + 0.028 * effect);
    }

    static void setMotion(MoveEvent event, double speed, double forward, double strafe, float yaw) {
        if (forward == 0 && strafe == 0) { event.x = event.z = 0; return; }
        if (forward != 0) {
            if (strafe > 0) yaw += forward > 0 ? -45 : 45;
            else if (strafe < 0) yaw += forward > 0 ? 45 : -45;
            strafe = 0;
            forward = forward > 0 ? 1 : -1;
        }
        double angle = Math.toRadians(yaw + 90F);
        event.x = forward * speed * Math.cos(angle) + strafe * speed * Math.sin(angle);
        event.z = forward * speed * Math.sin(angle) - strafe * speed * Math.cos(angle);
    }

    private static boolean inLiquid() {
        var mc = Minecraft.getMinecraft();
        var p = mc.thePlayer;
        if (p.isInWater()) return true;
        var box = p.getEntityBoundingBox();
        boolean liquid = false;
        int y = (int) box.minY;
        for (int x = MathHelper.floor_double(box.minX); x <= MathHelper.floor_double(box.maxX); x++) {
            for (int z = MathHelper.floor_double(box.minZ); z <= MathHelper.floor_double(box.maxZ); z++) {
                var block = mc.theWorld.getBlockState(new BlockPos(x, y, z)).getBlock();
                if (block.getMaterial() != Material.air) {
                    if (!(block instanceof BlockLiquid)) return false;
                    liquid = true;
                }
            }
        }
        return liquid;
    }
}
