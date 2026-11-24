package myau.module.modules.movement;

import myau.Myau;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.events.FrameEvent;
import myau.events.PacketEvent;
import myau.events.PlayerActionEvent;
import myau.events.PlayerUpdateEvent;
import myau.events.PlayerCorrectionEvent;
import myau.events.UpdateEvent;
import myau.module.Module;
import myau.property.properties.ModeProperty;
import net.minecraft.block.BlockAir;
import net.minecraft.block.BlockHopper;
import net.minecraft.client.Minecraft;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;

/** NCP mode from Sigma 4.11's Phase. */
public final class Phase extends Module {
    public final ModeProperty mode = new ModeProperty("mode", 0, new String[]{"NCP"});
    private static final int ROTATION_PRIORITY = 20;
    private boolean initialized, shouldSpeed, nudge, cameraLocked;
    private int ticks, wobble, delay;
    private float yaw, pitch;
    private long lastDescent;

    public Phase() { super("Phase", false); }
    @Override public String[] getSuffix() { return new String[]{mode.getModeString()}; }
    @Override public void onEnabled() { reset(); }
    @Override public void onDisabled() { reset(); }
    @Override public void resetSession() { super.resetSession(); reset(); }
    private void reset() {
        initialized = shouldSpeed = nudge = cameraLocked = false;
        ticks = wobble = delay = 0;
        lastDescent = System.nanoTime() - 100_000_000L;
    }

    private boolean available() {
        var mc = Minecraft.getMinecraft();
        return isOperational() && mc.thePlayer != null && mc.theWorld != null
                && !mc.thePlayer.isRiding() && Myau.gameplayAllowed(this);
    }

    @EventTarget public void onUpdate(UpdateEvent event) {
        if (event.getType() != EventType.PRE) return;
        cameraLocked = false;
        if (!available() || !Myau.movement().claim(this)) return;
        var p = Minecraft.getMinecraft().thePlayer;
        if (!initialized) {
            shouldSpeed |= insideBlock();
            nudge = p.isCollidedHorizontally || collidedAbove();
            yaw = p.rotationYaw;
            pitch = p.rotationPitch;
            initialized = true;
        }
        if (shouldSpeed || !insideBlock()) {
            yaw = p.rotationYaw;
            pitch = p.rotationPitch;
        }
        if (!event.requestRotation(this, yaw, pitch, ROTATION_PRIORITY)) {
            Myau.movement().releaseOwner(this);
        }
    }

    @EventTarget public void onAction(PlayerActionEvent event) {
        var mc = Minecraft.getMinecraft();
        var p = mc.thePlayer;
        if (!available() || !Myau.isCurrentPlayerUpdate(p) || !Myau.movement().owns(this)) return;
        if (!Myau.rotationState().ownsRotation(this)) {
            Myau.movement().releaseOwner(this);
            return;
        }
        boolean inside = insideBlock();
        boolean flight = shouldSpeed || inside || nudge;
        Myau.movement().phase(this, flight);
        cameraLocked = !shouldSpeed && inside;
        if (nudge) {
            p.onGround = false;
            p.motionX = p.motionZ = 0;
            teleport(0.006000000238415);
            nudge = false;
        }
    }

    @EventTarget public void onWalking(PlayerUpdateEvent event) {
        var mc = Minecraft.getMinecraft();
        var p = mc.thePlayer;
        if (!available() || !Myau.isCurrentPlayerUpdate(p) || !Myau.movement().owns(this)
                || !Myau.rotationState().ownsRotation(this)) return;
        boolean inside = insideBlock();
        if (shouldSpeed || inside) {
            p.onGround = false;
            p.motionX = p.motionZ = 0;
            if (mc.gameSettings.keyBindSneak.isKeyDown())
                p.myauForceWalkingUpdate(this, !p.isSneaking(), 0);
            if (mc.gameSettings.keyBindSneak.isKeyDown() && mc.gameSettings.keyBindJump.isKeyDown() && p.posY == (int)p.posY) p.jump();
        }
        ticks++;
        if (ticks < 3) pitch += ticks == 1 ? 15 : -15;
        if (mc.gameSettings.keyBindSneak.isKeyDown()) {
            p.myauForceWalkingUpdate(this, false, 0);
            if (p.moveForward == 0 && p.moveStrafing == 0) {
                if (onGround(0.001) && !inside) {
                    p.myauForceWalkingUpdate(this, true, -99);
                    p.setPosition(p.posX, p.posY - 1, p.posZ);
                    p.motionY = 0;
                    lastDescent = System.nanoTime();
                } else if (System.nanoTime() - lastDescent >= 100_000_000L && p.posY == (int)p.posY) {
                    p.setPosition(p.posX, p.posY - 0.3, p.posZ);
                }
            }
        }
        if (insideBlock() && ticks >= 3) {
            teleport(shouldSpeed ? 0.617 : 0.031);
            if (shouldSpeed) {
                yaw = p.rotationYaw + (float)Math.sin(wobble) * 0.1F;
                pitch = p.rotationPitch + (float)Math.cos(wobble) * 0.1F;
                wobble++;
                cameraLocked = true;
            }
        }
    }

    @EventTarget public void onFrame(FrameEvent event) {
        if (available() && cameraLocked)
            Myau.rotations().applyCameraRotation(this, yaw, pitch, ROTATION_PRIORITY);
    }

    @EventTarget public void onCorrection(PlayerCorrectionEvent event) {
        if (!available()) return;
        var p = Minecraft.getMinecraft().thePlayer;
        event.yaw = p.rotationYaw;
        event.pitch = p.rotationPitch;
        shouldSpeed = true;
    }

    @EventTarget public void onPacket(PacketEvent event) {
        if (event.getType() != EventType.SEND || !(event.getPacket() instanceof C03PacketPlayer packet)) return;
        var mc = Minecraft.getMinecraft();
        if (!mc.isCallingFromMinecraftThread() || !available() || !Myau.movement().owns(this)
                || !Myau.isCurrentPlayerUpdate(mc.thePlayer) || insideBlock()) return;
        var p = mc.thePlayer;
        if (p.isCollidedHorizontally && ++delay >= 5) {
            double angle = Math.toRadians(p.rotationYaw + 90F);
            double x = p.movementInput.moveForward * 0.2 * Math.cos(angle)
                    + p.movementInput.moveStrafe * 0.2 * Math.sin(angle);
            double z = p.movementInput.moveForward * 0.2 * Math.sin(angle)
                    - p.movementInput.moveStrafe * 0.2 * Math.cos(angle);
            packet.offsetPosition(x, mc.gameSettings.keyBindSneak.isKeyDown() ? -1 : 0, z);
            delay = 0;
        }
    }

    private static void teleport(double distance) {
        var p = Minecraft.getMinecraft().thePlayer;
        var move = new myau.events.MoveEvent(0, 0, 0);
        Speed.setMotion(move, distance, p.movementInput.moveForward, p.movementInput.moveStrafe,
                Myau.rotationState().movementYaw(p.rotationYaw));
        p.setPosition(p.posX + move.x, p.posY, p.posZ + move.z);
    }

    private static boolean onGround(double height) {
        var p = Minecraft.getMinecraft().thePlayer;
        return !p.worldObj.getCollidingBoundingBoxes(p, p.getEntityBoundingBox().offset(0, -height, 0)).isEmpty();
    }

    private static boolean collidedAbove() {
        var p = Minecraft.getMinecraft().thePlayer;
        var box = new AxisAlignedBB(p.posX - 0.3, p.posY + 2, p.posZ + 0.3,
                p.posX + 0.3, p.posY + 3, p.posZ - 0.3);
        for (double[] offset : new double[][]{{0.301, 0}, {-0.301, 0}, {0, 0.301}, {0, -0.301}})
            if (!p.worldObj.getCollidingBoundingBoxes(p, box.offset(offset[0], 0, offset[1])).isEmpty()) return true;
        return false;
    }

    public static boolean insideBlock() {
        var p = Minecraft.getMinecraft().thePlayer;
        var box = p.getEntityBoundingBox();
        for (int x = MathHelper.floor_double(box.minX); x <= MathHelper.floor_double(box.maxX); x++) {
            for (int y = MathHelper.floor_double(box.minY); y <= MathHelper.floor_double(box.maxY); y++) {
                for (int z = MathHelper.floor_double(box.minZ); z <= MathHelper.floor_double(box.maxZ); z++) {
                    var pos = new BlockPos(x, y, z);
                    var state = p.worldObj.getBlockState(pos);
                    var block = state.getBlock();
                    if (block instanceof BlockAir) continue;
                    var bounds = block instanceof BlockHopper ? new AxisAlignedBB(x, y, z, x + 1, y + 1, z + 1)
                            : block.getCollisionBoundingBox(p.worldObj, pos, state);
                    if (bounds != null && box.intersectsWith(bounds)) return true;
                }
            }
        }
        return false;
    }
}
