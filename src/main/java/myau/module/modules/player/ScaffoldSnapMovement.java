package myau.module.modules.player;

import java.util.function.BiPredicate;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovementInput;

final class ScaffoldSnapMovement {
    private MovementInput ownedInput;
    private float appliedForward, appliedStrafe;

    void protectEdge(MovementInput input, boolean eligible, float yaw, double motionX, double motionZ,
            float moveSpeed, BiPredicate<Double, Double> unsupported) {
        // MovementInput has just been refreshed from the keys for this tick.
        ownedInput = null;
        if (!eligible || input.jump || input.sneak)
            return;
        double forward = input.moveForward, strafe = input.moveStrafe;
        double length = Math.sqrt(forward * forward + strafe * strafe);
        double nextX = motionX, nextZ = motionZ;
        if (length > 0.0D) {
            double ahead = Math.max(0.1D, moveSpeed * 2.0D);
            float sin = MathHelper.sin(yaw * (float) Math.PI / 180.0F);
            float cos = MathHelper.cos(yaw * (float) Math.PI / 180.0F);
            nextX += (strafe * cos - forward * sin) / length * ahead;
            nextZ += (forward * cos + strafe * sin) / length * ahead;
        }
        if ((nextX != 0.0D && unsupported.test(nextX, 0.0D))
                || (nextZ != 0.0D && unsupported.test(0.0D, nextZ)) || unsupported.test(nextX, nextZ)) {
            input.sneak = true;
            input.moveForward *= 0.3F;
            input.moveStrafe *= 0.3F;
            ownedInput = input;
            appliedForward = input.moveForward;
            appliedStrafe = input.moveStrafe;
        }
    }

    boolean ownsInput() {
        return ownedInput != null;
    }

    void reset() {
        if (ownedInput != null && ownedInput.sneak && ownedInput.moveForward == appliedForward
                && ownedInput.moveStrafe == appliedStrafe) {
            // Re-read physical keys instead of leaving an automatic sneak pressed.
            ownedInput.updatePlayerMoveState();
        }
        ownedInput = null;
    }
}
