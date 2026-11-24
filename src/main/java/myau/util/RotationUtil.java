package myau.util;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

/** Shared 1.8.9 target geometry and ray tracing. */
public final class RotationUtil {
    private RotationUtil() {}

    public static MovingObjectPosition rayTrace(float yaw, float pitch, double range, float partialTicks) {
        var mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null)
            return null;
        Vec3 start = mc.thePlayer.getPositionEyes(partialTicks);
        float cosYaw = MathHelper.cos(-yaw * 0.017453292F - (float) Math.PI);
        float sinYaw = MathHelper.sin(-yaw * 0.017453292F - (float) Math.PI);
        float cosPitch = -MathHelper.cos(-pitch * 0.017453292F);
        float sinPitch = MathHelper.sin(-pitch * 0.017453292F);
        return mc.theWorld.rayTraceBlocks(start,
                start.addVector(sinYaw * cosPitch * range, sinPitch * range, cosYaw * cosPitch * range),
                false, false, true);
    }

    public static MovingObjectPosition rayTrace(Entity entity) {
        var mc = Minecraft.getMinecraft();
        if (entity == null || mc.thePlayer == null || mc.theWorld == null)
            return null;
        float border = entity.getCollisionBorderSize();
        AxisAlignedBB box = entity.getEntityBoundingBox().expand(border, border, border);
        Vec3 eye = mc.thePlayer.getPositionEyes(1.0F);
        Vec3 end = new Vec3(MathHelper.clamp_double(eye.xCoord, box.minX, box.maxX),
                MathHelper.clamp_double(eye.yCoord, box.minY, box.maxY),
                MathHelper.clamp_double(eye.zCoord, box.minZ, box.maxZ));
        return mc.theWorld.rayTraceBlocks(eye, end, false, false, false);
    }

    public static MovingObjectPosition rayTrace(AxisAlignedBB box, float yaw, float pitch, double range) {
        var mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null)
            return null;
        Vec3 eye = mc.thePlayer.getPositionEyes(1.0F);
        float cosYaw = MathHelper.cos(-yaw * 0.017453292F - (float) Math.PI),
              sinYaw = MathHelper.sin(-yaw * 0.017453292F - (float) Math.PI);
        float cosPitch = -MathHelper.cos(-pitch * 0.017453292F),
              sinPitch = MathHelper.sin(-pitch * 0.017453292F);
        Vec3 end = eye.addVector(sinYaw * cosPitch * range, sinPitch * range, cosYaw * cosPitch * range);
        return box.calculateIntercept(eye, end);
    }

    public static double distanceToEntity(Entity entity) {
        var mc = Minecraft.getMinecraft();
        if (entity == null || mc.thePlayer == null)
            return Double.POSITIVE_INFINITY;
        float border = entity.getCollisionBorderSize();
        return distanceToBox(entity.getEntityBoundingBox().expand(border, border, border));
    }

    public static double distanceToBox(AxisAlignedBB box) {
        var mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null)
            return Double.POSITIVE_INFINITY;
        Vec3 eye = mc.thePlayer.getPositionEyes(1.0F);
        double x = MathHelper.clamp_double(eye.xCoord, box.minX, box.maxX) - eye.xCoord;
        double y = MathHelper.clamp_double(eye.yCoord, box.minY, box.maxY) - eye.yCoord;
        double z = MathHelper.clamp_double(eye.zCoord, box.minZ, box.maxZ) - eye.zCoord;
        return Math.sqrt(x * x + y * y + z * z);
    }

    public static float angleToEntity(Entity entity) {
        var mc = Minecraft.getMinecraft();
        if (entity == null || mc.thePlayer == null)
            return 180.0F;
        Vec3 eye = mc.thePlayer.getPositionEyes(1.0F);
        float border = entity.getCollisionBorderSize();
        AxisAlignedBB box = entity.getEntityBoundingBox().expand(border, border, border);
        if (box.isVecInside(eye))
            return 0.0F;
        double dx = entity.posX - eye.xCoord, dz = entity.posZ - eye.zCoord;
        return Math.abs(MathHelper.wrapAngleTo180_float(
                       (float) (Math.atan2(dz, dx) * 180.0 / Math.PI) - 90.0F - mc.thePlayer.rotationYaw))
                * 2.0F;
    }

    public static float[] rotationsToBox(
            AxisAlignedBB box, float yaw, float pitch, float maxAngle, float smoothing) {
        var mc = Minecraft.getMinecraft();
        Vec3 eye = mc.thePlayer.getPositionEyes(1.0F);
        double minY = box.minY + 0.05 * (box.maxY - box.minY), maxY = box.minY + 0.75 * (box.maxY - box.minY);
        double dx = (box.minX + box.maxX) * 0.5 - eye.xCoord;
        double dy = eye.yCoord >= maxY ? maxY - eye.yCoord : (eye.yCoord <= minY ? minY - eye.yCoord : 0.0);
        double dz = (box.minZ + box.maxZ) * 0.5 - eye.zCoord;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yawDelta =
                MathHelper.wrapAngleTo180_float((float) (Math.atan2(dz, dx) * 180.0 / Math.PI) - 90 - yaw);
        float pitchDelta = MathHelper.wrapAngleTo180_float(
                (float) (-Math.atan2(dy, horizontal) * 180.0 / Math.PI) - pitch);
        yawDelta = rotateDelta(yawDelta, maxAngle, smoothing);
        pitchDelta = rotateDelta(pitchDelta, maxAngle, smoothing);
        return new float[] {
                quantize(yaw + yawDelta), MathHelper.clamp_float(quantize(pitch + pitchDelta), -90, 90)};
    }

    public static float wrapAngleDiff(float angle, float reference) {
        return reference + MathHelper.wrapAngleTo180_float(angle - reference);
    }
    public static float clampAngle(float angle, float maximum) {
        return MathHelper.clamp_float(angle, -maximum, maximum);
    }
    public static float quantizeAngle(float angle) { return quantize(angle); }
    public static float[] getRotationsTo(double x, double y, double z, float yaw, float pitch) {
        float dyaw = MathHelper.wrapAngleTo180_float((float)Math.toDegrees(Math.atan2(z, x)) - 90F - yaw);
        float dpitch = MathHelper.wrapAngleTo180_float((float)-Math.toDegrees(Math.atan2(y, Math.hypot(x, z))) - pitch);
        return new float[] {quantize(yaw + rotateDelta(dyaw, 180F, 0F)),
                MathHelper.clamp_float(quantize(pitch + rotateDelta(dpitch, 180F, 0F)), -90F, 90F)};
    }

    private static float rotateDelta(float delta, float max, float smoothing) {
        if (Math.abs(delta) <= 1.0F)
            return 0.0F;
        float jitter = (float) (Math.random() * 0.2D - 0.1D);
        delta = Math.max(-max, Math.min(max, delta));
        return delta * (0.5F + 0.5F * (1.0F - MathHelper.clamp_float(smoothing + jitter, 0, 1)));
    }
    public static float quantize(float angle) {
        return (float) ((double) angle - (double) angle % 0.0096D);
    }
}
