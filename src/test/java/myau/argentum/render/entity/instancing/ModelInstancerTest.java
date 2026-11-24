package myau.argentum.render.entity.instancing;

import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.model.ModelBox;
import net.minecraft.util.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.Test;
import static org.junit.Assert.*;

public class ModelInstancerTest {
    private static Object field(Object object,String name) throws Exception {
        var f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);
    }
    private static void set(Object object,String name,Object value) throws Exception {
        var f=object.getClass().getDeclaredField(name);f.setAccessible(true);f.set(object,value);
    }
    @Test public void cpuOwnersAndRetirement() {
        ModelInstancer owner = new ModelInstancer(), other = new ModelInstancer();
        ModelBase model = new ModelBase() {};
        ModelRenderer part = new ModelRenderer(model);
        part.addBox(0, 0, 0, 2, 3, 4);
        assertFalse(owner.isInitialized());
        assertSame(owner.model(model), owner.model(model));
        assertNotSame(owner.model(model), other.model(model));
        assertSame(owner.boxTemplates(part), owner.boxTemplates(part));
        assertNotSame(owner.boxTemplates(part), other.boxTemplates(part));
        assertSame(owner.arrow(), owner.arrow());
        assertSame(owner.boxGeometry(false), owner.boxGeometry(false));
        assertNotSame(owner.boxGeometry(false), owner.boxGeometry(true));
        assertFalse(owner.submit(owner.arrow(), new ResourceLocation("test"), InstanceRenderPass.values()[0], new Matrix4f(), 0, new Vector4f(), 0, new Vector4f(), null, InstanceKind.ENTITY, 0));
        owner.discardBatch();
        var old = owner.model(model);
        owner.close(null);
        assertNotSame(old, owner.model(model));
        assertFalse(owner.isInitialized());
    }

    @Test public void invalidBoxTemplatesFallBackUntilOwnerRetirement() {
        var owner=new ModelInstancer();
        var part=new ModelRenderer(new ModelBase() {});
        part.cubeList.add(new ModelBox(part,0,0,0,0,0,0,2,3,0));
        assertNull(owner.boxTemplates(part));
        part.cubeList.clear();part.addBox(0,0,0,2,3,4);
        assertNull("shape decisions remain cached until reload",owner.boxTemplates(part));
        owner.reload(null);
        assertNotNull(owner.boxTemplates(part));
        assertEquals(1,owner.boxTemplates(part).length);
        owner.close(null);
    }

    @Test public void activeCpuSubmissionDiscardAndReuseDoNotInitializeGraphics() throws Exception {
        var owner=new ModelInstancer();var geometry=owner.arrow();
        var texture=new ResourceLocation("probe:owner");var matrix=new Matrix4f();
        // Exercise the CPU queue with graphics/texture arrays uninitialized, rather than creating a test GL context.
        set(owner,"batchActive",true);
        assertTrue(owner.submit(geometry,texture,InstanceRenderPass.NORMAL,matrix,0x220011,
                new Vector4f(1),0,new Vector4f(0),null,InstanceKind.ITEM,7));
        assertEquals(1,field(owner,"instanceCount"));
        owner.setShadowPass(true);
        assertTrue(owner.submit(geometry,texture,InstanceRenderPass.GLINT,matrix,0,
                new Vector4f(1),0,new Vector4f(0),null,InstanceKind.ITEM,7));
        assertEquals("shadow effects do not enter the queue",1,field(owner,"instanceCount"));
        assertSame(texture,field(owner,"selectedTexture"));
        assertNotNull(field(owner,"selectedTextureBatch"));
        owner.discardBatch();assertFalse(owner.isBatchActive());
        for(String name:new String[]{"selectedTexture","selectedTextureBatch","selectedPass","selectedKind","drawTarget"})
            assertNull("discard releases "+name,field(owner,name));
        assertEquals(-1,field(owner,"selectedFrame"));
        assertEquals(0,geometry.instances(((InstanceBatcher)field(owner,"batcher"))
                .texture(texture,InstanceKind.ENTITY,0,InstanceRenderPass.NORMAL)).count());
        set(owner,"batchActive",true);
        assertTrue(owner.submit(geometry,texture,InstanceRenderPass.NORMAL,matrix,0,
                new Vector4f(1),0,new Vector4f(0),null,InstanceKind.ENTITY,0));
        assertFalse(owner.isInitialized());
        for(String name:new String[]{"vertexBuffer","instanceBuffer","tessellation"})
            assertNull(name,field(geometry.buffers(),name));
        var stream=field(owner,"standardVertices");
        assertNull(field(stream,"array"));assertNull(field(stream,"buffer"));
        var oldArrow=owner.arrow();
        owner.close(null);owner.close(null);
        assertFalse(owner.isBatchActive());assertFalse(owner.usesStandardAttributes());assertFalse(owner.isShadowPass());
        assertNotSame(oldArrow,owner.arrow());
        assertEquals(0,owner.flush(null,null).draws());
        owner.close(null);
    }
}
