package myau.argentum;

import myau.argentum.api.render.instancing.BoxTemplate;
import myau.argentum.api.render.instancing.ModelPartGeometry;
import net.minecraft.client.model.*;
import net.minecraft.util.Vec3;
import org.junit.Test;
import java.nio.FloatBuffer;
import static org.junit.Assert.*;

public class ModelPartGeometryTest {
    private ModelRenderer part() { return new ModelRenderer(new ModelBase() {}); }
    @Test public void reconstructsRealBoxes() {
        for (boolean mirror : new boolean[]{false, true}) for (float inflation : new float[]{0, 0.5f}) {
            ModelRenderer part = part();
            ModelBox box = new ModelBox(part, 3, 7, -2, 4, 9, 5, 6, 3, inflation, mirror);
            BoxTemplate t = BoxTemplate.of(part, box);
            assertNotNull(t);
            for (int face = 0; face < 6; face++) for (int i = 0; i < 4; i++) {
                int source = t.flipped() ? 3-i : i;
                int corner = BoxTemplate.FACE_CORNERS[face][source];
                PositionTextureVertex v = box.argentum$getFaces()[face].vertexPositions[i];
                assertEquals(v.vector3D.xCoord, BoxTemplate.cornerHighX(corner) != t.flipped() ? t.maxX() : t.minX(), 0.0001);
                assertEquals(v.vector3D.yCoord, BoxTemplate.cornerHighY(corner) ? t.maxY() : t.minY(), 0.0001);
                assertEquals(v.vector3D.zCoord, BoxTemplate.cornerHighZ(corner) ? t.maxZ() : t.minZ(), 0.0001);
                assertEquals(v.texturePositionX, t.faceU(face, source), 0.0001);
                assertEquals(v.texturePositionY, t.faceV(face, source), 0.0001);
            }
            box.argentum$getFaces()[0].vertexPositions[0] = new PositionTextureVertex(100, 100, 100, 0, 0);
            assertNull(BoxTemplate.of(part, box));
        }
        ModelRenderer part = part();
        assertNull(BoxTemplate.of(part, new ModelBox(part, 0, 0, 0, 0, 0, 0, 2, 3, 0)));
        ModelBox box = new ModelBox(part, 0, 0, 0, 0, 0, 2, 2, 2, 0);
        part.textureWidth = 0;
        assertNull(BoxTemplate.of(part, box));
        part.textureWidth = Float.POSITIVE_INFINITY;
        assertNull(BoxTemplate.of(part, box));
    }
    @Test public void emitsVanillaVerticesAndNormals() {
        ModelRenderer part = part();
        assertEquals(0, ModelPartGeometry.create(part, 0.25f).vertexCount());
        part.cubeList.add(new ModelBox(part, 0, 0, 1, 2, 3, 3, 4, 5, 0));
        part.cubeList.add(new ModelBox(part, 2, 3, -1, 0, 2, 0, 2, 3, 0));
        ModelPartGeometry geometry = ModelPartGeometry.create(part, 0.25f);
        assertEquals(48, geometry.vertexCount());
        FloatBuffer data = geometry.vertices();
        for (ModelBox box : part.cubeList) for (TexturedQuad face : box.argentum$getFaces()) {
            PositionTextureVertex[] v = face.vertexPositions;
            Vec3 normal = v[1].vector3D.subtractReverse(v[2].vector3D).crossProduct(v[1].vector3D.subtractReverse(v[0].vector3D)).normalize();
            for (PositionTextureVertex vertex : v) {
                assertEquals(vertex.vector3D.xCoord * .25, data.get(), 0.00001);
                assertEquals(vertex.vector3D.yCoord * .25, data.get(), 0.00001);
                assertEquals(vertex.vector3D.zCoord * .25, data.get(), 0.00001);
                assertEquals(vertex.texturePositionX, data.get(), 0f); assertEquals(vertex.texturePositionY, data.get(), 0f);
                assertEquals(normal.xCoord, data.get(), 0.00001); assertEquals(normal.yCoord, data.get(), 0.00001); assertEquals(normal.zCoord, data.get(), 0.00001);
                for (int i=0;i<4;i++) assertEquals(1f, data.get(), 0f);
            }
        }
    }
    @Test public void formatMatchesEncodedRecords() {
        var vertex = myau.argentum.render.entity.instancing.InstancedVertexFormats.ENTITY_VERTEX;
        var instance = myau.argentum.render.entity.instancing.InstancedVertexFormats.ENTITY_INSTANCE;
        assertEquals(48, vertex.getStride());
        assertEquals(20, vertex.getAttribute("aNormal").getPointer());
        assertEquals(32, vertex.getAttribute("aVertexColor").getPointer());
        assertEquals(org.embeddedt.embeddium.impl.gl.attribute.GlVertexAttributeFormat.FLOAT, vertex.getAttribute("aTexCoord").getFormat());
        assertEquals(76, instance.getStride());
        assertEquals(64, instance.getAttribute("aBoxTexture").getPointer());
        assertEquals(org.embeddedt.embeddium.impl.gl.attribute.GlVertexAttributeFormat.UNSIGNED_SHORT, instance.getAttribute("aBoxTexture").getFormat());
        assertTrue(instance.getAttribute("aColor").isNormalized());
    }
}
