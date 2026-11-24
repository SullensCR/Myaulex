package myau.render.model;

import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.Assert.*;

public class GlaceonMeshTest {
    private static final Path ASSET = Path.of("Assets/custom-models/glaceon");
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void suppliedExportIsRejectedForItsDisplacedGeometry() throws Exception {
        IOException error = assertThrows(IOException.class, () -> GlaceonMesh.load(ASSET));
        assertTrue(error.getMessage(), error.getMessage().contains("Mesh and skeleton scales disagree"));
    }

    @Test public void preparedFbxHasCoherentPlayerBoundsAndGrip() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(Path.of("Assets/custom-models/glaceon-prepared"));
        assertEquals(8, mesh.parts.size());
        float minY=Float.POSITIVE_INFINITY, maxY=Float.NEGATIVE_INFINITY, nearest=Float.POSITIVE_INFINITY;
        int triangles=0;
        for (var part : mesh.parts) {
            triangles+=part.indices().length/3;
            assertEquals(1024, part.texture().getWidth());
            for (int i=0; i<part.vertices().length; i+=8) {
                float[] v=part.vertices();
                minY=Math.min(minY,v[i+1]); maxY=Math.max(maxY,v[i+1]);
                assertTrue(Math.abs(v[i])<1 && Math.abs(v[i+2])<1);
                float x=v[i]-mesh.paw.m30,y=v[i+1]-mesh.paw.m31,z=v[i+2]-mesh.paw.m32;
                nearest=Math.min(nearest,(float)Math.sqrt(x*x+y*y+z*z));
            }
        }
        assertTrue(triangles>10_000 && triangles<12_000);
        assertEquals(1.8,(maxY-minY)*.9375,0.00001);
        assertEquals(1.5078125,maxY,0.00001);
        assertTrue("Paw attachment lies near the geometry: "+nearest,nearest<.06);
        assertTrue(mesh.paw.m30<0 && mesh.paw.m31>0 && mesh.paw.m31<1.5);
    }

    @Test public void coherentMeshHasPlayerHeightGroundedFeetAndPawNearRightHand() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(fixture());
        assertEquals(1, mesh.parts.size());
        int triangles = 0;
        float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        float nearestPaw = Float.POSITIVE_INFINITY;
        for (var part : mesh.parts) {
            triangles += part.indices().length / 3;
            float[] v = part.vertices();
            for (int i=0; i<v.length; i+=8) {
                minY = Math.min(minY, v[i+1]); maxY = Math.max(maxY, v[i+1]);
                float dx=v[i]-mesh.paw.m30, dy=v[i+1]-mesh.paw.m31, dz=v[i+2]-mesh.paw.m32;
                nearestPaw = Math.min(nearestPaw, (float)Math.sqrt(dx*dx+dy*dy+dz*dz));
                assertEquals(1, v[i+5]*v[i+5]+v[i+6]*v[i+6]+v[i+7]*v[i+7], 0.0001);
                assertTrue(Math.abs(v[i]) < 2 && Math.abs(v[i+1]) < 2 && Math.abs(v[i+2]) < 2);
            }
        }
        assertEquals(1, triangles);
        assertEquals(1.5078125, maxY, 0.00001);
        assertEquals(1.8, (maxY-minY)*0.9375, 0.00001);
        assertTrue("Right paw on player's right", mesh.paw.m30 < 0);
        assertTrue("Grip lies near the paw geometry: " + nearestPaw, nearestPaw < 0.2);
        assertEquals(1, mesh.paw.m00*mesh.paw.m00+mesh.paw.m01*mesh.paw.m01+mesh.paw.m02*mesh.paw.m02, 0.0001);
    }

    private Path fixture() throws Exception {
        Path folder = temporary.newFolder().toPath();
        var data = java.nio.ByteBuffer.allocate(300).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for(float value : new float[]{-.3f,1.5f,0, 0,0,0, 0,2,0,
                0,0,1, 0,0,1, 0,0,1, 0,0, 0,1, 1,0}) data.putFloat(value);
        for(int i=0;i<12;i++) data.putShort((short)0);
        for(float value : new float[]{1,0,0,0, 1,0,0,0, 1,0,0,0}) data.putFloat(value);
        for(int i=0;i<3;i++) data.putInt(i);
        for(int i=0;i<16;i++) data.putFloat(i%5==0?1:0);
        byte[] bytes=java.util.Arrays.copyOf(data.array(),data.position());
        Files.write(folder.resolve("scene.bin"),bytes);
        var picture=new java.awt.image.BufferedImage(2,2,java.awt.image.BufferedImage.TYPE_INT_RGB);
        javax.imageio.ImageIO.write(picture,"png",folder.resolve("texture.png").toFile());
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
            """.replace("\"byteLength\":292", "\"byteLength\":"+bytes.length));
        return folder;
    }

    @Test public void missingFilesFailWithoutPartialModel() {
        assertThrows(IOException.class, () -> GlaceonMesh.load(temporary.getRoot().toPath()));
    }

    @Test public void externalBufferCannotEscapeAssetDirectory() throws Exception {
        Path folder = temporary.newFolder().toPath();
        Files.writeString(folder.resolve("scene.gltf"), Files.readString(ASSET.resolve("scene.gltf"))
                .replace("scene.bin", ASSET.resolve("scene.bin").toAbsolutePath().toString()));
        IOException error = assertThrows(IOException.class, () -> GlaceonMesh.load(folder));
        assertTrue(error.getMessage(), error.getMessage().contains("outside model folder"));
    }

    @Test public void truncatedBufferIsRejected() throws Exception {
        Path folder = temporary.newFolder().toPath();
        Files.copy(ASSET.resolve("scene.gltf"), folder.resolve("scene.gltf"));
        Files.write(folder.resolve("scene.bin"), new byte[16]);
        IOException error = assertThrows(IOException.class, () -> GlaceonMesh.load(folder));
        assertTrue(error.getMessage(), error.getMessage().contains("length mismatch"));
    }
}
