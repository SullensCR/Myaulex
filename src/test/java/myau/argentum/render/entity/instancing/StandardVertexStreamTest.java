package myau.argentum.render.entity.instancing;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.ByteOrder;
import java.lang.reflect.Field;
import myau.argentum.api.render.instancing.BoxTemplate;
import myau.argentum.api.render.instancing.InstancedGeometryBuffer;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.Test;
import org.lwjgl.BufferUtils;
import static org.junit.Assert.*;

public class StandardVertexStreamTest {
    private static InstancedGeometryBuffer geometry(float... values) {
        FloatBuffer b = BufferUtils.createFloatBuffer(values.length);
        b.put(values).flip();
        return new InstancedGeometryBuffer(b, null, null);
    }
    private static ByteBuffer output(StandardVertexStream s) throws Exception {
        Field f = StandardVertexStream.class.getDeclaredField("data");
        f.setAccessible(true);
        return ((ByteBuffer) f.get(s)).duplicate().order(ByteOrder.nativeOrder());
    }
    private static Instances instances(BoxTemplate box) {
        Instances i = new Instances();
        i.add(new Matrix4f().translation(10, 20, 30).scale(2, 3, 4), 17, 34, 0,
                new Vector4f(1, .5f, .25f, 1), 10, new Vector4f(1), box);
        return i;
    }
    private static void near(float expected, float actual) { assertEquals(expected, actual, .0001f); }
    @Test public void transformsAndConvertsPasses() throws Exception {
        var geo = geometry(1, 2, 3, .25f, .5f, 1, 1, 0, .5f, .5f, 1, .5f);
        var stream = new StandardVertexStream();
        var i = instances(null);
        stream.put(geo, false, i, InstanceRenderPass.NORMAL, 0, null);
        ByteBuffer b = output(stream);
        near(12,b.getFloat(0)); near(26,b.getFloat(4)); near(42,b.getFloat(8));
        near(.25f,b.getFloat(12)); near(.5f,b.getFloat(16));
        near(17,b.getFloat(20)); near(34,b.getFloat(24));
        assertEquals(0x80404080,b.getInt(28));
        assertEquals(105,b.get(32)); assertEquals(70,b.get(33)); assertEquals(0,b.get(34));
        stream.put(geo, false, i, InstanceRenderPass.EMISSIVE, 0, null);
        stream.put(geo, false, i, InstanceRenderPass.EMISSIVE_REPLACE, 0, null);
        stream.put(geo, false, i, InstanceRenderPass.GLINT, 0, null);
        stream.put(geo, false, i, InstanceRenderPass.ITEM_GLINT, 0, new Matrix4f().translation(2,3,0).scale(2));
        stream.put(geo, false, i, InstanceRenderPass.CREEPER_CHARGE, 0, null);
        stream.put(geo, false, i, InstanceRenderPass.WITHER_CHARGE, 0, null);
        b = output(stream);
        near(61680,b.getFloat(36+20)); near(0,b.getFloat(36+24));
        near(240,b.getFloat(72+20)); near(34,b.getFloat(72+24));
        float c=(float)Math.cos(Math.PI/6)/3, s=(float)Math.sin(Math.PI/6)/3;
        near(c*.25f-s*(.5f+.2f),b.getFloat(108+12));
        near(s*.25f+c*(.5f+.2f),b.getFloat(108+16));
        near(2.5f,b.getFloat(144+12)); near(4,b.getFloat(144+16));
        near(.35f,b.getFloat(180+12)); near(.6f,b.getFloat(180+16));
        near(.25f+(float)Math.cos(.2)*3,b.getFloat(216+12)); near(.6f,b.getFloat(216+16));
        assertEquals(7,stream.count());
    }
    @Test public void reconstructsBoxAndGrowsThenResets() throws Exception {
        var geo = geometry(1, 2, 3, 0, 0, 0, 1, 0, 1, 2, 3, 4);
        var box = new BoxTemplate(0,0,0,1,1,1, 2,4, 3,5,7, 64,128,false);
        var i = instances(box);
        var stream = new StandardVertexStream();
        for (int n=0;n<65537;n++) stream.put(geo,true,i,InstanceRenderPass.NORMAL,0,null);
        ByteBuffer b=output(stream);
        near((2+3+14)/64f,b.getFloat(12)); near((4+15+28)/128f,b.getFloat(16));
        assertEquals(0xff4080ff,b.getInt(28));
        near(12,b.getFloat(65536*36)); assertEquals(65537,stream.count());
        stream.reset();
        i.add(new Matrix4f().translation(-2,0,0), 1,2,0,new Vector4f(1),0,new Vector4f(1),null);
        stream.put(geo,false,i,InstanceRenderPass.NORMAL,0,null);
        assertEquals(2,stream.count()); near(-1,output(stream).getFloat(36));
    }
}
