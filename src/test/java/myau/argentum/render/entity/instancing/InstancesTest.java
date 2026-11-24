package myau.argentum.render.entity.instancing;

import myau.argentum.api.render.instancing.BoxTemplate;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public class InstancesTest {
    @Test public void packsTransformedRecordAndBox() {
        Instances instances = new Instances();
        Matrix4f m = new Matrix4f().translate(3, -4, 5).rotateZ((float)Math.PI / 2).scale(2, 3, 4);
        BoxTemplate box = new BoxTemplate(0, 0, 0, 1, 1, 1, 258, 513, 7, 8, 9, 64, 128, false);
        instances.add(m, 257.9f, -2, 259, new Vector4f(-1, .5f, 1.2f, .1f), 2.5f,
                new Vector4f(1, 0, .25f, .75f), box);
        int[] d = instances.raw();
        float[] expected = {0, 2, 0, -3, 0, 0, 0, 0, 4, 3, -4, 5, 2.5f};
        for (int i = 0; i < expected.length; i++) assertEquals(expected[i], Float.intBitsToFloat(d[i]), 0.00001f);
        assertEquals(1, d[13] & 255); assertEquals(254, d[13] >>> 8 & 255); assertEquals(3, d[13] >>> 16 & 255);
        assertEquals(0, d[14] & 255); assertEquals(128, d[14] >>> 8 & 255); assertEquals(255, d[14] >>> 16 & 255); assertEquals(26, d[14] >>> 24);
        assertEquals(255, d[15] & 255); assertEquals(0, d[15] >>> 8 & 255); assertEquals(64, d[15] >>> 16 & 255); assertEquals(191, d[15] >>> 24);
        assertEquals(258, d[16] & 65535); assertEquals(513, d[16] >>> 16);
        assertEquals(64, d[17] & 65535); assertEquals(128, d[17] >>> 16);
        assertEquals(7, d[18] & 255); assertEquals(8, d[18] >>> 8 & 255); assertEquals(9, d[18] >>> 16 & 255);
    }
    @Test public void growsSortsWholeRecordsAndReuses() {
        Instances b = new Instances();
        Vector4f color = new Vector4f(1);
        for (int i = 0; i < 70; i++) b.add(new Matrix4f().translation(i, i * 2, -i * 3), i, 0, i, color, i, color, null);
        assertEquals(70, b.count());
        int[] last = Arrays.copyOfRange(b.raw(), 69 * Instances.INTS, 70 * Instances.INTS);
        assertEquals(0, last[16] | last[17] | last[18]);
        b.sortBackToFront();
        assertArrayEquals(last, Arrays.copyOfRange(b.raw(), 0, Instances.INTS));
        for (int i = 0; i < 70; i++) {
            int offset = i * Instances.INTS;
            int id = 69 - i;
            assertEquals(id, Float.intBitsToFloat(b.raw()[offset + 12]), 0);
            assertEquals(id, b.raw()[offset + 13] & 255);
            assertEquals(id * -3, Float.intBitsToFloat(b.raw()[offset + 11]), 0);
        }
        b.clear(); assertEquals(0, b.count());
        b.add(new Matrix4f().translation(0, 0, 6), 0, 0, 0, color, 42, color, null);
        assertEquals(1, b.count()); assertEquals(42, Float.intBitsToFloat(b.raw()[12]), 0);
    }
}
