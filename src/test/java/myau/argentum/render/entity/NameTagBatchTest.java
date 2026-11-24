package myau.argentum.render.entity;

import java.lang.reflect.Field;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.List;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.joml.Matrix4f;
import org.junit.Test;
import org.lwjgl.opengl.GL11;
import static org.junit.Assert.*;

public class NameTagBatchTest {
    private static Object get(Object object, String name) throws Exception {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    @Test public void capturesDecorationsAndDiscardsFinishedBuffers() throws Exception {
        NameTagBatch batch = new NameTagBatch();
        batch.flush(); batch.end();
        batch.begin(new Matrix4f().translation(10, 20, 30), true);
        batch.enter(); batch.translate(1, 2, 3); batch.scale(2, 3, 4);
        batch.setLight(12, 34);
        int[] quad = new int[16];
        for (int i = 0; i < 4; i++) {
            quad[i * 4] = Float.floatToRawIntBits(1);
            quad[i * 4 + 1] = Float.floatToRawIntBits(1);
            quad[i * 4 + 3] = 0x12345678;
        }
        batch.text(null, quad, quad.length, 0, 0, 64);
        batch.text(null, quad, quad.length, 0, 0, 64);
        assertEquals(1, get(batch, "passCount"));
        Object pass = ((List<?>) get(batch, "passes")).get(0);
        WorldRenderer buffer = (WorldRenderer) get(pass, "buffer");
        assertEquals(8, buffer.getVertexCount());
        IntBuffer data = buffer.argentum$rawIntBuffer();
        assertEquals(13, Float.intBitsToFloat(data.get(0)), 0);
        assertEquals(25, Float.intBitsToFloat(data.get(1)), 0);
        assertEquals(33, Float.intBitsToFloat(data.get(2)), 0);
        assertEquals(0, data.get(3)); assertEquals(0, data.get(4));
        boolean little = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
        assertEquals(little ? 0x40345678 : 0x12345640, data.get(5));
        assertEquals(little ? 12 | 34 << 16 : 34 | 12 << 16, data.get(6));
        buffer.finishDrawing(); batch.discard();
        assertEquals(0, get(batch, "passCount"));
        assertEquals(0, get(pass, "refCount"));
        assertEquals(0, buffer.getVertexCount());
        assertFalse(((NameTagInstancing) get(batch, "instancing")).hasTags());
        batch.close(null); batch.close(null);
    }

    @Test public void unsupportedInputRemainsCallerOwned() {
        NameTagBatch batch = new NameTagBatch();
        batch.begin(new Matrix4f(), true); batch.enter();
        WorldRenderer input = new WorldRenderer(128);
        input.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        assertFalse(batch.capture(input));
        assertTrue(input.argentum$isBuilding());
        input.finishDrawing(); input.reset(); batch.end(); batch.close(null);
    }

    @Test public void matrixTrackingAndRecovery() throws Exception {
        NameTagBatch batch = new NameTagBatch();
        batch.begin(new Matrix4f(), true); batch.enter();
        batch.pushMatrix(); batch.translate(2, 0, 0); batch.popMatrix();
        batch.matrixMode(GL11.GL_TEXTURE); batch.translate(99, 0, 0);
        batch.matrixMode(GL11.GL_MODELVIEW);
        int[] quad = new int[16];
        batch.text(null, quad, quad.length, 0, 0, 255);
        Object pass = ((List<?>) get(batch, "passes")).get(0);
        WorldRenderer buffer = (WorldRenderer) get(pass, "buffer");
        assertEquals(0, Float.intBitsToFloat(buffer.argentum$rawIntBuffer().get(0)), 0);
        batch.popMatrix(); assertFalse(batch.canCaptureText());
        batch.exit(); batch.enter();
        assertFalse((boolean) get(batch, "lost"));
        batch.discard(); batch.close(null);
    }
}
