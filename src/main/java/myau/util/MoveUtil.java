package myau.util;

import net.minecraft.client.Minecraft;
import net.minecraft.util.MathHelper;

/** Movement input correction for silent server rotations. */
public final class MoveUtil {
    private MoveUtil() {}

    public static int getForwardValue() {
        var settings = Minecraft.getMinecraft().gameSettings;
        return (settings.keyBindForward.isKeyDown() ? 1 : 0) - (settings.keyBindBack.isKeyDown() ? 1 : 0);
    }
    public static int getLeftValue() {
        var settings = Minecraft.getMinecraft().gameSettings;
        return (settings.keyBindLeft.isKeyDown() ? 1 : 0) - (settings.keyBindRight.isKeyDown() ? 1 : 0);
    }
    public static float adjustYaw(float yaw, float forward, float strafe) {
        if (forward < 0)
            yaw += 180;
        if (strafe != 0)
            yaw += -90 * (forward == 0 ? 1 : 0.5F * Math.signum(forward)) * Math.signum(strafe);
        return MathHelper.wrapAngleTo180_float(yaw);
    }
    public static boolean isForwardPressed() { return getForwardValue() != 0 || getLeftValue() != 0; }
    public static double getSpeed() {
        var p = Minecraft.getMinecraft().thePlayer;
        return Math.hypot(p.motionX, p.motionZ);
    }
    public static float getMoveYaw() {
        var p = Minecraft.getMinecraft().thePlayer;
        return adjustYaw(myau.Myau.rotationState().movementYaw(p.rotationYaw),
                p.movementInput.moveForward, p.movementInput.moveStrafe);
    }
    public static void setSpeed(double speed) {
        var p = Minecraft.getMinecraft().thePlayer;
        setSpeed(speed, (float)Math.toDegrees(Math.atan2(p.motionZ, p.motionX)) - 90F);
    }
    public static void setSpeed(double speed, float yaw) {
        var p = Minecraft.getMinecraft().thePlayer;
        p.motionX = -Math.sin(Math.toRadians(yaw)) * speed;
        p.motionZ = Math.cos(Math.toRadians(yaw)) * speed;
    }
    public static int getSpeedLevel() {
        var effect = Minecraft.getMinecraft().thePlayer.getActivePotionEffect(net.minecraft.potion.Potion.moveSpeed);
        return effect == null ? 0 : effect.getAmplifier() + 1;
    }
    public static void fixStrafe(float targetYaw) { fixStrafe(targetYaw, null); }

    public static void fixStrafe(float targetYaw, Object owner) {
        var player = Minecraft.getMinecraft().thePlayer;
        var mc = Minecraft.getMinecraft();
        if (player == null || (mc.currentScreen != null && !myau.Myau.gameplayAllowed(owner)))
            return;
        float f = getForwardValue(), s = getLeftValue();
        if (f == 0 && s == 0)
            return;
        float angle =
                MathHelper.wrapAngleTo180_float(adjustYaw(player.rotationYaw, f, s) - targetYaw + 22.5F);
        switch ((int) (angle + 180.0F) / 45 % 8) {
            case 0:
                player.movementInput.moveForward = -1;
                player.movementInput.moveStrafe = 0;
                break;
            case 1:
                player.movementInput.moveForward = -1;
                player.movementInput.moveStrafe = 1;
                break;
            case 2:
                player.movementInput.moveForward = 0;
                player.movementInput.moveStrafe = 1;
                break;
            case 3:
                player.movementInput.moveForward = 1;
                player.movementInput.moveStrafe = 1;
                break;
            case 4:
                player.movementInput.moveForward = 1;
                player.movementInput.moveStrafe = 0;
                break;
            case 5:
                player.movementInput.moveForward = 1;
                player.movementInput.moveStrafe = -1;
                break;
            case 6:
                player.movementInput.moveForward = 0;
                player.movementInput.moveStrafe = -1;
                break;
            case 7:
                player.movementInput.moveForward = -1;
                player.movementInput.moveStrafe = -1;
                break;
        }
        if (player.movementInput.sneak) {
            player.movementInput.moveForward *= 0.3F;
            player.movementInput.moveStrafe *= 0.3F;
        }
    }
}
