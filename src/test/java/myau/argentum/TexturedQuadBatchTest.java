package myau.argentum;

import java.nio.ByteBuffer;
import net.minecraft.client.model.PositionTextureVertex;
import net.minecraft.client.model.TexturedQuad;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.junit.Test;
import static org.junit.Assert.*;

public class TexturedQuadBatchTest {
    @Test public void appendsRealFacesToCallerBatch() throws Exception {
        WorldRenderer renderer = new WorldRenderer(1024);
        renderer.begin(7, DefaultVertexFormats.OLDMODEL_POSITION_TEX_NORMAL);
        TexturedQuad face = new TexturedQuad(new PositionTextureVertex[] {
            new PositionTextureVertex(0, 0, 0, 0, 0), new PositionTextureVertex(1, 0, 0, 1, 0),
            new PositionTextureVertex(1, 1, 0, 1, 1), new PositionTextureVertex(0, 1, 0, 0, 1)
        });
        TexturedQuad reversed = new TexturedQuad(face.vertexPositions.clone());
        reversed.flipFace();
        TexturedQuad inverted = new TexturedQuad(face.vertexPositions.clone());
        java.lang.reflect.Field invertNormal = TexturedQuad.class.getDeclaredField("invertNormal");
        invertNormal.setAccessible(true);
        invertNormal.setBoolean(inverted, true);
        TexturedQuad degenerate = new TexturedQuad(new PositionTextureVertex[] {
            new PositionTextureVertex(2, 2, 2, 0, 0), new PositionTextureVertex(2, 2, 2, 1, 0),
            new PositionTextureVertex(2, 2, 2, 1, 1), new PositionTextureVertex(2, 2, 2, 0, 1)
        });
        TexturedQuad[] faces = {face, reversed, inverted, degenerate};
        for (TexturedQuad quad : faces) quad.draw(renderer, 0.5f);
        assertEquals(16, renderer.getVertexCount());
        assertTrue(renderer.argentum$isBuilding());
        ByteBuffer data = renderer.getByteBuffer();
        int offset = 0;
        for (int q = 0; q < faces.length; q++) for (PositionTextureVertex v : faces[q].vertexPositions) {
            assertEquals(v.vector3D.xCoord * .5, data.getFloat(offset), 0.00001);
            assertEquals(v.vector3D.yCoord * .5, data.getFloat(offset + 4), 0.00001);
            assertEquals(v.vector3D.zCoord * .5, data.getFloat(offset + 8), 0.00001);
            assertEquals(v.texturePositionX, data.getFloat(offset + 12), 0);
            assertEquals(v.texturePositionY, data.getFloat(offset + 16), 0);
            assertEquals(0, data.get(offset + 20));
            assertEquals(0, data.get(offset + 21));
            assertEquals(q == 0 ? 127 : q == 3 ? 0 : -127, data.get(offset + 22));
            offset += DefaultVertexFormats.OLDMODEL_POSITION_TEX_NORMAL.getNextOffset();
        }
        renderer.finishDrawing();
        assertFalse(renderer.argentum$isBuilding());
    }
}
