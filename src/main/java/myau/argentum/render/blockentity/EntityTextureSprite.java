package myau.argentum.render.blockentity;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.data.AnimationMetadataSection;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Sprite storage for block-entity baking; atlas registration and rendering remain separate. */
public final class EntityTextureSprite extends TextureAtlasSprite {
    EntityTextureSprite(String name) {
        super(name);
    }

    static EntityTextureSprite blank(String name, int width, int height, int mipLevels) {
        validateDimensions(width, height, mipLevels);
        EntityTextureSprite sprite = new EntityTextureSprite(name);
        sprite.width = width;
        sprite.height = height;
        int[][] levels = new int[mipLevels + 1][];
        levels[0] = new int[Math.multiplyExact(width, height)];
        sprite.setFramesTextureData(Collections.singletonList(levels));
        // Like the vanilla mip path, this factory belongs to the active atlas/render context.
        sprite.generateMipmaps(mipLevels);
        return sprite;
    }

    @Override
    public void loadSprite(BufferedImage[] images, AnimationMetadataSection meta) throws IOException {
        validateImages(images);
        int width = images[0].getWidth();
        int height = images[0].getHeight();
        if (Math.min(Integer.lowestOneBit(width), Integer.lowestOneBit(height)) < 16) {
            throw new IOException("Not baking a " + width + "x" + height
                    + " block entity texture; it would lower the block atlas mip level");
        }
        validateMipImages(images, width, height);
        if (meta != null || width == height) {
            super.loadSprite(images, meta);
            return;
        }

        this.resetSprite();
        this.width = width;
        this.height = height;
        int[][] levels = new int[images.length][];
        for (int level = 0; level < images.length; level++) {
            BufferedImage image = images[level];
            if (image != null) {
                levels[level] = new int[Math.multiplyExact(image.getWidth(), image.getHeight())];
                image.getRGB(0, 0, image.getWidth(), image.getHeight(), levels[level], 0, image.getWidth());
            }
        }
        List<int[][]> frames = new ArrayList<>(1);
        frames.add(levels);
        this.setFramesTextureData(frames);
    }

    private static void validateImages(BufferedImage[] images) throws IOException {
        if (images == null || images.length == 0 || images[0] == null) {
            throw new IOException("Block entity texture requires a base image");
        }
    }

    private static void validateMipImages(BufferedImage[] images, int width, int height) throws IOException {
        int maxLevels = maxMipLevels(width, height);
        if (images.length > maxLevels + 1) {
            throw new IOException("Too many block entity mip levels for " + width + "x" + height);
        }
        for (int level = 1; level < images.length; level++) {
            BufferedImage image = images[level];
            if (image != null && (image.getWidth() != width >> level || image.getHeight() != height >> level)) {
                throw new IOException(String.format("Unable to load miplevel: %d, image is size: %dx%d, expected %dx%d",
                        level, image.getWidth(), image.getHeight(), width >> level, height >> level));
            }
        }
        try {
            for (BufferedImage image : images) {
                if (image != null) Math.multiplyExact(image.getWidth(), image.getHeight());
            }
        } catch (ArithmeticException e) {
            throw new IOException("Block entity texture dimensions overflow", e);
        }
    }

    private static void validateDimensions(int width, int height, int mipLevels) {
        if (width <= 0 || height <= 0 || mipLevels < 0 || mipLevels > maxMipLevels(width, height)) {
            throw new IllegalArgumentException("Invalid blank block entity texture dimensions or mip count");
        }
        try {
            Math.multiplyExact(width, height);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Blank block entity texture dimensions overflow", e);
        }
    }

    private static int maxMipLevels(int width, int height) {
        int levels = 0;
        for (int min = Math.min(width, height); min > 1; min >>= 1) {
            levels++;
        }
        return levels;
    }
}
