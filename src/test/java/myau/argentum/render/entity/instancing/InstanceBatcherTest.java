package myau.argentum.render.entity.instancing;

import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.util.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.Test;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import static org.junit.Assert.*;

public class InstanceBatcherTest {
    @SuppressWarnings("unchecked")
    private static List<InstanceBatcher.TextureBatch> queued(InstanceBatcher batcher, InstanceRenderPass pass) throws Exception {
        Field field = InstanceBatcher.class.getDeclaredField("queued");
        field.setAccessible(true);
        return ((Map<InstanceRenderPass, List<InstanceBatcher.TextureBatch>>) field.get(batcher)).get(pass);
    }

    @Test public void groupsCachesAndExpires() throws Exception {
        InstanceBatcher b = new InstanceBatcher();
        ModelBase model = new ModelBase() {};
        assertSame(b.model(model), b.model(model));
        assertNotSame(b.model(model), b.model(new ModelBase() {}));
        InstanceGeometry g = b.model(model).getGeometry(new ModelRenderer(model), 1);
        ResourceLocation a = new ResourceLocation("test:a"), c = new ResourceLocation("test:c");
        var x = b.texture(a, InstanceKind.ENTITY, 1, InstanceRenderPass.NORMAL);
        assertSame(x, b.texture(a, InstanceKind.ENTITY, 1, InstanceRenderPass.NORMAL));
        var y = b.texture(c, InstanceKind.ENTITY, 1, InstanceRenderPass.NORMAL);
        assertNotSame(x, b.texture(a, InstanceKind.ITEM, 1, InstanceRenderPass.NORMAL));
        assertNotSame(x, b.texture(a, InstanceKind.ENTITY, 2, InstanceRenderPass.NORMAL));
        assertNotSame(x, b.texture(a, InstanceKind.ENTITY, 1, InstanceRenderPass.GLINT));
        assertEquals(4, queued(b, InstanceRenderPass.NORMAL).size());
        Vector4f color = new Vector4f(1);
        x.add(g, new Matrix4f().translation(1, 0, 0), 0, 0, 0, color, 11, color, null);
        y.add(g, new Matrix4f().translation(2, 0, 0), 0, 0, 0, color, 22, color, null);
        assertNotSame(g.instances(x), g.instances(y));
        assertEquals(11, Float.intBitsToFloat(g.instances(x).raw()[12]), 0);
        assertEquals(22, Float.intBitsToFloat(g.instances(y).raw()[12]), 0);
        b.clear();
        assertEquals(0, g.instances(x).count());
        assertTrue(queued(b, InstanceRenderPass.NORMAL).isEmpty());
        assertSame(x, b.texture(a, InstanceKind.ENTITY, 1, InstanceRenderPass.NORMAL));
        b.clear();
        for (int i = 0; i < 601; i++) b.clear();
        assertNotSame(x, b.texture(a, InstanceKind.ENTITY, 1, InstanceRenderPass.NORMAL));
        b.delete(null);
        assertNotSame(x, b.texture(a, InstanceKind.ENTITY, 1, InstanceRenderPass.NORMAL));
        assertNotSame(g, b.model(model).getGeometry(new ModelRenderer(model), 1));
    }
}
