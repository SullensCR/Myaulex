package myau.argentum.render.entity.instancing;

import net.minecraft.client.model.*;
import net.minecraft.util.Vec3;
import org.junit.Test;
import java.nio.FloatBuffer;
import static org.junit.Assert.*;

public class ModelGeometryTest {
    private ModelRenderer part() { return new ModelRenderer(new ModelBase() {}); }

    @Test public void reusesPartsAcrossOrderAndIsolatesOwners() {
        ModelGeometry owner = new ModelGeometry(), other = new ModelGeometry();
        ModelRenderer a = part(), b = part();
        InstanceGeometry ga = owner.getGeometry(a, .25f), gb = owner.getGeometry(b, .25f);
        assertNotSame(ga, gb);
        owner.begin();
        assertSame(gb, owner.getGeometry(b, .25f));
        assertSame(ga, owner.getGeometry(a, .25f));
        owner.begin();
        assertSame(ga, owner.getGeometry(a, .25f));
        assertNotSame(ga, other.getGeometry(a, .25f));
        assertFalse(ga.usesBoxInstancing());
        assertEquals(0, ga.buffers().vertices().remaining());
    }

    @Test public void capturesVanillaGeometryAndRecapturesAfterDelete() {
        ModelGeometry owner = new ModelGeometry();
        ModelRenderer part = part();
        ModelBox box = new ModelBox(part, 3, 7, 1, 2, 3, 3, 4, 5, 0);
        part.cubeList.add(box);
        InstanceGeometry first = owner.getGeometry(part, .25f);
        FloatBuffer data = first.buffers().vertices().duplicate();
        assertEquals(24 * 12, data.remaining());
        for (TexturedQuad face : box.argentum$getFaces()) {
            PositionTextureVertex[] v = face.vertexPositions;
            Vec3 n = v[1].vector3D.subtractReverse(v[2].vector3D).crossProduct(v[1].vector3D.subtractReverse(v[0].vector3D)).normalize();
            for (PositionTextureVertex vertex : v) {
                assertEquals(vertex.vector3D.xCoord * .25, data.get(), .00001);
                assertEquals(vertex.vector3D.yCoord * .25, data.get(), .00001);
                assertEquals(vertex.vector3D.zCoord * .25, data.get(), .00001);
                assertEquals(vertex.texturePositionX, data.get(), 0); assertEquals(vertex.texturePositionY, data.get(), 0);
                assertEquals(n.xCoord, data.get(), .00001); assertEquals(n.yCoord, data.get(), .00001); assertEquals(n.zCoord, data.get(), .00001);
                for (int i = 0; i < 4; i++) assertEquals(1f, data.get(), 0);
            }
        }
        owner.delete(null);
        part.cubeList.clear();
        owner.begin();
        InstanceGeometry next = owner.getGeometry(part, .5f);
        assertNotSame(first, next);
        assertEquals(0, next.buffers().vertices().remaining());
    }
}
