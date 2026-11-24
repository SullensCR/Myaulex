package myau.argentum.render.gui.font;



import javax.imageio.ImageIO;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;

public final class Glyph {
    private static final org.apache.logging.log4j.Logger LOGGER = org.apache.logging.log4j.LogManager.getLogger(Glyph.class);
    static final Glyph EMPTY = new Glyph(0.0F, false);

    public final float advance;
    public final float width;
    public final float top;
    public final float height;
    public final float oversample;
    public final boolean unicodePage;

    final Sheet sheet;
    final int srcX;
    final int srcY;
    final int srcWidth;
    final int srcHeight;

    ResourceLocation page;
    public float u0;
    public float v0;
    public float u1;
    public float v1;

    Glyph(float advance, float width, float top, float height, float oversample, boolean unicodePage,
            Sheet sheet, int srcX, int srcY, int srcWidth, int srcHeight) {
        this.advance = advance;
        this.width = width;
        this.top = top;
        this.height = height;
        this.oversample = oversample;
        this.unicodePage = unicodePage;
        this.sheet = sheet;
        this.srcX = srcX;
        this.srcY = srcY;
        this.srcWidth = srcWidth;
        this.srcHeight = srcHeight;
    }

    Glyph(float advance, boolean unicodePage) {
        this(advance, 0.0F, 0.0F, 8.0F, 1.0F, unicodePage, null, 0, 0, 0, 0);
    }

    public boolean visible() {
        return this.sheet != null;
    }

    public ResourceLocation page() {
        return this.page;
    }

    public ResourceLocation texture() {
        return this.sheet.location;
    }

    public float[] texels() {
        if (!this.sheet.load()) return null;
        int scale = this.sheet.scale;
        return new float[] {this.srcX * scale, this.srcY * scale, (this.srcX + this.width * this.oversample) * scale,
                (this.srcY + (this.height - 0.01F) * this.oversample) * scale};
    }

    static final class Sheet {
        private final IResourceManager resources;
        private final ResourceLocation location;
        private final int nominalWidth;
        int[] pixels;
        int width;
        int scale = 1;

        Sheet(ResourceLocation location, int[] pixels, int width) {
            this.resources = null;
            this.location = location;
            this.nominalWidth = width;
            this.pixels = pixels;
            this.width = width;
        }

        Sheet(IResourceManager resources, ResourceLocation location, int nominalWidth) {
            this.resources = resources;
            this.location = location;
            this.nominalWidth = nominalWidth;
        }

        boolean load() {
            if (this.pixels == null) {
                try (InputStream stream = this.resources.getResource(this.location).getInputStream()) {
                    BufferedImage image = ImageIO.read(stream);
                    this.width = image.getWidth();
                    this.scale = Math.max(1, this.width / this.nominalWidth);
                    this.pixels = image.getRGB(0, 0, this.width, image.getHeight(), null, 0, this.width);
                } catch (IOException | RuntimeException e) {
                    LOGGER.warn("Could not read font sheet {}", this.location, e);
                    this.pixels = new int[0];
                }
            }
            return this.pixels.length != 0;
        }
    }
}
