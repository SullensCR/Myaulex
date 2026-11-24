package myau.module.modules.player;

import net.minecraft.util.MathHelper;

/** SNAP's placement height is independent of the legacy automatic-jump stage. */
final class ScaffoldSnapHeight {
    private Integer lastGroundY;
    private Integer lockedY;

    void update(double feetY, boolean onGround, boolean keepY) {
        int belowFeet = MathHelper.floor_double(feetY) - 1;
        if (onGround)
            lastGroundY = belowFeet;
        if (!keepY) {
            lockedY = null;
        } else if (lockedY == null || onGround) {
            lockedY = lastGroundY == null ? belowFeet : lastGroundY;
        }
    }

    boolean isLocked() {
        return lockedY != null;
    }

    int targetY(double feetY) {
        int belowFeet = MathHelper.floor_double(feetY) - 1;
        return lockedY == null ? belowFeet : Math.min(belowFeet, lockedY);
    }

    void reset() {
        lastGroundY = null;
        lockedY = null;
    }
}
