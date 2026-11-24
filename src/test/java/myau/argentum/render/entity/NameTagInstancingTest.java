package myau.argentum.render.entity;

import java.lang.reflect.Field;
import java.nio.FloatBuffer;
import org.joml.Matrix4f;
import org.junit.Test;
import static org.junit.Assert.*;

public class NameTagInstancingTest {
    private static Field field(String name) throws Exception {
        Field f = NameTagInstancing.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    @Test public void lifecyclePackingAndCache() throws Exception {
        NameTagInstancing batch = new NameTagInstancing();
        assertFalse(batch.hasTags());
        batch.discardTags(); batch.beginFrame(); batch.close(null); batch.close(null);
        FloatBuffer tags = FloatBuffer.allocate(24);
        field("tags").set(batch, tags);
        assertEquals(0, batch.tag(new Matrix4f().translation(10, 20, 30).scale(2, 3, 4), 5, 6, 7, 8, 128));
        float[] expected = {2, 0, 20, 7, 0, 3, 38, 8, 0, 0, 30, 128f / 255};
        for (int i = 0; i < expected.length; i++) assertEquals(expected[i], tags.get(i), 0.00001f);
        assertTrue(batch.hasTags()); batch.discardTags(); assertFalse(batch.hasTags());
        NameTagQuadCache empty = new NameTagQuadCache();
        assertEquals(-1, batch.quads(empty, new int[0], 0)); assertTrue(empty.rejected);
        NameTagQuadCache incomplete = new NameTagQuadCache();
        assertEquals(-1, batch.quads(incomplete, new int[25], 25)); assertTrue(incomplete.rejected);
        NameTagQuadCache mixed = new NameTagQuadCache();
        int[] vertices = new int[24]; vertices[11] = 1;
        assertEquals(-1, batch.quads(mixed, vertices, vertices.length)); assertTrue(mixed.rejected);
        vertices[11] = 0; assertEquals(-1, batch.quads(mixed, vertices, vertices.length));
        NameTagQuadCache cached = new NameTagQuadCache();
        cached.owner = field("cacheKey").get(batch);
        cached.generation = field("generation").getInt(batch); cached.base = 42;
        assertEquals(42, batch.quads(cached, vertices, vertices.length));
        NameTagInstancing replacement = new NameTagInstancing();
        field("generation").setInt(replacement, cached.generation);
        assertEquals(-1, replacement.quads(cached, new int[0], 0));
        replacement.close(null);
        field("quadRow").setInt(batch, 128); field("quadColumn").setInt(batch, 12);
        batch.beginFrame();
        assertEquals(0, field("quadRow").getInt(batch)); assertEquals(0, field("quadColumn").getInt(batch));
        assertNotEquals(cached.generation, field("generation").getInt(batch));
        assertEquals(-1, batch.quads(cached, new int[0], 0));
    }
}
