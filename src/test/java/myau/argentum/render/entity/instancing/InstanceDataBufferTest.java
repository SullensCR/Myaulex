package myau.argentum.render.entity.instancing;

import myau.argentum.api.render.instancing.InstanceDataBuffer;
import org.junit.Test;
import java.nio.IntBuffer;
import static org.junit.Assert.*;

public class InstanceDataBufferTest {
    private static class Buffer extends InstanceDataBuffer {
        Buffer(int capacity) { super(5, 1, capacity); }
        void add(int id, float x, float y, float z) {
            int offset = appendOffset();
            int[] data = data();
            data[offset] = id;
            data[offset + 1] = Float.floatToIntBits(x);
            data[offset + 2] = Float.floatToIntBits(y);
            data[offset + 3] = Float.floatToIntBits(z);
            data[offset + 4] = id * 10;
            finishInstance();
        }
    }
    private static int[] record(int id, float x, float y, float z) {
        return new int[]{id, Float.floatToIntBits(x), Float.floatToIntBits(y), Float.floatToIntBits(z), id * 10};
    }
    private static void assertUpload(Buffer b, int[]... records) {
        IntBuffer upload = b.upload();
        assertEquals(0, upload.position());
        assertEquals(records.length * 5, upload.limit());
        for (int[] record : records) for (int value : record) assertEquals(value, upload.get());
    }
    @Test public void sortGrowUploadAndReuse() {
        Buffer b = new Buffer(0);
        b.sortBackToFront();
        assertUpload(b);
        b.add(1, 1, 0, 0);
        b.sortBackToFront();
        assertUpload(b, record(1, 1, 0, 0));
        b.add(2, 0, 3, 4);
        b.add(3, 0, 2, 0);
        b.sortBackToFront();
        assertEquals(3, b.count());
        assertUpload(b, record(2, 0, 3, 4), record(3, 0, 2, 0), record(1, 1, 0, 0));
        assertUpload(b, record(2, 0, 3, 4), record(3, 0, 2, 0), record(1, 1, 0, 0));
        b.clear();
        b.sortBackToFront();
        assertEquals(0, b.count());
        assertUpload(b);
        b.add(4, 0, 0, -6);
        assertUpload(b, record(4, 0, 0, -6));
        for (int i = 5; i < 12; i++) b.add(i, i, 0, 0);
        assertEquals(40, b.upload().limit());
        b.sortBackToFront();
        assertUpload(b, record(11,11,0,0), record(10,10,0,0), record(9,9,0,0), record(8,8,0,0), record(7,7,0,0), record(4,0,0,-6), record(6,6,0,0), record(5,5,0,0));
    }
    @Test public void passGroupsAndChargeTypes() {
        for (InstanceRenderPass pass : new InstanceRenderPass[]{InstanceRenderPass.NORMAL, InstanceRenderPass.CULL_FRONT, InstanceRenderPass.CULL_BACK, InstanceRenderPass.NO_CULL, InstanceRenderPass.ITEM, InstanceRenderPass.ITEM_NO_CULL, InstanceRenderPass.TRANSLUCENT}) assertTrue(pass.isBase());
        for (InstanceRenderPass pass : new InstanceRenderPass[]{InstanceRenderPass.EMISSIVE, InstanceRenderPass.EMISSIVE_REPLACE, InstanceRenderPass.GLINT, InstanceRenderPass.ITEM_GLINT, InstanceRenderPass.CREEPER_CHARGE, InstanceRenderPass.WITHER_CHARGE}) assertFalse(pass.isBase());
        for (InstanceRenderPass pass : InstanceRenderPass.values()) assertEquals(pass == InstanceRenderPass.CREEPER_CHARGE ? 1 : pass == InstanceRenderPass.WITHER_CHARGE ? 2 : 0, pass.chargePass);
    }
}
