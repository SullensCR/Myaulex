package myau.render.model;

import static org.junit.Assert.*;

import java.nio.file.Path;
import org.junit.Test;

/**
 * Milestone C on the actual rig: axis calibration, grounding, paw
 * attachment, return-to-idle, and head independence. Behavior checks,
 * not implementation mirrors.
 */
public class GlaceonActionMeshTest {
    private static final Path ASSET = Path.of("Assets/custom-models/glaceon-prepared");

    private static GlaceonMesh.Frame skin(GlaceonMesh mesh, boolean holding, float lookYaw, float lookPitch,
                                          GlaceonActionPose.ArmPose armPose) throws Exception {
        GlaceonMesh.Frame frame = mesh.newFrame();
        mesh.skinFrame(frame, holding, lookYaw, lookPitch, armPose);
        return frame;
    }

    private static GlaceonMesh.Frame actionFrame(GlaceonMesh mesh, boolean holding, GlaceonAction.Kind kind,
                                                 float progress, float moveFactor) throws Exception {
        GlaceonActionPose.ArmPose armPose = new GlaceonActionPose.ArmPose();
        GlaceonActionPose.fill(kind, progress, moveFactor, 0f, 0f, 0f, armPose);
        return skin(mesh, holding, 0f, 0f, armPose);
    }

    private static float maxY(GlaceonMesh.Frame frame) {
        float max = Float.NEGATIVE_INFINITY;
        for (float[] vertices : frame.vertices()) for (int i = 1; i < vertices.length; i += 8) max = Math.max(max, vertices[i]);
        return max;
    }

    private static int movedCount(GlaceonMesh.Frame a, GlaceonMesh.Frame b) {
        int moved = 0;
        for (int part = 0; part < a.vertices().size(); part++) {
            float[] av = a.vertices().get(part);
            float[] bv = b.vertices().get(part);
            for (int i = 0; i < av.length; i += 8) {
                float d = Math.abs(av[i] - bv[i]) + Math.abs(av[i + 1] - bv[i + 1]) + Math.abs(av[i + 2] - bv[i + 2]);
                if (d > 1e-4f) moved++;
            }
        }
        return moved;
    }

    private static int feetMovedCount(GlaceonMesh.Frame neutral, GlaceonMesh.Frame posed) {
        int moved = 0;
        for (int part = 0; part < neutral.vertices().size(); part++) {
            float[] a = neutral.vertices().get(part);
            float[] b = posed.vertices().get(part);
            for (int i = 0; i < a.length; i += 8) {
                if (a[i + 1] <= 1.0f) continue; // feet are stored Y > 1.0
                float d = Math.abs(a[i] - b[i]) + Math.abs(a[i + 1] - b[i + 1]) + Math.abs(a[i + 2] - b[i + 2]);
                if (d > 1e-4f) moved++;
            }
        }
        return moved;
    }

    @Test public void bowGripAndLimbAxisMatchThePaw() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        GlaceonMesh.Frame frame = actionFrame(mesh, true, GlaceonAction.Kind.BOW_DRAW, 1f, 0f);
        myau.platform.math.Matrix4f m = new myau.platform.math.Matrix4f(frame.paw());
        m.translate(new myau.platform.math.Vector3f(0f, -0.1875f, 0.0625f));
        m.translate(new myau.platform.math.Vector3f(GlaceonModel.BOW_X, GlaceonModel.BOW_Y, GlaceonModel.BOW_Z));
        m.rotate((float) Math.toRadians(GlaceonModel.BOW_YAW), new myau.platform.math.Vector3f(0, 1, 0));
        m.rotate((float) Math.toRadians(GlaceonModel.BOW_PITCH), new myau.platform.math.Vector3f(1, 0, 0));
        m.rotate((float) Math.toRadians(GlaceonModel.BOW_ROLL), new myau.platform.math.Vector3f(0, 0, 1));
        m.translate(new myau.platform.math.Vector3f(1.5f / 16f, 0, 0.5f / 16f));
        m.rotate((float) Math.toRadians(80), new myau.platform.math.Vector3f(0, 1, 0));
        m.rotate((float) Math.toRadians(5), new myau.platform.math.Vector3f(1, 0, 0));
        m.rotate((float) Math.toRadians(-45), new myau.platform.math.Vector3f(0, 0, 1));
        var grip = myau.platform.math.Matrix4f.transform(m,
                new myau.platform.math.Vector4f(5.5f / 16f - .5f, .5f - 6.5f / 16f, 0, 1), null);
        assertEquals(frame.paw().m30, grip.x, .002f);
        assertEquals(frame.paw().m31, grip.y, .002f);
        assertEquals(frame.paw().m32, grip.z, .002f);
        var axis = myau.platform.math.Matrix4f.transform(m, new myau.platform.math.Vector4f(11, 12, 0, 0), null);
        assertTrue("bow limbs are upright", axis.y < -16f && Math.abs(axis.x) < .1f && Math.abs(axis.z) < .1f);
    }

    @Test public void previewBowUsesVanillaIntegerDrawStages() {
        assertEquals(-1, GlaceonModel.previewBowStage(0f));
        assertEquals(0, GlaceonModel.previewBowStage(1f / 20f));
        assertEquals(0, GlaceonModel.previewBowStage(13f / 20f));
        assertEquals(1, GlaceonModel.previewBowStage(14f / 20f));
        assertEquals(1, GlaceonModel.previewBowStage(17f / 20f));
        assertEquals(2, GlaceonModel.previewBowStage(18f / 20f));
        assertEquals(2, GlaceonModel.previewBowStage(1f));
    }

    @Test public void bowAttachmentMatchesAtReleaseAndReturnsToIdle() {
        for (float draw : new float[]{.05f, .4f, 1f}) {
            float held = GlaceonModel.bowAttachmentWeight(GlaceonAction.Kind.BOW_DRAW, draw, 0);
            assertEquals(held, GlaceonModel.bowAttachmentWeight(GlaceonAction.Kind.BOW_RELEASE, 0, draw), 0);
            assertEquals(0, GlaceonModel.bowAttachmentWeight(GlaceonAction.Kind.BOW_RELEASE, 1, draw), 0);
        }
        assertEquals(0, GlaceonModel.bowAttachmentWeight(GlaceonAction.Kind.IDLE, 0, 1), 0);
    }

    @Test public void actionKeepsGroundingAndFeetStable() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        GlaceonMesh.Frame neutral = skin(mesh, false, 0f, 0f, null);
        float neutralMaxY = maxY(neutral);
        for (GlaceonAction.Kind kind : GlaceonAction.Kind.values()) {
            if (kind == GlaceonAction.Kind.IDLE) continue;
            GlaceonMesh.Frame frame = actionFrame(mesh, true, kind, 0.5f, 0f);
            assertEquals(kind + " feet anchor fixed", neutralMaxY, maxY(frame), 1e-5f);
            assertEquals(kind + " feet do not move", 0, feetMovedCount(neutral, frame));
        }
    }

    @Test public void transientsReturnExactlyToNeutral() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        GlaceonMesh.Frame fresh = skin(mesh, false, 0f, 0f, null);
        for (GlaceonAction.Kind kind : java.util.List.of(GlaceonAction.Kind.SWING, GlaceonAction.Kind.BREAK,
                GlaceonAction.Kind.PLACE, GlaceonAction.Kind.THROW)) {
            GlaceonMesh.Frame start = actionFrame(mesh, false, kind, 0f, 0f);
            GlaceonMesh.Frame end = actionFrame(mesh, false, kind, 1f, 0f);
            for (int part = 0; part < fresh.vertices().size(); part++) {
                for (int i = 0; i < fresh.vertices().get(part).length; i++) {
                    assertEquals(kind + " start exact", fresh.vertices().get(part)[i], start.vertices().get(part)[i], 0f);
                    assertEquals(kind + " end exact", fresh.vertices().get(part)[i], end.vertices().get(part)[i], 0f);
                }
            }
        }
    }

    @Test public void peaksMoveThePawAndStayAttached() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        GlaceonMesh.Frame neutral = skin(mesh, true, 0f, 0f, null);
        for (GlaceonAction.Kind kind : GlaceonAction.Kind.values()) {
            if (kind == GlaceonAction.Kind.IDLE) continue;
            GlaceonMesh.Frame frame = actionFrame(mesh, true, kind, 0.5f, 0f);
            float dx = frame.paw().m30 - neutral.paw().m30;
            float dy = frame.paw().m31 - neutral.paw().m31;
            float dz = frame.paw().m32 - neutral.paw().m32;
            float dist = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            assertTrue(kind + " paw moves, got " + dist, dist > 0.05f);
            // Attachment stays near the skinned geometry (no floating item).
            double nearest = Double.MAX_VALUE;
            for (float[] vertices : frame.vertices()) for (int i = 0; i < vertices.length; i += 8) {
                double ox = vertices[i] - frame.paw().m30;
                double oy = vertices[i + 1] - frame.paw().m31;
                double oz = vertices[i + 2] - frame.paw().m32;
                nearest = Math.min(nearest, Math.sqrt(ox * ox + oy * oy + oz * oz));
            }
            assertTrue(kind + " paw near geometry, got " + nearest, nearest < 0.25);
            // Paw basis stays normalized so items keep native size.
            assertEquals(kind + " paw basis normalized",
                    1f, frame.paw().m00 * frame.paw().m00 + frame.paw().m01 * frame.paw().m01 + frame.paw().m02 * frame.paw().m02, 1e-3f);
        }
    }

    @Test public void peaksAreVisuallyDistinct() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        GlaceonAction.Kind[] kinds = {GlaceonAction.Kind.SWING, GlaceonAction.Kind.BREAK, GlaceonAction.Kind.PLACE,
                GlaceonAction.Kind.THROW, GlaceonAction.Kind.BLOCK, GlaceonAction.Kind.EAT, GlaceonAction.Kind.BOW_DRAW};
        GlaceonMesh.Frame[] frames = new GlaceonMesh.Frame[kinds.length];
        for (int i = 0; i < kinds.length; i++) frames[i] = actionFrame(mesh, true, kinds[i], 0.5f, 0f);
        for (int i = 0; i < kinds.length; i++) {
            for (int j = i + 1; j < kinds.length; j++) {
                assertTrue(kinds[i] + " vs " + kinds[j] + " differ", movedCount(frames[i], frames[j]) > 50);
            }
        }
        // Bow two-hand aim moves the left arm; swing leaves it near neutral.
        GlaceonMesh.Frame swing = actionFrame(mesh, true, GlaceonAction.Kind.SWING, 0.45f, 0f);
        GlaceonMesh.Frame bow = actionFrame(mesh, true, GlaceonAction.Kind.BOW_DRAW, 1f, 0f);
        assertTrue("bow moves more vertices than swing", movedCount(neutralOf(mesh), bow) > movedCount(neutralOf(mesh), swing));
    }

    private static GlaceonMesh.Frame neutralOf(GlaceonMesh mesh) throws Exception {
        return skin(mesh, true, 0f, 0f, null);
    }

    @Test public void shoulderPitchRaisesForwardWithoutRoll() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        GlaceonMesh.Frame neutral = skin(mesh, false, 0f, 0f, null);
        GlaceonActionPose.ArmPose pitch = new GlaceonActionPose.ArmPose();
        pitch.shoulderRrx = -90f;
        GlaceonMesh.Frame raised = skin(mesh, false, 0f, 0f, pitch);
        float dx = raised.paw().m30 - neutral.paw().m30;
        float dy = raised.paw().m31 - neutral.paw().m31;
        float dz = raised.paw().m32 - neutral.paw().m32;
        // Stored: up is -Y, forward is -Z, left is +X.
        assertTrue("shoulder pitch lifts the paw (stored Y down): dy=" + dy, dy < -0.1f);
        assertTrue("shoulder pitch carries the paw forward: dz=" + dz, dz < -0.1f);
        assertTrue("shoulder pitch does not roll sideways: dx=" + dx, Math.abs(dx) < 0.06f);
    }

    @Test public void shoulderRollCrossesTheBody() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        GlaceonMesh.Frame neutral = skin(mesh, false, 0f, 0f, null);
        GlaceonActionPose.ArmPose roll = new GlaceonActionPose.ArmPose();
        roll.shoulderRrz = 90f;
        GlaceonMesh.Frame crossed = skin(mesh, false, 0f, 0f, roll);
        float dx = crossed.paw().m30 - neutral.paw().m30;
        assertTrue("positive rz crosses the right paw leftward: dx=" + dx, dx > 0.1f);
    }

    @Test public void lookAndActionAreLayeredIndependently() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        GlaceonMesh.Frame idleNeutral = skin(mesh, true, 0f, 0f, null);
        GlaceonMesh.Frame idleLook = skin(mesh, true, 60f, 0f, null);
        GlaceonMesh.Frame bowNeutral = actionFrame(mesh, true, GlaceonAction.Kind.BOW_DRAW, 1f, 0f);
        GlaceonMesh.Frame bowLook = skin(mesh, true, 60f, 0f,
                bowArmPose(GlaceonAction.Kind.BOW_DRAW, 1f));
        // Head vertices (stored Y < 0.2) displace identically with/without
        // the bow action: look lives on neck/head, arms on arm joints.
        double idleDisp = headDisp(idleNeutral, idleLook);
        double bowDisp = headDisp(bowNeutral, bowLook);
        assertTrue("look moves the head", idleDisp > 0.01);
        assertEquals("head displacement independent of arm action", idleDisp, bowDisp, 1e-4);
        // A pure look change leaves swing arm rows untouched (swing
        // ignores head input; bow aim intentionally reads it).
        GlaceonMesh.Frame swingNeutral = actionFrame(mesh, true, GlaceonAction.Kind.SWING, 0.45f, 0f);
        GlaceonMesh.Frame swingLook = skin(mesh, true, 60f, 0f,
                swingArmPose(GlaceonAction.Kind.SWING, 0.45f, 60f));
        assertEquals("swing paw unchanged by look",
                swingNeutral.paw().m30, swingLook.paw().m30, 1e-4f);
    }

    private static GlaceonActionPose.ArmPose bowArmPose(GlaceonAction.Kind kind, float progress) {
        GlaceonActionPose.ArmPose armPose = new GlaceonActionPose.ArmPose();
        // Bow aim reads the head angles; reproduce at look 60 yaw.
        GlaceonActionPose.fill(kind, progress, 0f, 60f, 0f, 0f, armPose);
        return armPose;
    }

    private static GlaceonActionPose.ArmPose swingArmPose(GlaceonAction.Kind kind, float progress, float headYaw) {
        GlaceonActionPose.ArmPose armPose = new GlaceonActionPose.ArmPose();
        GlaceonActionPose.fill(kind, progress, 0f, headYaw, 0f, 0f, armPose);
        return armPose;
    }

    private static double headDisp(GlaceonMesh.Frame a, GlaceonMesh.Frame b) {
        // Ears/hair tip region: the lowest-stored-Y vertices (head top
        // near -0.41). Shoulder blend vertices sit higher and are
        // excluded so arm motion cannot contaminate the head metric.
        java.util.ArrayList<Float> allY = new java.util.ArrayList<>();
        for (float[] v : a.vertices()) for (int i = 1; i < v.length; i += 8) allY.add(v[i]);
        java.util.Collections.sort(allY);
        float threshold = allY.get(Math.max(0, allY.size() / 50)); // lowest 2%
        double sum = 0;
        int count = 0;
        for (int part = 0; part < a.vertices().size(); part++) {
            float[] av = a.vertices().get(part);
            float[] bv = b.vertices().get(part);
            for (int i = 0; i < av.length; i += 8) {
                if (av[i + 1] > threshold) continue;
                sum += Math.abs(av[i] - bv[i]) + Math.abs(av[i + 1] - bv[i + 1]) + Math.abs(av[i + 2] - bv[i + 2]);
                count++;
            }
        }
        return count == 0 ? 0 : sum / count;
    }

    @Test public void holdingSelectsGripFingersDuringActions() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        GlaceonMesh.Frame held = actionFrame(mesh, true, GlaceonAction.Kind.SWING, 0.45f, 0f);
        GlaceonMesh.Frame bare = actionFrame(mesh, false, GlaceonAction.Kind.SWING, 0.45f, 0f);
        assertEquals("same paw path held or bare", held.paw().m30, bare.paw().m30, 1e-4f);
        assertEquals(held.paw().m31, bare.paw().m31, 1e-4f);
        int fingerZoneMoved = 0;
        for (int part = 0; part < held.vertices().size(); part++) {
            float[] a = held.vertices().get(part);
            float[] b = bare.vertices().get(part);
            for (int i = 0; i < a.length; i += 8) {
                float dx = a[i] - held.paw().m30;
                float dy = a[i + 1] - held.paw().m31;
                float dz = a[i + 2] - held.paw().m32;
                if (Math.sqrt(dx * dx + dy * dy + dz * dz) > 0.15f) continue;
                if (Math.abs(a[i] - b[i]) + Math.abs(a[i + 1] - b[i + 1]) + Math.abs(a[i + 2] - b[i + 2]) > 1e-4f) fingerZoneMoved++;
            }
        }
        assertTrue("grip curls fingers during an action: " + fingerZoneMoved, fingerZoneMoved > 20);
    }

    @Test public void movingVariantStaysGrounded() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        GlaceonMesh.Frame still = actionFrame(mesh, true, GlaceonAction.Kind.SWING, 0.45f, 0f);
        GlaceonMesh.Frame moving = actionFrame(mesh, true, GlaceonAction.Kind.SWING, 0.45f, 1f);
        assertEquals(maxY(still), maxY(moving), 1e-5f);
        // Moving peak is slightly stabilized: paw travel from neutral is smaller.
        GlaceonMesh.Frame neutral = neutralOf(mesh);
        float stillTravel = dist(neutral, still);
        float movingTravel = dist(neutral, moving);
        assertTrue("moving swing stabilized: " + stillTravel + " vs " + movingTravel, movingTravel < stillTravel);
    }

    private static float dist(GlaceonMesh.Frame a, GlaceonMesh.Frame b) {
        float dx = a.paw().m30 - b.paw().m30;
        float dy = a.paw().m31 - b.paw().m31;
        float dz = a.paw().m32 - b.paw().m32;
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
