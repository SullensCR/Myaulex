package myau.render.model;

import static org.junit.Assert.*;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.file.Path;
import org.junit.Test;

/**
 * Batched-draw buffer preparation and fallback paw attachment.
 * Actual GL submission (one glDrawElements per part) is exercised
 * by the graphics probes; these checks prove the buffers carry the
 * exact mesh data headlessly, without a GL context.
 */
public class GlaceonModelDrawTest {
    private static final Path ASSET = Path.of("Assets/custom-models/glaceon-prepared");

    @Test public void indexAndVertexBuffersCarryExactMeshData() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        int totalIndices = 0;
        for (GlaceonMesh.Part part : mesh.neutralParts) {
            IntBuffer indices = GlaceonModel.indexBufferFor(part.indices());
            assertTrue(indices.isDirect());
            assertEquals(0, indices.position());
            assertEquals(part.indices().length, indices.remaining());
            for (int expected : part.indices()) assertEquals(expected, indices.get());
            totalIndices += part.indices().length;

            FloatBuffer vertices = GlaceonModel.vertexBufferFor(part.vertices().length);
            assertTrue(vertices.isDirect());
            assertEquals(part.vertices().length, vertices.capacity());
            vertices.put(part.vertices());
            vertices.flip();
            for (float expected : part.vertices()) assertEquals(expected, vertices.get(), 0f);
        }
        assertTrue("real mesh has ~33k indices in batches, got " + totalIndices, totalIndices > 30_000);
    }

    @Test public void fallbackPawMatchesTheStaticPoseItDraws() throws Exception {
        GlaceonMesh mesh = GlaceonMesh.load(ASSET);
        FloatBuffer paw = GlaceonModel.vertexBufferFor(16);
        // Simulate a stale/corrupt attachment left by a previous frame.
        paw.put(new float[16]);
        paw.flip();
        for (int i = 0; i < 16; i++) assertEquals(0f, paw.get(i), 0f);
        paw.position(0);

        GlaceonModel.loadPawBuffer(paw, mesh, true);
        assertEquals(16, paw.remaining());
        assertEquals(mesh.gripPaw.m30, paw.get(12), 1e-6f);
        assertEquals(mesh.gripPaw.m31, paw.get(13), 1e-6f);
        assertEquals(mesh.gripPaw.m32, paw.get(14), 1e-6f);

        paw.position(0);
        GlaceonModel.loadPawBuffer(paw, mesh, false);
        assertEquals(mesh.neutralPaw.m30, paw.get(12), 1e-6f);
        assertEquals(mesh.neutralPaw.m31, paw.get(13), 1e-6f);
        assertEquals(mesh.neutralPaw.m32, paw.get(14), 1e-6f);
    }
}
