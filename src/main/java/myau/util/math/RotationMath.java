package myau.util.math;

import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;

/** Java/Minecraft equivalents of Slinky's rotation helpers; trigonometry uses double-precision Math. */
public final class RotationMath {
    private RotationMath() {}

    public static float abs(float value) {
        return Float.intBitsToFloat(Float.floatToRawIntBits(value) & 0x7fffffff);
    }

    public static float min(float first, float second) {
        return first < second ? first : second;
    }

    public static float max(float first, float second) {
        return first > second ? first : second;
    }

    public static double min(double first, double second) {
        return first < second ? first : second;
    }

    public static double max(double first, double second) {
        return first > second ? first : second;
    }

    public static float clamp(float low, float high, float value) {
        return value < low ? low : min(high, value);
    }

    public static double clamp(double low, double high, double value) {
        return value < low ? low : min(high, value);
    }

    public static float wrap(float angle) {
        return MathHelper.wrapAngleTo180_float(angle);
    }

    public static float[] angles(Vec3 from, Vec3 to) {
        double x = to.xCoord - from.xCoord;
        double y = to.yCoord - from.yCoord;
        double z = to.zCoord - from.zCoord;
        double horizontal = Math.sqrt(x * x + z * z);
        float yaw = (float) (Math.atan2(z, x) * 180.0 / Math.PI - 90.0);
        float pitch = (float) (Math.atan2(y, horizontal) * -180.0 / Math.PI);
        return new float[] {yaw, pitch};
    }

    public static Vec3 interpolate(Vec3 first, Vec3 second, double fraction) {
        return new Vec3(
                first.xCoord + (second.xCoord - first.xCoord) * fraction,
                first.yCoord + (second.yCoord - first.yCoord) * fraction,
                first.zCoord + (second.zCoord - first.zCoord) * fraction);
    }

    public static double distance(Vec3 first, Vec3 second) {
        double x = first.xCoord - second.xCoord;
        double y = first.yCoord - second.yCoord;
        double z = first.zCoord - second.zCoord;
        return Math.sqrt(z * z + (x * x + y * y));
    }

    public static float magnitude(float yaw, float pitch) {
        return (float) Math.sqrt((double) yaw * yaw + (double) pitch * pitch);
    }

    /** Source movement estimate for edge prediction, preserving float operation order. */
    public static double[] movement(float yaw, float forward, float sideways, float speed) {
        float f = forward * 0.98F, s = sideways * 0.98F;
        float squared = s * s + f * f;
        if (squared < 1.0E-4F) return new double[] {0, 0};
        float scale = speed * Float.intBitsToFloat(1065353213);
        scale /= max(1F, (float) Math.sqrt(squared));
        s *= scale;
        f *= scale;
        float angle = (float) (yaw * Math.PI / 180.0);
        float sin = (float) Math.sin(angle), cos = (float) Math.cos(angle);
        return new double[] {s * cos - f * sin, f * cos + s * sin};
    }

    public static int tieHash(int entityId, long counter) {
        int value = entityId + (int) counter;
        value ^= value >>> 16;
        value *= 73244475;
        value ^= value >>> 16;
        value *= 73244475;
        return value ^ value >>> 16;
    }
}
