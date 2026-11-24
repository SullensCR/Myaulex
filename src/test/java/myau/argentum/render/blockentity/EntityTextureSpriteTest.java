package myau.argentum.render.blockentity;

import net.minecraft.client.resources.data.AnimationFrame;
import net.minecraft.client.resources.data.AnimationMetadataSection;
import org.embeddedt.embeddium.impl.render.chunk.sprite.SpriteTransparencyLevel;
import org.junit.Test;

import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.util.List;

import static org.junit.Assert.*;

public class EntityTextureSpriteTest {
    @Test
    public void rectangularTextureKeepsDimensionsRowsArgbAndSuppliedMipmaps() throws Exception {
        BufferedImage base = image(32, 64, 0);
        for (int y = 0; y < base.getHeight(); y++) {
            for (int x = 0; x < base.getWidth(); x++) base.setRGB(x, y, base.getRGB(x, y) | 0xff000000);
        }
        base.setRGB(30, 63, 0x00123456);
        BufferedImage mip = image(16, 32, 1);
        EntityTextureSprite sprite = new EntityTextureSprite("entity/test");

        sprite.loadSprite(new BufferedImage[]{base, mip}, null);

        assertEquals(32, sprite.getIconWidth());
        assertEquals(64, sprite.getIconHeight());
        assertFalse(sprite.hasAnimationMetadata());
        int[][] levels = sprite.getFrameTextureData(0);
        assertEquals(2048, levels[0].length);
        assertEquals(base.getRGB(0, 0), levels[0][0]);
        assertEquals(base.getRGB(31, 0), levels[0][31]);
        assertEquals(base.getRGB(0, 1), levels[0][32]);
        assertEquals(base.getRGB(31, 63), levels[0][levels[0].length - 1]);
        assertEquals(0x00123456, levels[0][63 * 32 + 30]);
        assertEquals(SpriteTransparencyLevel.TRANSPARENT, sprite.embeddium$getTransparencyLevel());
        assertEquals(mip.getRGB(15, 31), levels[1][levels[1].length - 1]);
    }

    @Test
    public void squareAndAnimatedSpritesUseVanillaLoading() throws Exception {
        EntityTextureSprite square = new EntityTextureSprite("entity/square");
        BufferedImage squareImage = image(16, 16, 0);
        square.loadSprite(new BufferedImage[]{squareImage}, null);
        assertEquals(16, square.getIconWidth());
        assertEquals(16, square.getIconHeight());
        assertEquals(squareImage.getRGB(15, 15), square.getFrameTextureData(0)[0][255]);

        EntityTextureSprite animated = new EntityTextureSprite("entity/animated");
        AnimationMetadataSection metadata = new AnimationMetadataSection(
                List.of(new AnimationFrame(0), new AnimationFrame(1)), 16, 16, 2, false);
        animated.loadSprite(new BufferedImage[]{image(16, 32, 0)}, metadata);
        assertTrue(animated.hasAnimationMetadata());
        assertEquals(16, animated.getIconWidth());
        assertEquals(16, animated.getIconHeight());
        assertEquals(2, animated.getFrameCount());
        assertEquals(16 * 16, animated.getFrameTextureData(1)[0].length);
    }

    @Test
    public void rectangularReuseClearsAnimationAndFrameCounters() throws Exception {
        EntityTextureSprite sprite = new EntityTextureSprite("entity/reused");
        sprite.loadSprite(new BufferedImage[]{image(16, 32, 0)}, new AnimationMetadataSection(
                List.of(new AnimationFrame(0), new AnimationFrame(1)), 16, 16, 2, false));
        field("frameCounter").setInt(sprite, 1);
        field("tickCounter").setInt(sprite, 1);

        sprite.loadSprite(new BufferedImage[]{image(32, 64, 0)}, null);

        assertFalse(sprite.hasAnimationMetadata());
        assertEquals(1, sprite.getFrameCount());
        assertEquals(0, field("frameCounter").getInt(sprite));
        assertEquals(0, field("tickCounter").getInt(sprite));
        assertEquals(32, sprite.getIconWidth());
        assertEquals(64, sprite.getIconHeight());
    }

    @Test
    public void badInputAndMipDimensionsFailBeforeReplacingExistingSprite() throws Exception {
        EntityTextureSprite sprite = new EntityTextureSprite("entity/validated");
        sprite.loadSprite(new BufferedImage[]{image(32, 64, 0)}, null);
        int firstPixel = sprite.getFrameTextureData(0)[0][0];

        assertLoadFails(sprite, null);
        assertLoadFails(sprite, new BufferedImage[0]);
        assertLoadFails(sprite, new BufferedImage[]{null});
        assertLoadFails(sprite, new BufferedImage[]{image(24, 32, 0)});
        assertLoadFails(sprite, new BufferedImage[]{image(17, 32, 0)});
        assertLoadFails(sprite, new BufferedImage[]{image(40, 32, 0)});
        assertLoadFails(sprite, new BufferedImage[]{image(32, 64, 0), image(15, 32, 1)});
        assertLoadFails(sprite, new BufferedImage[]{image(32, 64, 0), image(16, 32, 1), null,
                null, null, null, null});

        assertEquals(32, sprite.getIconWidth());
        assertEquals(64, sprite.getIconHeight());
        assertEquals(firstPixel, sprite.getFrameTextureData(0)[0][0]);
    }

    @Test
    public void invalidBlankArgumentsAreRejectedWithoutGlContext() {
        assertBlankFails(0, 16, 0);
        assertBlankFails(16, -1, 0);
        assertBlankFails(16, 16, -1);
        assertBlankFails(16, 16, 5);
        assertBlankFails(Integer.MAX_VALUE, 2, 0);
    }

    private static BufferedImage image(int width, int height, int salt) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, ((x * 11 + y * 7 + salt) & 255) << 24
                        | ((x + salt) & 255) << 16 | ((y + salt) & 255) << 8 | (x ^ y ^ salt));
            }
        }
        return image;
    }

    private static void assertLoadFails(EntityTextureSprite sprite, BufferedImage[] images) {
        try {
            sprite.loadSprite(images, null);
            fail("Invalid sprite input was accepted");
        } catch (Exception expected) {
            assertTrue(expected instanceof java.io.IOException);
        }
    }

    private static void assertBlankFails(int width, int height, int mipLevels) {
        try {
            EntityTextureSprite.blank("entity/blank", width, height, mipLevels);
            fail("Invalid blank dimensions were accepted");
        } catch (IllegalArgumentException expected) {
            // Invalid arguments are rejected before the mipmap/GL path.
        }
    }

    private static Field field(String name) throws Exception {
        Field field = net.minecraft.client.renderer.texture.TextureAtlasSprite.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
