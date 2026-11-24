package myau.argentum;

import myau.argentum.api.render.instancing.TextureArrayManager;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.resources.IResourceManager;
import org.junit.Test;
import static org.junit.Assert.*;

public class TextureArrayManagerTest {
    @Test public void constructionAndUnallocatedDeletionNeedNoGl() {
        assertNotNull(new TextureArrayManager());
        AbstractTexture texture = new AbstractTexture() {
            @Override public void loadTexture(IResourceManager resources) { }
        };
        int generation = texture.argentum$getGeneration();
        texture.deleteGlTexture();
        assertEquals(generation, texture.argentum$getGeneration());
    }

    @Test public void managerEvictsUnallocatedTexturesWithoutAllocating() {
        TextureManager manager = new TextureManager(null);
        var location = new net.minecraft.util.ResourceLocation("test:unallocated");
        AbstractTexture texture = new AbstractTexture() {
            @Override public void loadTexture(IResourceManager resources) { }
            @Override public int getGlTextureId() { throw new AssertionError("deletion must not allocate a texture"); }
        };
        assertTrue(manager.loadTexture(location, texture));
        manager.deleteTexture(location);
        assertNull(manager.getTexture(location));
        assertEquals(0, texture.argentum$getGeneration());
        manager.deleteTexture(location);
    }
}
