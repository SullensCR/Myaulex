package myau.render.model;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.Assert.*;

public class GlaceonPoseTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void holdingSelectsGripVsNeutral() {
        assertEquals(GlaceonPose.Kind.NEUTRAL, GlaceonPose.forHolding(false));
        assertEquals(GlaceonPose.Kind.GRIP, GlaceonPose.forHolding(true));
        assertSame(GlaceonPose.map(GlaceonPose.Kind.NEUTRAL), GlaceonPose.map(GlaceonPose.Kind.NEUTRAL));
        assertNotSame(GlaceonPose.map(GlaceonPose.Kind.NEUTRAL), GlaceonPose.map(GlaceonPose.Kind.GRIP));
    }

    @Test public void invalidPoseDataIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new GlaceonPose.NodePose(new float[]{0, 0}, new float[]{0, 0, 0, 1}));
        assertThrows(IllegalArgumentException.class,
                () -> new GlaceonPose.NodePose(new float[]{0, 0, 0}, new float[]{0, 0, 1, 1}));
        assertThrows(IllegalArgumentException.class,
                () -> new GlaceonPose.NodePose(new float[]{0, Float.NaN, 0}, new float[]{0, 0, 0, 1}));
        assertThrows(IllegalArgumentException.class,
                () -> new GlaceonPose.NodePose(new float[]{0, 0, 0}, new float[]{0, 0, 0, Float.POSITIVE_INFINITY}));
    }

    @Test public void neutralAndGripShareScaleAndPawButDifferAtRightFingers() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(Path.of("Assets/custom-models/glaceon-prepared"));
        assertEquals(8, mesh.neutralParts.size());
        assertEquals(8, mesh.gripParts.size());
        assertEquals(mesh.neutralParts.size(), mesh.gripParts.size());

        float neutralMin = Float.POSITIVE_INFINITY, neutralMax = Float.NEGATIVE_INFINITY;
        float gripMin = Float.POSITIVE_INFINITY, gripMax = Float.NEGATIVE_INFINITY;
        for (var part : mesh.neutralParts) for (int i = 1; i < part.vertices().length; i += 8) {
            neutralMin = Math.min(neutralMin, part.vertices()[i]);
            neutralMax = Math.max(neutralMax, part.vertices()[i]);
        }
        for (var part : mesh.gripParts) for (int i = 1; i < part.vertices().length; i += 8) {
            gripMin = Math.min(gripMin, part.vertices()[i]);
            gripMax = Math.max(gripMax, part.vertices()[i]);
        }
        assertEquals(1.8, (neutralMax - neutralMin) * 0.9375, 0.00001);
        assertEquals(1.8, (gripMax - gripMin) * 0.9375, 0.00001);
        assertEquals(1.5078125, neutralMax, 0.00001);
        assertEquals(1.5078125, gripMax, 0.00001);
        // Same wrist/shoulder chain, so the paw anchor and basis match exactly.
        assertEquals(0, mesh.neutralPaw.m30 - mesh.gripPaw.m30, 0.00001);
        assertEquals(0, mesh.neutralPaw.m31 - mesh.gripPaw.m31, 0.00001);
        assertEquals(0, mesh.neutralPaw.m32 - mesh.gripPaw.m32, 0.00001);
        assertEquals(1, mesh.neutralPaw.m00 * mesh.neutralPaw.m00
                + mesh.neutralPaw.m01 * mesh.neutralPaw.m01
                + mesh.neutralPaw.m02 * mesh.neutralPaw.m02, 0.0001);

        int diff = 0;
        int total = 0;
        int farFromPaw = 0;
        for (int pi = 0; pi < mesh.neutralParts.size(); pi++) {
            float[] a = mesh.neutralParts.get(pi).vertices();
            float[] b = mesh.gripParts.get(pi).vertices();
            assertEquals(a.length, b.length);
            assertArrayEquals(mesh.neutralParts.get(pi).indices(), mesh.gripParts.get(pi).indices());
            for (int i = 0; i < a.length; i += 8) {
                total++;
                if (Math.abs(a[i] - b[i]) > 1e-5 || Math.abs(a[i + 1] - b[i + 1]) > 1e-5
                        || Math.abs(a[i + 2] - b[i + 2]) > 1e-5) {
                    diff++;
                    float dx = a[i] - mesh.neutralPaw.m30;
                    float dy = a[i + 1] - mesh.neutralPaw.m31;
                    float dz = a[i + 2] - mesh.neutralPaw.m32;
                    float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                    // Only the right fingers change, so every moved vertex lies near that paw.
                    if (d > 0.2f) farFromPaw++;
                }
            }
        }
        assertTrue("grip curls right fingers: " + diff + "/" + total, diff > 100 && diff < total / 2);
        assertEquals("left arm and limbs must not move between poses", 0, farFromPaw);

        for (boolean holding : new boolean[]{false, true}) {
            var parts = mesh.partsFor(holding);
            var paw = mesh.pawFor(holding);
            double nearest = Double.MAX_VALUE;
            for (var part : parts) for (int i = 0; i < part.vertices().length; i += 8) {
                double dx = part.vertices()[i] - paw.m30;
                double dy = part.vertices()[i + 1] - paw.m31;
                double dz = part.vertices()[i + 2] - paw.m32;
                nearest = Math.min(nearest, Math.sqrt(dx * dx + dy * dy + dz * dz));
            }
            assertTrue("paw near geometry holding=" + holding, nearest < 0.06);
            assertTrue(paw.m30 < 0);
            // Relaxed arms: the wrist sits at thigh height, below the GROUND_Y top (ears).
            assertTrue(paw.m31 > 0 && paw.m31 < 1.2);
        }
        assertEquals(GlaceonPose.Kind.NEUTRAL, GlaceonPose.forHolding(false));
        assertSame(mesh.neutralParts, mesh.partsFor(GlaceonPose.Kind.NEUTRAL));
        assertSame(mesh.gripParts, mesh.partsFor(GlaceonPose.Kind.GRIP));
        assertSame(mesh.neutralPaw, mesh.pawFor(false));
        assertSame(mesh.gripPaw, mesh.pawFor(true));
    }

    @Test public void missingArmJointsFallBackWithoutThrowing() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(fixture());
        assertEquals(1, mesh.neutralParts.size());
        assertEquals(1, mesh.gripParts.size());
        float[] a = mesh.neutralParts.get(0).vertices();
        float[] b = mesh.gripParts.get(0).vertices();
        assertTrue(Arrays.equals(a, b));
        assertEquals(mesh.neutralPaw.m31, mesh.gripPaw.m31, 0.0f);
        assertEquals(1, mesh.neutralPaw.m00 * mesh.neutralPaw.m00
                + mesh.neutralPaw.m01 * mesh.neutralPaw.m01
                + mesh.neutralPaw.m02 * mesh.neutralPaw.m02, 0.0001);
    }

    private Path fixture() throws Exception {
        Path folder = temporary.newFolder().toPath();
        var data = java.nio.ByteBuffer.allocate(300).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for (float value : new float[]{-0.3f, 1.5f, 0, 0, 0, 0, 0, 2, 0, 0, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 0, 1, 1, 0}) data.putFloat(value);
        for (int i = 0; i < 12; i++) data.putShort((short) 0);
        for (float value : new float[]{1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0}) data.putFloat(value);
        for (int i = 0; i < 3; i++) data.putInt(i);
        for (int i = 0; i < 16; i++) data.putFloat(i % 5 == 0 ? 1 : 0);
        byte[] bytes = java.util.Arrays.copyOf(data.array(), data.position());
        Files.write(folder.resolve("scene.bin"), bytes);
        var picture = new java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_RGB);
        javax.imageio.ImageIO.write(picture, "png", folder.resolve("texture.png").toFile());
        Files.writeString(folder.resolve("scene.gltf"), """
                {"asset":{"version":"2.0"},"buffers":[{"uri":"scene.bin","byteLength":292}],
                 "scenes":[{"nodes":[0]}],"nodes":[
                  {"name":"bip_pelvis_01","children":[1,2,3]},
                  {"name":"bip_head_06","translation":[0,1.5,0]},
                  {"name":"bip_hand_R_031","translation":[-0.3,0.95,0]},
                  {"mesh":0,"skin":0}],
                 "skins":[{"joints":[0],"inverseBindMatrices":6}],
                 "meshes":[{"primitives":[{"attributes":{"POSITION":0,"NORMAL":1,"TEXCOORD_0":2,"JOINTS_0":3,"WEIGHTS_0":4},"indices":5,"material":0}]}],
                 "materials":[{"pbrMetallicRoughness":{"baseColorTexture":{"index":0}}}],
                 "textures":[{"source":0}],"images":[{"uri":"texture.png"}],
                 "bufferViews":[
                  {"buffer":0,"byteOffset":0,"byteLength":36},
                  {"buffer":0,"byteOffset":36,"byteLength":36},
                  {"buffer":0,"byteOffset":72,"byteLength":24},
                  {"buffer":0,"byteOffset":96,"byteLength":24},
                  {"buffer":0,"byteOffset":120,"byteLength":48},
                  {"buffer":0,"byteOffset":168,"byteLength":12},
                  {"buffer":0,"byteOffset":180,"byteLength":64}],
                 "accessors":[
                  {"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"},
                  {"bufferView":1,"componentType":5126,"count":3,"type":"VEC3"},
                  {"bufferView":2,"componentType":5126,"count":3,"type":"VEC2"},
                  {"bufferView":3,"componentType":5123,"count":3,"type":"VEC4"},
                  {"bufferView":4,"componentType":5126,"count":3,"type":"VEC4"},
                  {"bufferView":5,"componentType":5125,"count":3,"type":"SCALAR"},
                  {"bufferView":6,"componentType":5126,"count":1,"type":"MAT4"}]}
                """.replace("\"byteLength\":292", "\"byteLength\":" + bytes.length));
        return folder;
    }
}
