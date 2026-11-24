package myau.argentum.render.blockentity;

import org.junit.Test;

import static org.junit.Assert.*;

public class BakedTextureRegionTest {
    @Test
    public void spriteRegionReconstructsAtlasAndCarriesCpuTexels() {
        EntityTextureSprite sprite = new EntityTextureSprite("argentum:test/region");
        sprite.setIconWidth(32);
        sprite.setIconHeight(16);
        sprite.initSprite(256, 128, 64, 32, false);
        int[] pixels = new int[32 * 16];
        pixels[7] = 0x7f123456;
        sprite.setFramesTextureData(java.util.Collections.singletonList(new int[][]{pixels}));

        BakedTextureRegion region = BakedTextureRegion.of(sprite);

        assertEquals(64 / 256.0F, region.u(), 0.00001F);
        assertEquals(32 / 128.0F, region.v(), 0.00001F);
        assertEquals(32 / 256.0F, region.width(), 0.00001F);
        assertEquals(16 / 128.0F, region.height(), 0.00001F);
        assertSame(pixels, region.texels());
        assertEquals(32, region.texelWidth());
        assertEquals(16, region.texelHeight());
        assertEquals(0x7f123456, region.texels()[7]);
    }

    @Test
    public void atlasSizeRejectsImpossibleUvSpans() {
        assertEquals(256.0F, BakedTextureRegion.atlasSize(32, 0.25F, 0.375F), 0.0F);
        assertAtlasSizeFails(32, 0.5F, 0.5F);
        assertAtlasSizeFails(32, Float.NaN, 1.0F);
        assertAtlasSizeFails(0, 0.0F, 1.0F);
        assertAtlasSizeFails(32, 0.0F, Float.MIN_VALUE);
    }

    private static void assertAtlasSizeFails(int spriteSize, float min, float max) {
        try {
            BakedTextureRegion.atlasSize(spriteSize, min, max);
            fail("Invalid atlas geometry was accepted");
        } catch (IllegalArgumentException expected) {
            // Geometry is rejected before any texture mutation.
        }
    }
}
