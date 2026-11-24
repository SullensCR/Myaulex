package myau.render.model;

import static org.junit.Assert.*;

import org.junit.Test;

/** Deterministic fixed-camera look track: endpoints, continuity, clamps. */
public class HeadLookMotionTest {
    @Test public void endpointsAndNeutralKeysReturnToNeutral() {
        assertEquals(HeadLookMotion.NEUTRAL, HeadLookMotion.sample(0f, 4f));
        assertEquals(HeadLookMotion.NEUTRAL, HeadLookMotion.sample(4f, 4f));
        assertEquals(HeadLookMotion.NEUTRAL, HeadLookMotion.sample(1.6f, 4f));
        assertEquals(-30f, HeadLookMotion.sampleProgress(0.5f).yawDeg(), 1e-4f);
    }

    @Test public void keyframesHitTheDocumentedExtremes() {
        assertEquals(60f, HeadLookMotion.sampleProgress(0.2f).yawDeg(), 1e-4f);
        assertEquals(-60f, HeadLookMotion.sampleProgress(0.6f).yawDeg(), 1e-4f);
        assertEquals(-25f, HeadLookMotion.sampleProgress(0.8f).pitchDeg(), 1e-4f);
        // Midpoint between keyframes is smoothstep-eased, not linear.
        float mid = HeadLookMotion.sampleProgress(0.1f).yawDeg();
        assertTrue(mid > 0 && mid < 60);
        assertEquals(mid, HeadLookMotion.sample(0.4f, 4f).yawDeg(), 0f);
    }

    @Test public void denseSamplingIsContinuousAndClamped() {
        float previousYaw = HeadLookMotion.sampleProgress(0f).yawDeg();
        float previousPitch = HeadLookMotion.sampleProgress(0f).pitchDeg();
        for (int i = 1; i <= 128; i++) {
            HeadLookMotion.Pose pose = HeadLookMotion.sampleProgress(i / 128f);
            assertTrue(pose.yawDeg() >= GlaceonHead.MIN_YAW_DEG - 1e-5f
                    && pose.yawDeg() <= GlaceonHead.MAX_YAW_DEG + 1e-5f);
            assertTrue(pose.pitchDeg() >= GlaceonHead.MIN_PITCH_DEG - 1e-5f
                    && pose.pitchDeg() <= GlaceonHead.MAX_PITCH_DEG + 1e-5f);
            // Shortest-arc max step for the 60-degree key spacing stays small.
            float delta = Math.abs(pose.yawDeg() - previousYaw);
            assertTrue("yaw step " + delta + " at " + i, delta < 10f);
            previousYaw = pose.yawDeg();
            previousPitch = pose.pitchDeg();
        }
        assertEquals(0f, previousPitch, 1e-5f);
    }

    @Test public void samplingIsRepeatableAndValidatesInputs() {
        for (int i = 0; i < 32; i++) {
            float time = i * 4f / 32f;
            assertEquals(HeadLookMotion.sample(time, 4f), HeadLookMotion.sample(time, 4f));
        }
        assertThrows(IllegalArgumentException.class, () -> HeadLookMotion.sample(Float.NaN, 4f));
        assertThrows(IllegalArgumentException.class, () -> HeadLookMotion.sample(0f, 0f));
        assertThrows(IllegalArgumentException.class, () -> HeadLookMotion.sampleProgress(Float.NaN));
    }
}
