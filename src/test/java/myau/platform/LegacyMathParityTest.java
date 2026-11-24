package myau.platform;

import java.nio.*;
import myau.platform.math.Matrix4f;
import myau.platform.math.Vector3f;
import myau.platform.glu.Project;
import org.junit.Test;
import static org.junit.Assert.*;

public final class LegacyMathParityTest {
    // Exact output recorded from the cached 2.9.4 lwjgl_util jar, before running the relocated code.
    private static final int[] MATRIX={1061158911,0,-1079621918,0,0,1056964608,0,0,1071494104,0,1065353215,0,1078347490,1073741824,1059212326,1065353216};
    @Test public void rotationsTranslationScalingAndUploadOrderMatchLegacyBits() {
        assertArrayEquals(MATRIX,bits(model(),16));
    }
    @Test public void projectionAndUnprojectionMatchLegacyBits() {
        FloatBuffer model=model(),identity=floats(16),screen=floats(3),object=floats(3);
        for(int i=0;i<16;i++)identity.put(i,i%5==0?1f:0f);
        IntBuffer viewport=ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder()).asIntBuffer();
        viewport.put(new int[]{10,20,800,600}).flip();
        assertTrue(Project.gluProject(.25f,-.5f,.75f,model,identity,viewport,screen));
        assertArrayEquals(new int[]{1158430089,1146306560,1065601581},bits(screen,3));
        assertTrue(Project.gluUnProject(screen.get(0),screen.get(1),screen.get(2),model,identity,viewport,object));
        assertArrayEquals(new int[]{1048576004,-1090519040,1061158912},bits(object,3));
    }
    @Test public void singularProjectionFailsWithoutChangingOutput() {
        FloatBuffer zeros=floats(16),result=floats(3);result.put(new float[]{7,8,9}).flip();
        IntBuffer viewport=ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder()).asIntBuffer();
        viewport.put(new int[]{0,0,800,600}).flip();
        assertFalse(Project.gluUnProject(400,300,.5f,zeros,zeros,viewport,result));
        assertEquals(7,result.get(0),0);assertEquals(8,result.get(1),0);assertEquals(9,result.get(2),0);
    }
    private static FloatBuffer model() {
        Matrix4f matrix=new Matrix4f();matrix.rotate((float)(Math.PI/3),new Vector3f(0,1,0));
        matrix.translate(new Vector3f(1,2,3));matrix.scale(new Vector3f(1.5f,.5f,2));
        FloatBuffer buffer=floats(16);matrix.store(buffer);buffer.flip();return buffer;
    }
    private static FloatBuffer floats(int size){return ByteBuffer.allocateDirect(size*4).order(ByteOrder.nativeOrder()).asFloatBuffer();}
    private static int[] bits(FloatBuffer b,int size){int[] result=new int[size];for(int i=0;i<size;i++)result[i]=Float.floatToIntBits(b.get(i));return result;}
}
