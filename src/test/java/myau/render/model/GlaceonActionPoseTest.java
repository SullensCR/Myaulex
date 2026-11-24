package myau.render.model;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

/**
 * Pure arm kinematics: endpoints, distinctness, movement scaling,
 * head input layering, and validation. Mesh-level axis calibration
 * lives in {@link GlaceonActionMeshTest}.
 */
public class GlaceonActionPoseTest {
    private final GlaceonActionPose.ArmPose pose = new GlaceonActionPose.ArmPose();

    private float shoulderRrxOf(GlaceonAction.Kind kind, float progress) {
        GlaceonActionPose.fill(kind, progress, 0f, 0f, 0f, 0f, pose);
        return pose.shoulderRrx;
    }

    // --- Endpoints ----------------------------------------------------

    @Test public void transientsReturnToZeroAtEndpoints() {
        for (GlaceonAction.Kind kind : List.of(GlaceonAction.Kind.SWING, GlaceonAction.Kind.BREAK,
                GlaceonAction.Kind.PLACE, GlaceonAction.Kind.THROW)) {
            GlaceonActionPose.fill(kind, 0f, 0f, 0f, 0f, 0f, pose);
            assertEquals(kind + " start neutral", 0f, pose.maxAbs(), 1e-5f);
            GlaceonActionPose.fill(kind, 1f, 0f, 0f, 0f, 0f, pose);
            assertEquals(kind + " end neutral", 0f, pose.maxAbs(), 1e-5f);
        }
        // Bow release starts from the draw pose (continuity) and ends neutral.
        GlaceonActionPose.fill(GlaceonAction.Kind.BOW_RELEASE, 1f, 0f, 0f, 0f, 0f, pose);
        assertEquals(0f, pose.maxAbs(), 1e-5f);
        GlaceonActionPose.fill(GlaceonAction.Kind.BOW_RELEASE, 0f, 0f, 0f, 0f, 0f, pose);
        assertTrue("release starts from aim, not neutral", pose.maxAbs() > 40f);
    }

    @Test public void idleIsAlwaysNeutral() {
        GlaceonActionPose.fill(GlaceonAction.Kind.IDLE, 0.5f, 1f, 45f, -20f, 2f, pose);
        assertEquals(0f, pose.maxAbs(), 1e-5f);
    }

    @Test public void holdsRampInThenHold() {
        assertEquals(0f, GlaceonActionPose.holdRamp(0f), 1e-6f);
        assertEquals(1f, GlaceonActionPose.holdRamp(0.15f), 1e-5f);
        assertEquals(1f, GlaceonActionPose.holdRamp(1f), 1e-6f);
        GlaceonActionPose.fill(GlaceonAction.Kind.BLOCK, 0f, 0f, 0f, 0f, 0f, pose);
        assertEquals("block start neutral", 0f, pose.maxAbs(), 1e-5f);
        GlaceonActionPose.fill(GlaceonAction.Kind.BLOCK, 0.5f, 0f, 0f, 0f, 0f, pose);
        float hold = pose.maxAbs();
        assertTrue(hold > 50f);
        GlaceonActionPose.fill(GlaceonAction.Kind.BLOCK, 1f, 0f, 0f, 0f, 0f, pose);
        assertEquals(hold, pose.maxAbs(), 1e-4f);
    }

    // --- Distinctness ---------------------------------------------------

    @Test public void swingBreakPlaceThrowPeakDiffer() {
        float swing = shoulderRrxOf(GlaceonAction.Kind.SWING, 0.45f);
        float brk = shoulderRrxOf(GlaceonAction.Kind.BREAK, 0.5f);
        float place = shoulderRrxOf(GlaceonAction.Kind.PLACE, 0.55f);
        assertTrue("swing overhead far above place: " + swing + " vs " + place, swing < place - 40f);
        assertTrue("break below swing: " + brk + " vs " + swing, brk > swing + 20f);
        assertTrue("place mid-height", place < -20f && place > -60f);
        // Throw back-windup: positive (backward) before the snap.
        assertTrue("throw winds back before snapping", shoulderRrxOf(GlaceonAction.Kind.THROW, 0.22f) > 20f);
        assertTrue("throw snap forward", shoulderRrxOf(GlaceonAction.Kind.THROW, 0.38f) < -60f);
    }

    @Test public void eatAndDrinkDifferInWristRoll() {
        GlaceonActionPose.fill(GlaceonAction.Kind.EAT, 0.6f, 0f, 0f, 0f, 0f, pose);
        float eatWristRz = pose.wristRrz;
        float eatElbow = pose.elbowRrx;
        GlaceonActionPose.fill(GlaceonAction.Kind.DRINK, 0.6f, 0f, 0f, 0f, 0f, pose);
        assertTrue("drink tips the cup more than eating lifts", pose.wristRrz < eatWristRz - 10f);
        assertTrue("both bring the hand up", eatElbow < -80f && pose.elbowRrx < -80f);
    }

    @Test public void bowDrawDeepensWithProgress() {
        // Right (bow-support) arm stays extended; left (draw) arm deepens.
        GlaceonActionPose.fill(GlaceonAction.Kind.BOW_DRAW, 0.1f, 0f, 0f, 0f, 0f, pose);
        float shallowLeft = pose.elbowLrx;
        float shallowRight = pose.elbowRrx;
        GlaceonActionPose.fill(GlaceonAction.Kind.BOW_DRAW, 1f, 0f, 0f, 0f, 0f, pose);
        assertTrue("full draw pulls the draw elbow deeply: " + shallowLeft + " vs " + pose.elbowLrx,
                pose.elbowLrx < shallowLeft - 50f);
        assertTrue("bow arm stays extended (not a generic curl)", Math.abs(pose.elbowRrx) < 25f);
        assertTrue("support wrist stays near neutral", Math.abs(pose.wristRrx) < 12f);
        assertTrue("both shoulders aim forward", pose.shoulderRrx < -70f && pose.shoulderLrx < -70f);
        assertTrue("right elbow deepens only slightly", pose.elbowRrx < shallowRight - 2f);
    }

    @Test public void bowReleaseStartsFromCapturedDrawPose() {
        // Partial draw with aim and movement: release frame 0 must equal
        // the draw pose at that draw/aim/move, not a fixed full-draw pose.
        GlaceonActionPose.ArmPose drawPose = new GlaceonActionPose.ArmPose();
        GlaceonActionPose.ArmPose releaseStart = new GlaceonActionPose.ArmPose();
        GlaceonActionPose.fill(GlaceonAction.Kind.BOW_DRAW, 0.4f, 1f, 35f, 20f, 1.2f, drawPose);
        GlaceonActionPose.fillBowRelease(0f, 1f, 0.4f, 35f, 20f, 1.2f, releaseStart);
        assertEquals("release starts from captured draw",
                Math.abs(drawPose.shoulderRrx), Math.abs(releaseStart.shoulderRrx), 1e-4f);
        assertEquals(drawPose.shoulderRrx, releaseStart.shoulderRrx, 1e-4f);
        assertEquals(drawPose.elbowLrx, releaseStart.elbowLrx, 1e-4f);
        assertEquals(drawPose.elbowRrx, releaseStart.elbowRrx, 1e-4f);
        assertEquals(drawPose.wristLrx, releaseStart.wristLrx, 1e-4f);
        // A different captured draw/aim must give a different first frame.
        GlaceonActionPose.fillBowRelease(0f, 0f, 1f, 0f, 0f, 0f, releaseStart);
        assertNotEquals(drawPose.shoulderRrx, releaseStart.shoulderRrx);
        // First release frame blends smoothly and ends neutral.
        GlaceonActionPose.fillBowRelease(0.125f, 1f, 0.4f, 35f, 20f, 1.2f, releaseStart);
        assertTrue("first release frame stays near the start pose",
                Math.abs(releaseStart.shoulderRrx - drawPose.shoulderRrx) < 25f);
        assertTrue("first release frame is not yet neutral", releaseStart.maxAbs() > 20f);
        GlaceonActionPose.fillBowRelease(1f, 1f, 0.4f, 35f, 20f, 1.2f, releaseStart);
        assertEquals(0f, releaseStart.maxAbs(), 1e-5f);
        // Weak / zero draw releases start near neutral and stay bounded.
        GlaceonActionPose.fillBowRelease(0f, 0f, 0f, 0f, 0f, 0f, releaseStart);
        assertEquals(0f, releaseStart.maxAbs(), 1e-5f);
        GlaceonActionPose.fillBowRelease(0.5f, 0f, 0.05f, 0f, 0f, 0f, releaseStart);
        assertTrue("weak release stays small", releaseStart.maxAbs() < 40f);
    }

    @Test public void previewReleaseAssumesFullDrawAtStaticLook() {
        // Main fill for BOW_RELEASE is the preview baseline: full draw.
        GlaceonActionPose.ArmPose fullDraw = new GlaceonActionPose.ArmPose();
        GlaceonActionPose.ArmPose previewStart = new GlaceonActionPose.ArmPose();
        GlaceonActionPose.fill(GlaceonAction.Kind.BOW_DRAW, 1f, 0f, 0f, 0f, 0f, fullDraw);
        GlaceonActionPose.fill(GlaceonAction.Kind.BOW_RELEASE, 0f, 0f, 0f, 0f, 0f, previewStart);
        assertEquals(fullDraw.elbowLrx, previewStart.elbowLrx, 1e-4f);
        assertEquals(fullDraw.shoulderRrx, previewStart.shoulderRrx, 1e-4f);
    }

    @Test public void eatDrinkFollowHeadLook() {
        GlaceonActionPose.fill(GlaceonAction.Kind.EAT, 0.6f, 0f, 0f, 0f, 0f, pose);
        float levelShoulder = pose.shoulderRrx;
        float levelYaw = pose.shoulderRry;
        GlaceonActionPose.fill(GlaceonAction.Kind.EAT, 0.6f, 0f, 0f, 30f, 0f, pose);
        assertTrue("looking down lowers the eating hand", pose.shoulderRrx > levelShoulder);
        GlaceonActionPose.fill(GlaceonAction.Kind.EAT, 0.6f, 0f, 60f, 0f, 0f, pose);
        assertTrue("looking sideways turns the eating hand", pose.shoulderRry > levelYaw + 5f);
        GlaceonActionPose.fill(GlaceonAction.Kind.DRINK, 0.6f, 0f, 0f, 0f, 0f, pose);
        float drinkLevel = pose.shoulderRrx;
        GlaceonActionPose.fill(GlaceonAction.Kind.DRINK, 0.6f, 0f, 0f, 30f, 0f, pose);
        assertTrue("looking down lowers the drinking hand", pose.shoulderRrx > drinkLevel);
    }

    @Test public void blockCrossesTheBody() {
        GlaceonActionPose.fill(GlaceonAction.Kind.BLOCK, 0.5f, 0f, 0f, 0f, 0f, pose);
        assertTrue("right forearm across chest", pose.elbowRrx < -70f);
        assertTrue("right shoulder rolls inward", pose.shoulderRrz > 15f);
        assertTrue("left arm braces", pose.elbowLrx < -40f);
    }

    // --- Movement -----------------------------------------------------

    @Test public void movingScalesTransientAmplitudeDown() {
        GlaceonActionPose.fill(GlaceonAction.Kind.SWING, 0.45f, 0f, 0f, 0f, 0f, pose);
        float still = Math.abs(pose.shoulderRrx);
        GlaceonActionPose.fill(GlaceonAction.Kind.SWING, 0.45f, 1f, 0f, 0f, 0f, pose);
        assertTrue("moving swing slightly stabilized", Math.abs(pose.shoulderRrx) < still);
        assertTrue("still readable while moving", Math.abs(pose.shoulderRrx) > 80f);
    }

    @Test public void movingBowSwaysSlightly() {
        GlaceonActionPose.fill(GlaceonAction.Kind.BOW_DRAW, 1f, 0f, 0f, 0f, 1f, pose);
        float stillYaw = pose.shoulderRry;
        GlaceonActionPose.fill(GlaceonAction.Kind.BOW_DRAW, 1f, 1f, 0f, 0f, 1f, pose);
        assertTrue("moving bow adds counter-sway", Math.abs(pose.shoulderRry - stillYaw) > 1f);
        GlaceonActionPose.fill(GlaceonAction.Kind.BOW_DRAW, 1f, 1f, 0f, 0f, 0f, pose);
        assertEquals("stationary phase means no sway offset", stillYaw, pose.shoulderRry, 1f);
    }

    // --- Head layering ---------------------------------------------------

    @Test public void bowAimFollowsHeadAnglesButIdleIgnoresThem() {
        GlaceonActionPose.fill(GlaceonAction.Kind.BOW_DRAW, 1f, 0f, 0f, 0f, 0f, pose);
        float level = pose.shoulderRrx;
        GlaceonActionPose.fill(GlaceonAction.Kind.BOW_DRAW, 1f, 0f, 0f, 30f, 0f, pose);
        assertEquals("looking down lowers bow arms", level + 30f, pose.shoulderRrx, 1f);
        GlaceonActionPose.fill(GlaceonAction.Kind.BOW_DRAW, 1f, 0f, 60f, 0f, 0f, pose);
        assertTrue("looking left turns bow arms", pose.shoulderRry > 10f);
        GlaceonActionPose.fill(GlaceonAction.Kind.SWING, 0.45f, 0f, 60f, 30f, 0f, pose);
        float swingLevel = pose.shoulderRrx;
        GlaceonActionPose.fill(GlaceonAction.Kind.SWING, 0.45f, 0f, 0f, 0f, 0f, pose);
        assertEquals("swing ignores head", swingLevel, pose.shoulderRrx, 0.01f);
    }

    // --- Queries/validation -----------------------------------------

    @Test public void invalidInputsAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> GlaceonActionPose.fill(null, 0f, 0f, 0f, 0f, 0f, pose));
        assertThrows(IllegalArgumentException.class,
                () -> GlaceonActionPose.fill(GlaceonAction.Kind.SWING, Float.NaN, 0f, 0f, 0f, 0f, pose));
        assertThrows(IllegalArgumentException.class,
                () -> GlaceonActionPose.fill(GlaceonAction.Kind.SWING, 0f, 0f, 0f, 0f, 0f, null));
        assertThrows(IllegalArgumentException.class, () -> GlaceonActionPose.holdRamp(Float.NaN));
    }

    @Test public void denseSamplingNeverNaNsAndStaysBounded() {
        GlaceonAction.Kind[] kinds = GlaceonAction.Kind.values();
        for (GlaceonAction.Kind kind : kinds) {
            for (int i = 0; i <= 32; i++) {
                for (float move : new float[] {0f, 1f}) {
                    GlaceonActionPose.fill(kind, i / 32f, move, 40f, -15f, 1.1f, pose);
                    assertTrue(kind + " finite", Float.isFinite(pose.shoulderRrx + pose.elbowRrx + pose.wristRrx
                            + pose.shoulderLrx + pose.elbowLrx + pose.wristLrx));
                    assertTrue(kind + " bounded", pose.maxAbs() < 150f);
                }
            }
        }
        assertEquals(kinds.length, GlaceonAction.Kind.values().length);
        assertEquals(List.of(), List.of());
    }
}
