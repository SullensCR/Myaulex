package myau.argentum.render.blockentity;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/** Atlas-space coordinates and the first frame's CPU texels for a baked texture. */
public record BakedTextureRegion(float u, float v, float width, float height, int[] texels,
                                 int texelWidth, int texelHeight) {
    static BakedTextureRegion of(TextureAtlasSprite sprite) {
        float atlasWidth = atlasSize(sprite.getIconWidth(), sprite.getMinU(), sprite.getMaxU());
        float atlasHeight = atlasSize(sprite.getIconHeight(), sprite.getMinV(), sprite.getMaxV());
        int[][] frame = sprite.getFrameCount() > 0 ? sprite.getFrameTextureData(0) : null;
        return new BakedTextureRegion(sprite.getOriginX() / atlasWidth, sprite.getOriginY() / atlasHeight,
                sprite.getIconWidth() / atlasWidth, sprite.getIconHeight() / atlasHeight,
                frame != null && frame.length > 0 ? frame[0] : null,
                sprite.getIconWidth(), sprite.getIconHeight());
    }

    static float atlasSize(int spriteSize, float min, float max) {
        float span = max - min;
        float ratio = (spriteSize - 0.02F) / span;
        float size = Math.round(ratio);
        if (spriteSize <= 0 || !Float.isFinite(min) || !Float.isFinite(max)
                || !Float.isFinite(span) || span <= 0.0F || !Float.isFinite(ratio)
                || ratio >= Integer.MAX_VALUE || size <= 0.0F) {
            throw new IllegalArgumentException("Invalid texture atlas sprite geometry");
        }
        return size;
    }
}
