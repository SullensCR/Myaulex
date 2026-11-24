package myau.render.model;

import static org.junit.Assert.*;

import org.junit.Test;

/** Milestone B head/neck distribution, clamps and wrap. */
public class GlaceonHeadTest {
    @Test public void yawWrapsBeforeClamping() {
        assertEquals(80f, GlaceonHead.clampYaw(179f), 0.0001f);
        assertEquals(80f, GlaceonHead.clampYaw(540f), 0.0001f);
        // -200 wraps to +160 (shortest arc), so it clamps to the same +80 limit.
        assertEquals(80f, GlaceonHead.clampYaw(-200f), 0.0001f);
        assertEquals(-80f, GlaceonHead.clampYaw(260f), 0.0001f);
        assertEquals(180f, GlaceonHead.wrapYaw(-180f), 0.0001f);
        assertEquals(0f, GlaceonHead.wrapYaw(360f), 0.0001f);
        assertEquals(90f, GlaceonHead.wrapYaw(450f), 0.0001f);
    }

    @Test public void pitchClampsAndNeutralIsStable() {
        assertEquals(65f, GlaceonHead.clampPitch(200f), 0.0001f);
        assertEquals(-55f, GlaceonHead.clampPitch(-200f), 0.0001f);
        assertEquals(0f, GlaceonHead.clampYaw(0f), 0f);
        assertEquals(0f, GlaceonHead.clampPitch(0f), 0f);
        assertEquals(0f, GlaceonHead.neckYaw(0f), 0f);
        assertEquals(0f, GlaceonHead.headYaw(0f), 0f);
    }

    @Test public void nonfiniteInputsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> GlaceonHead.wrapYaw(Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> GlaceonHead.clampPitch(Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> GlaceonHead.interpolateYaw(0, Float.NaN, 0.5f));
    }

    @Test public void distributionSumsToTheClampedTotal() {
        assertEquals(GlaceonHead.clampYaw(120f), GlaceonHead.neckYaw(120f) + GlaceonHead.headYaw(120f), 1e-5f);
        assertEquals(GlaceonHead.clampPitch(-120f), GlaceonHead.neckPitch(-120f) + GlaceonHead.headPitch(-120f), 1e-5f);
        assertEquals(80f, GlaceonHead.neckYaw(120f) + GlaceonHead.headYaw(120f), 1e-5f);
        assertTrue(GlaceonHead.neckYaw(60f) > 0 && GlaceonHead.headYaw(60f) > GlaceonHead.neckYaw(60f));
    }

    @Test public void extraRotationIsModelSpaceYawThenPitch() {
        // Model space: face is +Z, up is +Y, side is X. Pure yaw must
        // turn the face horizontally (up component stays 0) and pure
        // pitch must move it vertically (side component stays 0).
        myau.platform.math.Matrix4f yawOnly = GlaceonHead.extraRotation(60f, 0f, null);
        myau.platform.math.Vector4f face = myau.platform.math.Matrix4f.transform(yawOnly,
                new myau.platform.math.Vector4f(0f, 0f, 1f, 0f), null);
        assertEquals(Math.sin(Math.toRadians(60)), face.x, 1e-5f);
        assertEquals(0f, face.y, 1e-5f);
        assertEquals(Math.cos(Math.toRadians(60)), face.z, 1e-5f);
        myau.platform.math.Vector4f up = myau.platform.math.Matrix4f.transform(yawOnly,
                new myau.platform.math.Vector4f(0f, 1f, 0f, 0f), null);
        assertEquals(0f, up.x, 1e-5f);
        assertEquals(1f, up.y, 1e-5f);
        assertEquals(0f, up.z, 1e-5f);

        myau.platform.math.Matrix4f pitchOnly = GlaceonHead.extraRotation(0f, 30f, null);
        face = myau.platform.math.Matrix4f.transform(pitchOnly,
                new myau.platform.math.Vector4f(0f, 0f, 1f, 0f), null);
        assertEquals(0f, face.x, 1e-5f);
        assertEquals(-Math.sin(Math.toRadians(30)), face.y, 1e-5f);
        assertEquals(Math.cos(Math.toRadians(30)), face.z, 1e-5f);
    }

    @Test public void yawInterpolationTakesTheShortestArc() {
        // 179 -> -179 must pass through 180, not swing back through 0.
        float mid = GlaceonHead.interpolateYaw(179f, -179f, 0.5f);
        assertTrue(Math.abs(Math.abs(mid) - 180f) < 1e-4f);
        float small = GlaceonHead.interpolateYaw(170f, -170f, 0.25f);
        assertTrue(Math.abs(small) > 170f);
    }
}
