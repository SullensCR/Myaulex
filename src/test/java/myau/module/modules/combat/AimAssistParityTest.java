package myau;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import myau.module.modules.combat.AimAssist;
import myau.util.math.AimNoise;
import myau.util.math.RotationMath;
import myau.util.math.RotationRandom;
import net.minecraft.util.Vec3;
import org.junit.Test;

/** Small deterministic checks for the ported numeric and targeting primitives. */
public class AimAssistParityTest {
    @Test public void lockOnKeepsHorizontalStepAndHonorsVerticalSwitch() {
        AimAssist aim = new AimAssist();
        aim.mode.setValue(2);
        float[] step = aim.aimStep(30, 20, .05F, 10, 0, 0);
        assertEquals(26F, step[0], .0001F); // 4 degree inner FOV dead zone
        assertEquals(0F, step[1], .0001F);
        aim.lockOnVertical.setValue(true);
        step = aim.aimStep(30, 20, .05F, 10, 0, 0);
        assertEquals(16F, step[1], .0001F);
    }

    @Test public void aimPointUsesPredictedEyeAndHitboxCorrection() {
        Vec3 eye = new Vec3(0, 1.62, 0), predicted = new Vec3(5, 0, 0), nearest = new Vec3(4.5, 1.62, 0);
        Vec3 point = AimAssist.aimPoint(eye, predicted, nearest, 4.5, 1, .5F, 0);
        assertEquals(4.5, point.xCoord, 1e-9);
        assertEquals(1.62, point.yCoord, 1e-9);
        assertEquals(0, point.zCoord, 1e-9);
    }

    @Test public void sharedMathStaysBoundedAndSeeded() {
        assertEquals(-180F, RotationMath.wrap(180F), 0F);
        assertEquals(-180F, RotationMath.wrap(-180F), 0F);
        RotationRandom first = new RotationRandom(1, 2, 3, 4), second = new RotationRandom(1, 2, 3, 4);
        for (int i=0; i<20; i++) {
            float a=first.interval(-2,3), b=second.interval(-2,3);
            assertEquals(a,b,0);
            assertTrue(a>=-2 && a<3);
        }
        assertTrue(Float.isFinite(AimNoise.sample(-3.25F)));
    }

}
