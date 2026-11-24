package myau.render.model;

import static org.junit.Assert.*;

import java.nio.file.Path;
import org.junit.Test;

/**
 * Milestone B mesh behavior: per-frame skinning with a neutral anchor.
 * Behavior checks (moved vs stable vertices, grounding, paw), not
 * implementation mirrors.
 */
public class GlaceonHeadMeshTest {
    private static final Path ASSET = Path.of("Assets/custom-models/glaceon-prepared");

    @Test public void neutralFrameMatchesStaticNeutral() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        GlaceonMesh.Frame frame = mesh.newFrame();
        mesh.skinFrame(frame, false, 0f, 0f);
        float maxDelta = 0;
        for (int part = 0; part < mesh.neutralParts.size(); part++) {
            float[] expected = mesh.neutralParts.get(part).vertices();
            float[] actual = frame.vertices().get(part);
            assertEquals(expected.length, actual.length);
            for (int i = 0; i < expected.length; i++) {
                maxDelta = Math.max(maxDelta, Math.abs(expected[i] - actual[i]));
            }
        }
        assertTrue("neutral runtime matches static neutral, max delta " + maxDelta, maxDelta < 1e-3f);
        assertEquals(0f, mesh.neutralPaw.m30 - frame.paw().m30, 1e-3f);
        assertEquals(0f, mesh.neutralPaw.m31 - frame.paw().m31, 1e-3f);
    }

    @Test public void headLookMovesHeadButKeepsFeetTorsoAndPawStable() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        GlaceonMesh.Frame neutral = mesh.newFrame();
        mesh.skinFrame(neutral, false, 0f, 0f);
        GlaceonMesh.Frame tilted = mesh.newFrame();
        mesh.skinFrame(tilted, false, 60f, -25f);

        int moved = 0;
        int total = 0;
        int feetMoved = 0;
        int feetTotal = 0;
        for (int part = 0; part < mesh.neutralParts.size(); part++) {
            float[] a = neutral.vertices().get(part);
            float[] b = tilted.vertices().get(part);
            for (int i = 0; i < a.length; i += 8) {
                total++;
                float distance = Math.abs(a[i] - b[i]) + Math.abs(a[i + 1] - b[i + 1]) + Math.abs(a[i + 2] - b[i + 2]);
                if (distance > 1e-4f) moved++;
                // Stored player Y is inverted: feet sit near GROUND_Y (1.5),
                // head top near -0.4. Lower body is Y > 1.0 in this space.
                if (a[i + 1] > 1.0f) {
                    feetTotal++;
                    if (distance > 1e-4f) feetMoved++;
                }
            }
        }
        assertTrue("head look moves some vertices: " + moved + "/" + total, moved > 100 && moved < total / 2);
        assertTrue("feet count", feetTotal > 100);
        assertEquals("feet must stay grounded when looking", 0, feetMoved);
        assertEquals(0f, neutral.paw().m30 - tilted.paw().m30, 1e-4f);
        assertEquals(0f, neutral.paw().m31 - tilted.paw().m31, 1e-4f);
        assertEquals(0f, neutral.paw().m32 - tilted.paw().m32, 1e-4f);
        // Feet anchor unchanged: feet max-Y identical between poses.
        assertEquals(maxY(neutral), maxY(tilted), 1e-5f);
    }

    @Test public void yawWrapAndStaleStateReturnToNeutral() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        GlaceonMesh.Frame frame = mesh.newFrame();
        mesh.skinFrame(frame, false, 179f, 0f);
        float[] wrapped = frame.vertices().get(0).clone();
        mesh.skinFrame(frame, false, -181f, 0f);
        float[] unwrapped = frame.vertices().get(0).clone();
        float maxDelta = 0;
        for (int i = 0; i < wrapped.length; i++) maxDelta = Math.max(maxDelta, Math.abs(wrapped[i] - unwrapped[i]));
        assertTrue("yaw 179 and -181 agree, max delta " + maxDelta, maxDelta < 1e-2f);

        mesh.skinFrame(frame, false, 60f, 30f);
        mesh.skinFrame(frame, false, 0f, 0f);
        GlaceonMesh.Frame fresh = mesh.newFrame();
        mesh.skinFrame(fresh, false, 0f, 0f);
        for (int part = 0; part < fresh.vertices().size(); part++) {
            for (int i = 0; i < fresh.vertices().get(part).length; i++) {
                assertEquals(fresh.vertices().get(part)[i], frame.vertices().get(part)[i], 0f);
            }
        }
        assertThrows(IllegalArgumentException.class, () -> mesh.skinFrame(frame, false, Float.NaN, 0f));
    }

    // Frame space: X is character side, -Y is character up (head top
    // is near -0.41, feet at 1.51), -Z is character forward. Head
    // vertices are the neutral upper region (Y < 0.2).

    @Test public void pureYawTurnsFaceHorizontallyWithoutRoll() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        GlaceonMesh.Frame neutral = mesh.newFrame();
        mesh.skinFrame(neutral, false, 0f, 0f);
        GlaceonMesh.Frame left = mesh.newFrame();
        mesh.skinFrame(left, false, 60f, 0f);
        GlaceonMesh.Frame right = mesh.newFrame();
        mesh.skinFrame(right, false, -60f, 0f);

        HeadStats yawLeft = headStats(neutral, left);
        HeadStats yawRight = headStats(neutral, right);
        // A horizontal yaw preserves every head vertex's height
        // exactly; the old local-axis yaw (head roll) moved ears
        // vertically by a large fraction of the horizontal motion.
        assertTrue("yaw moves the head", yawLeft.rmsTotal > 0.05);
        assertTrue("pure yaw preserves height, rmsUp=" + yawLeft.rmsUp, yawLeft.rmsUp < 1e-4);
        assertTrue("pure yaw preserves height (right), rmsUp=" + yawRight.rmsUp, yawRight.rmsUp < 1e-4);
        assertTrue("pure yaw moves sideways/forward", yawLeft.rmsSide > 0.05 && yawLeft.rmsForward > 0.05);
        // Ears/hair follow the head but their up vector does not tilt:
        // the ear-to-head-centroid Y component is unchanged and its
        // horizontal magnitude is preserved.
        assertEquals(yawLeft.earVec[1], yawLeft.earVecNeutral[1], 1e-4f);
        assertEquals(horizontal(yawLeft.earVecNeutral), horizontal(yawLeft.earVec), 0.02);
        // The face (frontmost head vertex) turns away from forward
        // toward the side, with its up component unchanged.
        assertTrue("left yaw turns face to the side", yawLeft.noseVec[0] > 0.08f);
        assertTrue("left yaw reduces forward component", forwardOf(yawLeft.noseVec) < forwardOf(yawLeft.noseVecNeutral) - 0.05f);
        assertEquals(yawLeft.noseVecNeutral[1], yawLeft.noseVec[1], 1e-4f);
        assertTrue("right yaw turns face to the opposite side", yawRight.noseVec[0] < -0.08f);
        assertTrue("right yaw reduces forward component", forwardOf(yawRight.noseVec) < forwardOf(yawRight.noseVecNeutral) - 0.03f);
        assertEquals(0f, left.paw().m30 - neutral.paw().m30, 1e-4f);
        assertEquals(maxY(neutral), maxY(left), 1e-5f);
    }

    @Test public void purePitchMovesGazeVerticallyWithoutSidewaysMotion() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        GlaceonMesh.Frame neutral = mesh.newFrame();
        mesh.skinFrame(neutral, false, 0f, 0f);
        GlaceonMesh.Frame up = mesh.newFrame();
        mesh.skinFrame(up, false, 0f, -30f);
        GlaceonMesh.Frame down = mesh.newFrame();
        mesh.skinFrame(down, false, 0f, 30f);

        HeadStats pitchUp = headStats(neutral, up);
        HeadStats pitchDown = headStats(neutral, down);
        // A pitch about the character side axis preserves the side
        // coordinate of every head vertex exactly.
        assertTrue("pitch moves the head", pitchUp.rmsTotal > 0.05);
        assertTrue("pure pitch preserves side, rmsSide=" + pitchUp.rmsSide, pitchUp.rmsSide < 1e-4);
        assertTrue("pure pitch preserves side (down), rmsSide=" + pitchDown.rmsSide, pitchDown.rmsSide < 1e-4);
        assertTrue("pitch moves up/forward", pitchUp.rmsUp > 0.02 && pitchUp.rmsForward > 0.02);
        // Looking up: the face point gains up (-Y) and loses forward
        // (-Z); looking down does the opposite. Side stays put.
        assertTrue("look up gains up", pitchUp.noseVec[1] < pitchUp.noseVecNeutral[1] - 0.02f);
        assertTrue("look up loses forward", forwardOf(pitchUp.noseVec) < forwardOf(pitchUp.noseVecNeutral) - 0.03f);
        assertEquals(pitchUp.noseVecNeutral[0], pitchUp.noseVec[0], 1e-4f);
        assertTrue("look down gains forward", forwardOf(pitchDown.noseVec) > forwardOf(pitchDown.noseVecNeutral) + 0.03f);
        assertTrue("look down loses up", pitchDown.noseVec[1] > pitchDown.noseVecNeutral[1] + 0.02f);
        // Earlobe/ear vector tilts in the vertical plane, not sideways.
        assertEquals(pitchUp.earVecNeutral[0], pitchUp.earVec[0], 1e-4f);
    }

    @Test public void combinedAndClampedLookIsSensibleAndStable() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        GlaceonMesh.Frame neutral = mesh.newFrame();
        mesh.skinFrame(neutral, false, 0f, 0f);
        GlaceonMesh.Frame combined = mesh.newFrame();
        mesh.skinFrame(combined, false, 60f, -25f);
        HeadStats stats = headStats(neutral, combined);
        assertTrue("combined look moves the head", stats.rmsTotal > 0.05);
        assertTrue("combined look keeps the yaw side component", stats.noseVec[0] > 0.05f);
        assertTrue("combined look keeps the pitch up component", stats.noseVec[1] < stats.noseVecNeutral[1] - 0.01f);
        assertEquals(0f, combined.paw().m30 - neutral.paw().m30, 1e-4f);
        assertEquals(0f, combined.paw().m31 - neutral.paw().m31, 1e-4f);
        assertEquals(maxY(neutral), maxY(combined), 1e-5f);

        // Clamped extremes agree with the limits and return to neutral.
        GlaceonMesh.Frame clamped = mesh.newFrame();
        mesh.skinFrame(clamped, false, 120f, 200f);
        GlaceonMesh.Frame limits = mesh.newFrame();
        mesh.skinFrame(limits, false, 80f, 65f);
        for (int part = 0; part < clamped.vertices().size(); part++) {
            for (int i = 0; i < clamped.vertices().get(part).length; i++) {
                assertEquals(limits.vertices().get(part)[i], clamped.vertices().get(part)[i], 1e-4f);
            }
        }
        mesh.skinFrame(clamped, false, 0f, 0f);
        for (int part = 0; part < clamped.vertices().size(); part++) {
            for (int i = 0; i < clamped.vertices().get(part).length; i++) {
                assertEquals(neutral.vertices().get(part)[i], clamped.vertices().get(part)[i], 0f);
            }
        }
        // Grip fingers/paw are untouched by look.
        GlaceonMesh.Frame gripLook = mesh.newFrame();
        mesh.skinFrame(gripLook, true, 60f, 0f);
        assertTrue("grip look still moves the head", headStats(neutral, gripLook).rmsTotal > 0.05);
        assertEquals(0f, gripLook.paw().m30 - neutral.paw().m30, 1e-4f);
    }

    private static float forwardOf(float[] vec) {
        return -vec[2];
    }

    private static float horizontal(float[] vec) {
        return (float) Math.sqrt(vec[0] * vec[0] + vec[2] * vec[2]);
    }

    private static final class HeadStats {
        float rmsSide, rmsUp, rmsForward, rmsTotal;
        float[] earVec, earVecNeutral, noseVec, noseVecNeutral;
    }

    private static HeadStats headStats(GlaceonMesh.Frame neutral, GlaceonMesh.Frame posed) {
        java.util.ArrayList<Float> allY = new java.util.ArrayList<>();
        for (float[] v : neutral.vertices()) for (int i = 1; i < v.length; i += 8) allY.add(v[i]);
        java.util.Collections.sort(allY);
        float earThreshold = allY.get(allY.size() / 100);
        int nosePart = -1, noseOffset = -1;
        float noseZ = Float.POSITIVE_INFINITY;
        for (int p = 0; p < neutral.vertices().size(); p++) {
            float[] v = neutral.vertices().get(p);
            for (int i = 0; i < v.length; i += 8) {
                if (v[i + 1] < 0.2f && v[i + 2] < noseZ) { noseZ = v[i + 2]; nosePart = p; noseOffset = i; }
            }
        }
        double side = 0, up = 0, forward = 0, total = 0;
        int count = 0;
        double[] head0 = new double[3], head1 = new double[3], ear0 = new double[3], ear1 = new double[3];
        int ears = 0;
        for (int p = 0; p < neutral.vertices().size(); p++) {
            float[] a = neutral.vertices().get(p);
            float[] b = posed.vertices().get(p);
            for (int i = 0; i < a.length; i += 8) {
                if (a[i + 1] >= 0.2f) continue;
                double dx = b[i] - a[i], dy = b[i + 1] - a[i + 1], dz = b[i + 2] - a[i + 2];
                side += dx * dx; up += dy * dy; forward += dz * dz; total += dx * dx + dy * dy + dz * dz;
                count++;
                head0[0] += a[i]; head0[1] += a[i + 1]; head0[2] += a[i + 2];
                head1[0] += b[i]; head1[1] += b[i + 1]; head1[2] += b[i + 2];
                if (a[i + 1] < earThreshold) {
                    ear0[0] += a[i]; ear0[1] += a[i + 1]; ear0[2] += a[i + 2];
                    ear1[0] += b[i]; ear1[1] += b[i + 1]; ear1[2] += b[i + 2];
                    ears++;
                }
            }
        }
        HeadStats stats = new HeadStats();
        stats.rmsSide = (float) Math.sqrt(side / count);
        stats.rmsUp = (float) Math.sqrt(up / count);
        stats.rmsForward = (float) Math.sqrt(forward / count);
        stats.rmsTotal = (float) Math.sqrt(total / count);
        stats.earVecNeutral = new float[] {(float) (ear0[0] / ears - head0[0] / count), (float) (ear0[1] / ears - head0[1] / count), (float) (ear0[2] / ears - head0[2] / count)};
        stats.earVec = new float[] {(float) (ear1[0] / ears - head1[0] / count), (float) (ear1[1] / ears - head1[1] / count), (float) (ear1[2] / ears - head1[2] / count)};
        float[] nose0 = neutral.vertices().get(nosePart);
        float[] nose1 = posed.vertices().get(nosePart);
        stats.noseVecNeutral = new float[] {nose0[noseOffset] - (float) (head0[0] / count), nose0[noseOffset + 1] - (float) (head0[1] / count), nose0[noseOffset + 2] - (float) (head0[2] / count)};
        stats.noseVec = new float[] {nose1[noseOffset] - (float) (head1[0] / count), nose1[noseOffset + 1] - (float) (head1[1] / count), nose1[noseOffset + 2] - (float) (head1[2] / count)};
        return stats;
    }

    private static float maxY(GlaceonMesh.Frame frame) {
        float max = Float.NEGATIVE_INFINITY;
        for (float[] vertices : frame.vertices()) for (int i = 1; i < vertices.length; i += 8) max = Math.max(max, vertices[i]);
        return max;
    }
}
