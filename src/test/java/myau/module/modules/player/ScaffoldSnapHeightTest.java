package myau.module.modules.player;

import static org.junit.Assert.*;

import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import org.junit.Test;

public class ScaffoldSnapHeightTest {
    @Test
    public void manualJumpKeepsTheBridgeHeightOnRiseApexAndDescent() {
        ScaffoldSnapHeight height = new ScaffoldSnapHeight();
        height.update(64, true, true);
        for (double jump : new double[] {0.42, 0.7532, 1.0013, 1.1661, 1.2492, 1.2522, 0.8, 0.2}) {
            height.update(64 + jump, false, true);
            assertEquals(63, height.targetY(64 + jump));
        }
        height.update(64, true, true);
        assertEquals(63, height.targetY(64));
    }

    @Test
    public void enablingKeepYMidJumpUsesTheLastGroundHeightAndDisablingReleasesIt() {
        ScaffoldSnapHeight height = new ScaffoldSnapHeight();
        height.update(64, true, false);
        height.update(65.2, false, true);
        assertEquals(63, height.targetY(65.2));
        height.update(65.2, false, false);
        assertFalse(height.isLocked());
        assertEquals(64, height.targetY(65.2));
    }

    @Test
    public void resetLandingAndFallingBelowTheAnchorDoNotReuseAnInvalidHeight() {
        ScaffoldSnapHeight height = new ScaffoldSnapHeight();
        height.update(64, true, true);
        height.update(62.9, false, true);
        assertEquals(61, height.targetY(62.9));
        height.update(62, true, true);
        assertEquals(61, height.targetY(62.8));
        height.reset();
        height.update(90.4, false, true);
        assertEquals(89, height.targetY(90.4));
    }

    @Test
    public void keepYProvidesReachableAirborneSidePlacementsAtTheSavedHeight() {
        ScaffoldSnapHeight height = new ScaffoldSnapHeight();
        height.update(64, true, true);
        for (double jump : new double[] {0.42, 0.7532, 1.0013, 1.2492, 0.8, 0.2}) {
            height.update(64 + jump, false, true);
            BlockPos support = new BlockPos(0, height.targetY(64 + jump), 0);
            AxisAlignedBB box = new AxisAlignedBB(0, support.getY(), 0, 1, support.getY() + 1, 1);
            Vec3 eyes = new Vec3(0.5, 64 + jump + 1.62, 1.25);
            ScaffoldSnapRotation snap = new ScaffoldSnapRotation();
            snap.initialize(0, 0);
            float[] aim = snap.findAim(support, EnumFacing.SOUTH, box, eyes, 0,
                    (yaw, pitch) -> trace(box, support, eyes, yaw, pitch));
            assertNotNull("No airborne aim at jump height " + jump, aim);
            snap.aim(aim[0], aim[1]);
            Vec3 moved = eyes.addVector(0, 0.05, 0.15);
            float[] adjusted = snap.findPitch(support, EnumFacing.SOUTH, box, moved,
                    (yaw, pitch) -> trace(box, support, moved, yaw, pitch));
            assertNotNull(adjusted);
            assertEquals(aim[0], adjusted[0], 0);
            snap.retargetPitch(adjusted[1]);
            snap.onMovement(true, snap.yaw(), snap.pitch());
            assertTrue("Airborne state must be placement-ready", snap.canPlace());
            assertEquals(63, support.offset(EnumFacing.SOUTH).getY());
        }
    }

    private static MovingObjectPosition trace(
            AxisAlignedBB box, BlockPos support, Vec3 eyes, float yaw, float pitch) {
        double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
        Vec3 end = eyes.addVector(
                -Math.sin(y) * Math.cos(p) * 4.5, -Math.sin(p) * 4.5, Math.cos(y) * Math.cos(p) * 4.5);
        MovingObjectPosition hit = box.calculateIntercept(eyes, end);
        return hit == null ? null : new MovingObjectPosition(hit.hitVec, hit.sideHit, support);
    }
}
