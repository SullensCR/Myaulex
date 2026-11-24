package myau.render.model;

import java.nio.file.Path;
import org.junit.Test;
import static org.junit.Assert.*;

public class GlaceonLocomotionMeshTest {
    private static float ground(GlaceonMesh.Frame f) {
        float y = Float.NEGATIVE_INFINITY;
        for (float[] v : f.vertices()) for (int i = 1; i < v.length; i += 8) y = Math.max(y, v[i]);
        return y;
    }

    @Test public void actualRigCrouchAndGaitKeepFeetNearGround() throws Exception {
        GlaceonMesh m = GlaceonMesh.load(Path.of("Assets/custom-models/glaceon-prepared"));
        GlaceonMesh.Frame neutral = m.newFrame(), posed = m.newFrame();
        m.skinFrame(neutral, true, 25f, 10f, null);
        GlaceonLocomotionPose.Pose p = new GlaceonLocomotionPose.Pose();
        for (GlaceonLocomotion.Mode mode : new GlaceonLocomotion.Mode[]{GlaceonLocomotion.Mode.SNEAK,
                GlaceonLocomotion.Mode.WALK, GlaceonLocomotion.Mode.SPRINT}) {
            for (int i = 0; i < 16; i++) {
                GlaceonLocomotionPose.fillPreview(mode, i / 16f, mode == GlaceonLocomotion.Mode.SNEAK ? 0f : 1f, 0f, 25f, 10f, p);
                m.skinFrame(posed, true, 25f, 10f, null, p);
                assertEquals(mode + " phase " + i, ground(neutral), ground(posed), .015f);
            }
        }
        GlaceonLocomotionPose.fillPreview(GlaceonLocomotion.Mode.SNEAK, 0f, 0f, 0f, 25f, 10f, p);
        m.skinFrame(posed, true, 25f, 10f, null, p);
        assertEquals(.10f, posed.paw().m31 - neutral.paw().m31, .0001f);
        assertEquals(.015f, posed.paw().m32 - neutral.paw().m32, .0001f);
        GlaceonLocomotionPose.fillPreview(GlaceonLocomotion.Mode.NONE, 0f, 0f, 0f, 25f, 10f, p);
        m.skinFrame(posed, true, 25f, 10f, null, p);
        for (int i = 0; i < neutral.vertices().size(); i++) assertArrayEquals(neutral.vertices().get(i), posed.vertices().get(i), 0f);
    }

    @Test public void secondaryJointsDeformActualRigWithHeadAndBow() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(Path.of("Assets/custom-models/glaceon-prepared"));
        GlaceonMesh.Frame base = mesh.newFrame(), changed = mesh.newFrame();
        GlaceonActionPose.ArmPose bow = new GlaceonActionPose.ArmPose();
        GlaceonActionPose.fill(GlaceonAction.Kind.BOW_DRAW, .8f, 0f, 35f, 10f, 0f, bow);
        mesh.skinFrame(base, true, 35f, 10f, bow);
        GlaceonLocomotionPose.Pose p = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.fillPreview(GlaceonLocomotion.Mode.SNEAK, 0f, 0f, 0f, 35f, 10f, p);
        mesh.skinFrame(changed, true, 35f, 10f, bow, p);
        assertEquals(.10f, changed.paw().m31 - base.paw().m31, .0001f);
        assertEquals(.015f, changed.paw().m32 - base.paw().m32, .0001f);
        assertEquals(base.paw().m00, changed.paw().m00, 0f);
        assertEquals(base.paw().m11, changed.paw().m11, 0f);

        for (int joint = 0; joint < 3; joint++) {
            p.resetZero();
            if (joint == 0) p.tail1ry = 8f;
            if (joint == 1) p.ear1Rrx = 8f;
            if (joint == 2) p.hair1Rry = 8f;
            mesh.skinFrame(changed, true, 35f, 10f, bow, p);
            int moved = 0;
            for (int part = 0; part < base.vertices().size(); part++) {
                float[] a = base.vertices().get(part), b = changed.vertices().get(part);
                for (int v = 0; v < a.length; v += 8)
                    if (Math.abs(a[v]-b[v])+Math.abs(a[v+1]-b[v+1])+Math.abs(a[v+2]-b[v+2]) > .0001f) moved++;
            }
            assertTrue("secondary joint " + joint + " deforms rig", moved > 10);
            assertEquals(base.paw().m30, changed.paw().m30, 0f);
            assertEquals(base.paw().m31, changed.paw().m31, 0f);
            assertEquals(base.paw().m32, changed.paw().m32, 0f);
        }
    }

    @Test public void forwardRightFootPairsWithBackwardRightPaw() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(Path.of("Assets/custom-models/glaceon-prepared"));
        GlaceonMesh.Frame forwardStep = mesh.newFrame(), backStep = mesh.newFrame();
        GlaceonActionPose.ArmPose arms = new GlaceonActionPose.ArmPose();
        GlaceonLocomotionPose.Pose legs = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.fillPreview(GlaceonLocomotion.Mode.WALK, 0f, 1f, 0f, 0f, 0f, legs);
        GlaceonModel.addGaitArms(GlaceonLocomotion.Mode.WALK, 0f, 1f, 0f, 1f, arms);
        mesh.skinFrame(forwardStep, false, 0f, 0f, arms, legs);
        GlaceonLocomotionPose.fillPreview(GlaceonLocomotion.Mode.WALK, .5f, 1f, 0f, 0f, 0f, legs);
        arms = new GlaceonActionPose.ArmPose();
        GlaceonModel.addGaitArms(GlaceonLocomotion.Mode.WALK, (float) Math.PI, 1f, 0f, 1f, arms);
        mesh.skinFrame(backStep, false, 0f, 0f, arms, legs);
        assertTrue("right paw is behind when right foot is forward", forwardStep.paw().m32 > backStep.paw().m32);
    }

    @Test public void stationaryJumpMovesFreeArms() {
        GlaceonActionPose.ArmPose arms = new GlaceonActionPose.ArmPose();
        GlaceonModel.addGaitArms(GlaceonLocomotion.Mode.JUMP_UP, 0f, 0f, .3f, 1f, arms);
        assertTrue(Math.abs(arms.shoulderRrx) > 1f);
        assertTrue(Math.abs(arms.shoulderLrx) > 1f);
    }

    @Test public void airbornePoseDoesNotDependOnHorizontalMovement() {
        GlaceonLocomotionPose.Pose p = new GlaceonLocomotionPose.Pose();
        GlaceonLocomotionPose.fillPreview(GlaceonLocomotion.Mode.JUMP_UP, 0f, 0f, .3f, 0f, 0f, p);
        assertTrue(Math.abs(p.hipLrx) > 1f);
    }
}
