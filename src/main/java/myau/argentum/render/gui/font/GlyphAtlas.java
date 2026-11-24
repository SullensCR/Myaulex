package myau.argentum.render.gui.font;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;

import java.util.List;
import org.lwjgl.opengl.*;

final class GlyphAtlas {
    static final int SIZE = 512;
    static final float WHITE = 0.5F / SIZE;

    private final String name;
    private final List<Page> pages = new ObjectArrayList<>(1);
    private int x;
    private int y;
    private int rowHeight;

    GlyphAtlas(String name) {
        this.name = name;
    }

    void bake(Glyph glyph) {
        Glyph.Sheet sheet = glyph.sheet;
        if (sheet == null || !sheet.load()) return;
        int scale = sheet.scale;
        long sx = (long) glyph.srcX * scale, sy = (long) glyph.srcY * scale;
        long w = (long) glyph.srcWidth * scale, h = (long) glyph.srcHeight * scale;
        if (scale <= 0 || sheet.width <= 0 || sx < 0 || sy < 0 || w <= 0 || h <= 0
                || w >= SIZE || h >= SIZE || sx + w > sheet.width
                || sy + h > sheet.pixels.length / sheet.width) return;
        int width = (int) w, height = (int) h;

        if (this.pages.isEmpty()) this.addPage();
        int oldX = this.x, oldY = this.y, oldRowHeight = this.rowHeight;
        if (this.x + width > SIZE) this.newRow();
        if (this.y + height > SIZE) {
            try { this.addPage(); } catch (Throwable failure) {
                this.x = oldX; this.y = oldY; this.rowHeight = oldRowHeight;
                throw failure;
            }
            if (this.x + width > SIZE) this.newRow();
        }

        int[] texels = new int[width * height];
        for (int row = 0; row < height; row++) {
            System.arraycopy(sheet.pixels, (int) ((sy + row) * sheet.width + sx), texels, row * width, width);
        }
        Page page = this.pages.get(this.pages.size() - 1);
        page.upload(texels, width, height, this.x, this.y);

        glyph.page = page.id;
        glyph.u0 = this.x / (float) SIZE;
        glyph.v0 = this.y / (float) SIZE;
        glyph.u1 = (this.x + glyph.width * glyph.oversample * scale) / SIZE;
        glyph.v1 = (this.y + (glyph.height - 0.01F) * glyph.oversample * scale) / SIZE;

        this.x += width;
        this.rowHeight = Math.max(this.rowHeight, height);
    }

    ResourceLocation whitePage(ResourceLocation current) {
        for (Page page : this.pages) {
            if (page.id == current) return current;
        }
        if (this.pages.isEmpty()) this.addPage();
        return this.pages.get(0).id;
    }

    void reset() {
        Throwable failure = null;
        for (Page page : this.pages) {
            try { page.retire(); } catch (Throwable t) {
                if (failure == null) failure = t; else failure.addSuppressed(t);
            }
        }
        this.pages.clear();
        this.x = this.y = this.rowHeight = 0;
        if (failure instanceof RuntimeException e) throw e;
        if (failure instanceof Error e) throw e;
    }

    private void newRow() {
        this.x = 0;
        this.y += this.rowHeight;
        this.rowHeight = 0;
    }

    private void addPage() {
        Page page = new Page(new ResourceLocation("argentum", "font/" + this.name + "/" + this.pages.size()));
        try {
            Minecraft.getMinecraft().getTextureManager().loadTexture(page.id, page);
            page.upload(new int[] {-1}, 1, 1, 0, 0);
            this.pages.add(page);
        } catch (Throwable failure) {
            try { page.retire(); } catch (Throwable cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
        this.x = 1;
        this.y = 0;
        this.rowHeight = 1;
    }

    private static final class Page extends AbstractTexture {
        private final ResourceLocation id;

        private Page(ResourceLocation id) {
            this.id = id;
        }

        @Override
        public void loadTexture(IResourceManager resourceManager) {
        }

        private void retire() {
            var manager = Minecraft.getMinecraft().getTextureManager();
            if (manager.getTexture(this.id) == this) {
                try {
                    manager.deleteTexture(this.id);
                } catch (Throwable failure) {
                    try { this.deleteGlTexture(); } catch (Throwable cleanup) { failure.addSuppressed(cleanup); }
                    throw failure;
                }
            } else {
                this.deleteGlTexture();
            }
        }

        private void upload(int[] texels, int width, int height, int x, int y) {
            int actualUnit = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            int cachedUnit = GlStateManager.getActiveTextureUnit();
            int cachedTexture = GlStateManager.getBoundTexture(GL13.GL_TEXTURE0);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            int actualTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            int[] names = {GL11.GL_UNPACK_ALIGNMENT, GL11.GL_UNPACK_ROW_LENGTH, GL11.GL_UNPACK_SKIP_ROWS,
                    GL11.GL_UNPACK_SKIP_PIXELS, GL11.GL_UNPACK_SWAP_BYTES, GL11.GL_UNPACK_LSB_FIRST};
            int[] values = new int[names.length];
            for (int i = 0; i < names.length; i++) values[i] = GL11.glGetInteger(names[i]);
            boolean pbo = GL.getCapabilities().OpenGL21 || GL.getCapabilities().GL_ARB_pixel_buffer_object;
            int buffer = pbo ? GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING) : 0;
            try {
                GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                if (pbo) GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
                for (int name : names) GL11.glPixelStorei(name, name == GL11.GL_UNPACK_ALIGNMENT ? 4 : 0);
                if (this.glTextureId == -1) TextureUtil.allocateTexture(this.getGlTextureId(), SIZE, SIZE);
                else GlStateManager.bindTexture(this.glTextureId);
                TextureUtil.uploadTextureMipmap(new int[][] {texels}, width, height, x, y, false, false);
            } finally {
                for (int i = 0; i < names.length; i++) GL11.glPixelStorei(names[i], values[i]);
                if (pbo) GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, buffer);
                GlStateManager.bindTexture(cachedTexture >= 0 ? cachedTexture : actualTexture);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, actualTexture);
                GlStateManager.setActiveTexture(cachedUnit);
                GL13.glActiveTexture(actualUnit);
            }
        }
    }
}
