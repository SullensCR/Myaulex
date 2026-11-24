package myau.argentum.render.terrain;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArgentumWorldRendererBatchTest {
    @Test public void repeatedNullWorldCleanupDiscardsPartialCpuBatch() throws Exception {
        var owner=new ArgentumWorldRenderer(null);
        var active=owner.getEntityShadowBatch().getClass().getDeclaredField("active");active.setAccessible(true);active.setBoolean(owner.getEntityShadowBatch(),true);
        owner.setWorld(null);assertShadowIdle(owner);owner.setWorld(null);assertShadowIdle(owner);
    }
    @Test public void unloadedOwnerRemainsCpuOnlyAcrossRepeatedCleanup() {
        var owner = new ArgentumWorldRenderer(null);
        assertFalse(owner.beginEntityBatch(false));
        assertShadowIdle(owner);
        assertFalse(owner.beginEntityBatch(true));
        assertShadowIdle(owner);
        assertEquals(0, owner.renderBlockEntities(0.0f));
        owner.flushEntityBatch();
        assertShadowIdle(owner);
        owner.discardEntityBatch();
        assertShadowIdle(owner);
        owner.setWorld(null);
        assertShadowIdle(owner);
        owner.setWorld(null);
        assertShadowIdle(owner);
        assertFalse(owner.getModelInstancer().isInitialized());
        assertFalse(owner.getModelInstancer().isBatchActive());
    }
    private static void assertShadowIdle(ArgentumWorldRenderer owner) {
        assertFalse(owner.getEntityShadowBatch().isInitialized());
        assertFalse(owner.getEntityShadowBatch().isActive());
    }
}
