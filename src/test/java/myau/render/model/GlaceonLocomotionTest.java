package myau.render.model;

import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import static org.junit.Assert.*;

/**
 * Milestone D focused foundation tests for locomotion math and rig loading.
 * Isolated from production services; never touches Myau.initialize / system keyring.
 */
public class GlaceonLocomotionTest {
    private static final float EPS = 1e-6f;

    private static void assertAllZero(GlaceonLocomotionPose.Pose p, String msg) {
        assertEquals(msg + ": hipLrx", 0f, p.hipLrx, EPS);
        assertEquals(msg + ": hipLry", 0f, p.hipLry, EPS);
        assertEquals(msg + ": hipLrz", 0f, p.hipLrz, EPS);
        assertEquals(msg + ": hipRrx", 0f, p.hipRrx, EPS);
        assertEquals(msg + ": hipRry", 0f, p.hipRry, EPS);
        assertEquals(msg + ": hipRrz", 0f, p.hipRrz, EPS);
        assertEquals(msg + ": kneeLrx", 0f, p.kneeLrx, EPS);
        assertEquals(msg + ": spine3rx", 0f, p.spine3rx, EPS);
        assertEquals(msg + ": spine3ry", 0f, p.spine3ry, EPS);
        assertEquals(msg + ": spine3rz", 0f, p.spine3rz, EPS);
        assertEquals(msg + ": tail1ry", 0f, p.tail1ry, EPS);
        assertEquals(msg + ": ear1Rry", 0f, p.ear1Rry, EPS);
        assertEquals(msg + ": ear1Lry", 0f, p.ear1Lry, EPS);
        assertEquals(msg + ": hair1Rry", 0f, p.hair1Rry, EPS);
        assertEquals(msg + ": hair1Lry", 0f, p.hair1Lry, EPS);
        assertTrue(msg + ": maxAbs but not zero", p.maxAbs() < EPS);
    }

    @Test public void modeDeclaredAsSneakNotSneek() {
        final boolean hasSneak = Arrays.stream(GlaceonLocomotion.Mode.values())
                .anyMatch(m -> m.name().equals("SNEAK"));
        final boolean hasSneek = Arrays.stream(GlaceonLocomotion.Mode.values())
                .anyMatch(m -> m.name().equals("SNEEK"));
        assertTrue("Mode must declare SNEAK", hasSneak);
        assertFalse("Mode must not declare SNEEK typo", hasSneek);
    }

    @Test public void resolveSneakReturnsSneakNotSneek() {
        GlaceonLocomotion.Mode mode = GlaceonLocomotion.resolveMode(true, 0f, false, true, 0f);
        assertEquals(GlaceonLocomotion.Mode.SNEAK, mode);
    }

    @Test public void idleExactNeutralAllZero() {
        GlaceonLocomotionPose.Pose pose = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.NONE, 0f, 0f, 0f, 0f, true,
                false, false, 0f, 0f, 0f, 0f, pose);
        assertAllZero(pose, "idle with moveFactor=0 must be exact neutral");
    }

    @Test public void idleExactNeutralNonzeroTime() {
        GlaceonLocomotionPose.Pose pose = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.NONE, 123.45f, 0.5f, 0f, 0f, true,
                false, false, 0f, 0f, 0f, 0f, pose);
        assertAllZero(pose, "idle at nonzero time with moveFactor=0 must be exact neutral");
    }

    @Test public void stationarySneakHasNonzeroSpineCrouch() {
        GlaceonLocomotionPose.Pose pose = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.SNEAK, 0f, 0f, 0f, 0f, true,
                false, true, 0f, 0f, 0f, 0f, pose);
        assertEquals("crouch lowers the body", 0.10f, pose.offsetY, EPS);
        assertTrue("sneak pose should be nonzero", pose.maxAbs() > 0.5f);
    }

    @Test public void stationarySneakKneeBend() {
        GlaceonLocomotionPose.Pose pose = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.SNEAK, 0f, 0f, 0f, 0f, true,
                false, true, 0f, 0f, 0f, 0f, pose);
        assertTrue("left knee flexes forward", pose.kneeLrx > 50f);
        assertTrue("right knee flexes forward", pose.kneeRrx > 50f);
        assertEquals("knee flexion does not roll the leg", 0f, pose.kneeLrz, EPS);
        assertTrue("left hip bends", pose.hipLrx < -25f);
    }

    @Test public void movingSneakHasCrouch() {
        GlaceonLocomotionPose.Pose pose = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.SNEAK, 0f, 0f, 1f, 0f, true,
                false, true, 0.5f, 0f, 0f, 0f, pose);
        assertEquals("moving sneak remains lowered", 0.10f, pose.offsetY, EPS);
    }

    @Test public void jumpUpNonzeroTuck() {
        GlaceonLocomotionPose.Pose pose = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.JUMP_UP, 0f, 0f, 1f, 0.5f, false,
                false, false, 0f, 0f, 0f, 0f, pose);
        // airTuckAmount(0.5) = 0.4; AIR_TUCK_DEG=5; left=-5*0.4*1=-2, right=+2
        assertTrue("jump left hip bends", pose.hipLrx < -8f);
        assertTrue("jump right knee bends", pose.kneeRrx > 10f);
        assertTrue("jump tuck nonzero", Math.abs(pose.hipLrx) > 0.1f);
    }

    @Test public void jumpFallNonzeroTuck() {
        GlaceonLocomotionPose.Pose pose = new GlaceonLocomotionPose.Pose();
        // falling at 4 blocks/tick -> airTuckAmount = min(1, 4/8) = 0.5
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.JUMP_FALL, 0f, 0f, 1f, -0.2f, false,
                false, false, 0f, 0f, 0f, 0f, pose);
        assertTrue("fall left knee bends", pose.kneeLrx > 14f);
        assertTrue("fall right knee bends", pose.kneeRrx > 10f);
    }

    @Test public void fallAmountScalesWithSpeed() {
        GlaceonLocomotionPose.Pose p1 = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.Pose p2 = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.JUMP_FALL, 0f, 0f, 1f, -0.2f, false,
                false, false, 0f, 0f, 0f, 0f, p1);
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.JUMP_FALL, 0f, 0f, 1f, -0.4f, false,
                false, false, 0f, 0f, 0f, 0f, p2);
        // -2: airTuck=min(1,2/8)=0.25 -> -5*0.25=-1.25
        // -8: airTuck=min(1,8/8)=1.0 -> -5*1.0=-5
        assertTrue("moderate fall bends knees", p1.kneeLrx > 14f);
        assertTrue("faster fall bends knees more", p2.kneeLrx > p1.kneeLrx);
        
    }

    @Test public void airborneZeroVelocityTinyTuck() {
        GlaceonLocomotionPose.Pose pose = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.AIRBORNE, 0f, 0f, 1f, 0f, false,
                false, false, 0f, 0f, 0f, 0f, pose);
        // airTuckAmount(0) = 0.15; rx = -5*0.15*1 = -0.75
        assertTrue("apex keeps a bent leg", pose.kneeLrx > 0f);
    }

    @Test public void sameTimeSameModeSamePose() {
        GlaceonLocomotionPose.Pose p1 = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.Pose p2 = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.WALK, 1.5f, 0.25f, 1f, 0f, true,
                false, false, 0.8f, 0f, 0f, 0f, p1);
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.WALK, 1.5f, 0.25f, 1f, 0f, true,
                false, false, 0.8f, 0f, 0f, 0f, p2);
        assertEquals("hipLrx deterministic", p1.hipLrx, p2.hipLrx, EPS);
        assertEquals("spine3ry deterministic", p1.spine3ry, p2.spine3ry, EPS);
        assertEquals("tail1ry deterministic", p1.tail1ry, p2.tail1ry, EPS);
        assertEquals("ear1Rry deterministic", p1.ear1Rry, p2.ear1Rry, EPS);
        assertEquals("hair1Rry deterministic", p1.hair1Rry, p2.hair1Rry, EPS);
    }

    @Test public void walkPhaseAdvancing() {
        GlaceonLocomotionPose.Pose p1 = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.Pose p2 = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.WALK, 0f, 0f, 1f, 0f, true,
                false, false, 1f, 0f, 0f, 0f, p1);
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.WALK, 0.1f, 0f, 1f, 0f, true,
                false, false, 1f, 0f, 0f, 0f, p2);
        assertNotEquals("stride advances", p1.hipLrx, p2.hipLrx, EPS);
        assertTrue("phase 0.1: sin(0.55) nonzero -> hipLrx nonzero", Math.abs(p2.hipLrx) > 0.01f);
    }

    @Test public void zeroLimbSwingIsNoneNotWalk() {
        GlaceonLocomotion.Mode mode = GlaceonLocomotion.resolveMode(true, 0f, false, false, 0f);
        assertEquals(GlaceonLocomotion.Mode.NONE, mode);
    }

    @Test public void sprintModeRequiresSprintingAndLimbSwing() {
        GlaceonLocomotion.Mode m1 = GlaceonLocomotion.resolveMode(true, 0f, true, false, 0.001f);
        assertEquals(GlaceonLocomotion.Mode.NONE, m1);
        GlaceonLocomotion.Mode m2 = GlaceonLocomotion.resolveMode(true, 0f, true, false, 0.02f);
        assertEquals(GlaceonLocomotion.Mode.SPRINT, m2);
    }

    @Test public void earFollowsHeadYaw() {
        GlaceonLocomotionPose.Pose p1 = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.Pose p2 = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.WALK, 0f, 0f, 1f, 0f, true,
                false, false, 1f, 0f, 0f, 0f, p1);
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.WALK, 0f, 0f, 1f, 0f, true,
                false, false, 1f, 90f, 0f, 0f, p2);
        assertTrue("head yaw influences ear", Math.abs(p2.ear1Rry - p1.ear1Rry) > 0.1f);
    }

    @Test(expected = IllegalArgumentException.class)
    public void fillNullPoseThrows() {
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.NONE, 0f, 0f, 0f, 0f, true,
                false, false, 0f, 0f, 0f, 0f, null);
    }

    @Test(expected = IllegalArgumentException.class)
    public void legRotationNullOutThrows() {
        GlaceonLocomotion.legRotation(GlaceonLocomotion.Mode.WALK, 0f, true, 1f, 0f, null);
    }

    @Test(expected = IllegalArgumentException.class)
    public void fillNonfiniteLookThrows() {
        GlaceonLocomotionPose.Pose pose = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.fill(GlaceonLocomotion.Mode.NONE, 0f, 0f, 0f, 0f, true,
                false, false, 0f, Float.NaN, 0f, 0f, pose);
    }

    @Test public void gaitPhaseWalkNonzero() {
        float phase = GlaceonLocomotion.gaitPhase(GlaceonLocomotion.Mode.WALK, 1f, 0f);
        assertEquals("walk phase at t=1: 5.5 rad", 5.5f, phase, EPS);
    }

    @Test public void gaitPhaseSprintFasterThanWalk() {
        float walk = GlaceonLocomotion.gaitPhase(GlaceonLocomotion.Mode.WALK, 1f, 0f);
        float sprint = GlaceonLocomotion.gaitPhase(GlaceonLocomotion.Mode.SPRINT, 1f, 0f);
        assertTrue("sprint > walk", sprint > walk);
        assertEquals("sprint phase = 8.5", 8.5f, sprint, EPS);
    }

    @Test public void gaitPhaseAirborneZeroByDesign() {
        // gaitPhase returns 0 for airborne modes BY DESIGN:
        // air pose uses velocity, not walking phase.
        float jump = GlaceonLocomotion.gaitPhase(GlaceonLocomotion.Mode.JUMP_UP, 1f, 0f);
        float fall = GlaceonLocomotion.gaitPhase(GlaceonLocomotion.Mode.JUMP_FALL, 1f, 0f);
        float air = GlaceonLocomotion.gaitPhase(GlaceonLocomotion.Mode.AIRBORNE, 1f, 0f);
        assertEquals(0f, jump, EPS);
        assertEquals(0f, fall, EPS);
        assertEquals(0f, air, EPS);
    }

    @Test public void gaitPhaseSneakNonzero() {
        float phase = GlaceonLocomotion.gaitPhase(GlaceonLocomotion.Mode.SNEAK, 1f, 0f);
        assertEquals("sneak phase = 3.0", 3.0f, phase, EPS);
    }

    @Test public void landingProgressZeroAtLand() {
        assertEquals(0f, GlaceonLocomotion.landingProgress(0f), EPS);
    }

    @Test public void landingProgressOneAfterDuration() {
        assertEquals(1f, GlaceonLocomotion.landingProgress(0.3f), EPS);
    }

    @Test public void isLandingTrueInWindow() {
        assertTrue(GlaceonLocomotion.isLanding(0.1f));
        assertFalse(GlaceonLocomotion.isLanding(0.3f));
        assertFalse(GlaceonLocomotion.isLanding(-0.1f));
    }
}

