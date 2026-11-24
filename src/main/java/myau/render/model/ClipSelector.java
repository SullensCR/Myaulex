package myau.render.model;

/**
 * Pure, game-state-free clip selection from vanilla movement inputs.
 * Direction maths follow Minecraft conventions: yaw 0 is +Z (south) and grows
 * clockwise, so the forward component is {@code -dx*sin(yaw) + dz*cos(yaw)} and
 * the right component is {@code -dx*cos(yaw) - dz*sin(yaw)}.
 */
public final class ClipSelector {
    public enum Direction { FORWARD, LEFT, RIGHT, BACKWARD }

    public static Direction direction(double dx, double dz, float yawDegrees) {
        double yaw = Math.toRadians(yawDegrees);
        double f = dx * (-Math.sin(yaw)) + dz * Math.cos(yaw);
        double r = dx * (-Math.cos(yaw)) + dz * (-Math.sin(yaw));
        if (Math.abs(r) > Math.abs(f)) return r > 0 ? Direction.RIGHT : Direction.LEFT;
        return f > 0 ? Direction.FORWARD : Direction.BACKWARD;
    }

    /**
     * First matching rule wins; a missing clip falls through to the next rule.
     * Returns null for the neutral stance (riding, fluid, or nothing selected).
     */
    public static String select(AnimationClipLibrary library, boolean moving, boolean sprinting,
                                boolean sneaking, boolean airborne, boolean riding,
                                boolean inFluid, Direction direction) {
        if (riding || inFluid) return null;
        if (airborne) {
            var jump = library == null ? null : library.get("jump");
            if (jump != null) return "jump";
        }
        if (sneaking) {
            if (moving) {
                var c = library == null ? null : library.get("crouch-walk");
                if (c != null) return "crouch-walk";
            } else {
                var c = library == null ? null : library.get("crouch-idle");
                if (c != null) return "crouch-idle";
            }
        }
        if (sprinting && moving) {
            var c = library == null ? null : library.get("run");
            if (c != null) return "run";
        }
        if (moving) {
            String wanted = switch (direction) {
                case FORWARD -> "walk";
                case LEFT -> "strafe-left";
                case RIGHT -> "strafe-right";
                case BACKWARD -> "backpedal";
            };
            var c = library == null ? null : library.get(wanted);
            if (c != null) return wanted;
        }
        var idle = library == null ? null : library.get("idle");
        if (idle != null) return "idle";
        return null;
    }

    private ClipSelector() {
    }
}
