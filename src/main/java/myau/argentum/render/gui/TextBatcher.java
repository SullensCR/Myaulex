package myau.argentum.render.gui;

import javax.imageio.ImageIO;
import java.io.InputStream;
import myau.argentum.render.entity.NameTagQuadCache;
import myau.argentum.render.entity.NameTagBatch;
import myau.argentum.render.gui.font.FontSet;
import myau.argentum.render.gui.font.Glyph;
import myau.argentum.render.gui.font.ModernGlyphs;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.WorldVertexBufferUploader;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.renderer.vertex.VertexBuffer;
import net.minecraft.client.renderer.vertex.VertexFormat;
import net.minecraft.util.ResourceLocation;
import myau.chat.ChatFormatting;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.IntStream;

public final class TextBatcher {
    private static final org.apache.logging.log4j.Logger LOGGER = org.apache.logging.log4j.LogManager.getLogger(TextBatcher.class);
    private boolean batching = true;

    public void setBatching(boolean batching) { this.batching = batching; }
    private static final int WIDTH_CACHE_SIZE = 2048;
    private static final int GEOMETRY_CACHE_SIZE = 1024;

    private static final char SECTION = '§';
    private static final String FORMATTING = "0123456789abcdefklmnor";

    public static final int OBFUSCATED =    0b00001;
    public static final int BOLD =          0b00010;
    public static final int STRIKETHROUGH = 0b00100;
    public static final int UNDERLINED =    0b01000;
    public static final int ITALIC =        0b10000;
    private static final VertexFormat FORMAT = DefaultVertexFormats.POSITION_TEX_COLOR;
    private static final int ALPHA_SHIFT = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 24 : 0;

    public static final String CHARACTERS = FontSet.CHARACTERS;

    private final WorldRenderer buffer = new WorldRenderer(64 * 1024 / Integer.BYTES);
    private final Map<ResourceLocation, WorldRenderer> elementBuffers = new Object2ObjectLinkedOpenHashMap<>(4);
    private final WorldVertexBufferUploader uploader = new WorldVertexBufferUploader();

    private final float[] widths = new float[256];
    private final FontSet fonts = new FontSet(this.widths);

    private final Object2IntOpenHashMap<WidthKey> widthCache = new Object2IntOpenHashMap<>(256);
    { this.widthCache.defaultReturnValue(-1); }
    private final Object2ObjectLinkedOpenHashMap<GeometryKey, Geometry> geometryCache = new Object2ObjectLinkedOpenHashMap<>(256);
    private final GeometryKey lookupKey = new GeometryKey();
    private boolean unicodeMode;
    private boolean unicodeModeSet;
    private int blendSrcRgb;
    private int blendDstRgb;
    private int blendSrcAlpha;
    private int blendDstAlpha;

    private ResourceLocation texture;
    private boolean drawing;
    private boolean blend;
    private final boolean vanilla = Boolean.getBoolean("argentum.vanillaText");
    private final Random random = new Random();
    private Int2ObjectMap<int[]> asciiObfuscation;
    private Int2ObjectMap<int[]> unicodeObfuscation;
    private boolean obfuscationUnicode;

    private float red = 1.0F;
    private float green = 1.0F;
    private float blue = 1.0F;
    private float alpha = 1.0F;

    private GeometryKey pendingKey;
    private final List<Segment> pendingSegments = new ObjectArrayList<>(4);
    private boolean appendable;
    private float originX;
    private float originY;

    private int elementBatchDepth;
    private NameTagBatch nameTags;
    private Runnable beforeImmediateText;

    private int endStyle;
    private int generation;
    private int endColor;
    private ByteBuffer uploadBuffer;
    private int glyphRevision = ModernGlyphs.revision();

    public void readWidths(ResourceLocation fontLocation, int[] characterWidths) {
        this.readWidths(fontLocation, characterWidths, 0, true);
    }

    public void readWidths(ResourceLocation fontLocation, int[] characterWidths, int alphaThreshold, boolean round) {
        if (characterWidths.length < this.widths.length) throw new IllegalArgumentException("Expected 256 fallback widths");
        this.fonts.setSheet(fontLocation);
        BufferedImage image;
        try (InputStream stream = Minecraft.getMinecraft().getResourceManager().getResource(fontLocation).getInputStream()) {
            image = ImageIO.read(stream);
            if (image == null) throw new IOException("Invalid font image " + fontLocation);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not read font {} for glyph widths", fontLocation, e);
            this.fallbackWidths(characterWidths);
            this.clearCaches();
            return;
        }

        int imageWidth = image.getWidth();
        int imageHeight = image.getHeight();
        if (imageWidth < 16 || imageHeight < 16 || imageWidth % 16 != 0 || imageHeight % 16 != 0) {
            LOGGER.warn("Invalid font grid {} ({}x{})", fontLocation, imageWidth, imageHeight);
            this.fallbackWidths(characterWidths);
            this.clearCaches();
            return;
        }
        try {
            int[] pixels = new int[imageWidth * imageHeight];
            image.getRGB(0, 0, imageWidth, imageHeight, pixels, 0, imageWidth);

            int glyphHeight = imageHeight / 16;
            int glyphWidth = imageWidth / 16;
            float scale = 8.0F / glyphWidth;

            for (int character = 0; character < 256; character++) {
                int column = character % 16;
                int row = character / 16;

                int lastUsed;
                for (lastUsed = glyphWidth - 1; lastUsed >= 0; lastUsed--) {
                    int x = column * glyphWidth + lastUsed;
                    boolean empty = true;
                    for (int y = 0; y < glyphHeight; y++) {
                        if ((pixels[x + (row * glyphHeight + y) * imageWidth] >> 24 & 0xFF) > alphaThreshold) {
                            empty = false;
                            break;
                        }
                    }
                    if (!empty) break;
                }

                float width = (lastUsed + 1) * scale;
                this.widths[character] = (round ? (int) (0.5 + width) : width) + 1.0F;
            }

            // vanilla leaves widths[32]=1 and hardcodes 4 in getWidth(), but callers may override it.
            this.widths[32] = 4.0F;
            for (int i = 0; i < this.widths.length; i++) characterWidths[i] = Math.round(this.widths[i]);
        } catch (RuntimeException e) {
            LOGGER.warn("Could not compute glyph widths for {}", fontLocation, e);
            this.fallbackWidths(characterWidths);
            this.clearCaches();
            return;
        }
        this.clearCaches();
    }

    private void fallbackWidths(int[] widths) {
        for (int i = 0; i < this.widths.length; i++) this.widths[i] = widths[i];
    }

    public float getCharWidth(int index) {
        return this.widths[index];
    }

    public void setCharWidth(int index, float width) {
        this.widths[index] = width;
        this.clearCaches();
    }

    public int generation() {
        return this.generation;
    }

    public void clearCaches() {
        this.generation++;
        this.widthCache.clear();
        this.asciiObfuscation = null;
        this.unicodeObfuscation = null;
        Throwable failure = null;
        failure = cleanup(failure, this.fonts::reset);
        failure = cleanup(failure, this::invalidateGeometry);
        failure = cleanup(failure, this::resetOwnedBuffers);
        if (failure != null) throwFailure(failure);
    }

    /** Drops cached glyph geometry when Theming's modern-glyph policy changes. */
    private void syncGlyphPolicy() {
        int revision = ModernGlyphs.revision();
        if (revision == this.glyphRevision) return;
        this.glyphRevision = revision;
        this.widthCache.clear();
        this.asciiObfuscation = null;
        this.unicodeObfuscation = null;
        this.generation++;
        this.fonts.reset();
        this.invalidateGeometry();
    }

    private void ensureUnicodeMode(boolean unicode) {
        if (this.unicodeModeSet && this.unicodeMode != unicode) {
            this.flushElementBatch(Minecraft.getMinecraft().getTextureManager());
            NameTagBatch names = NameTagBatch.active();
            if (names != null) names.flush();
            this.generation++;
            this.widthCache.clear();
            this.asciiObfuscation = null;
            this.unicodeObfuscation = null;
            Throwable failure = cleanup(null, this.fonts::reset);
            failure = cleanup(failure, this::invalidateGeometry);
            if (failure != null) throwFailure(failure);
        }
        this.unicodeMode = unicode;
        this.unicodeModeSet = true;
    }

    private void resetOwnedBuffers() {
        Throwable failure = null;
        failure = this.resetOwnedBuffer(failure, this.buffer);
        for (WorldRenderer buffer : this.elementBuffers.values()) failure = this.resetOwnedBuffer(failure, buffer);
        this.drawing = false;
        this.pendingKey = null;
        this.pendingSegments.clear();
        this.appendable = false;
        this.nameTags = null;
        this.texture = null;
        this.endStyle = 0;
        this.endColor = -1;
        this.elementBatchDepth = 0;
        this.beforeImmediateText = null;
        if (failure != null) throwFailure(failure);
    }

    private Throwable resetOwnedBuffer(Throwable failure, WorldRenderer buffer) {
        if (buffer.argentum$isBuilding()) failure = cleanup(failure, buffer::finishDrawing);
        if (!buffer.argentum$isBuilding()) failure = cleanup(failure, buffer::reset);
        return failure;
    }

    public FontSet fonts() {
        return this.fonts;
    }

    public float charWidth(int codepoint, boolean unicode) {
        this.syncGlyphPolicy();
        this.ensureUnicodeMode(unicode);
        if (codepoint == SECTION) return -1.0F;
        return this.fonts.glyph(codepoint, unicode).advance;
    }

    public int stringWidth(String text, boolean unicode) {
        if (text == null) return 0;
        text = ChatFormatting.normalize(text);

        this.syncGlyphPolicy();
        this.ensureUnicodeMode(unicode);
        boolean cache = Minecraft.getMinecraft().isCallingFromMinecraftThread();
        WidthKey key = new WidthKey(text, unicode, this.generation);
        int cached = cache ? this.widthCache.getInt(key) : -1;
        if (cached != -1) return cached;

        float total = 0.0F;
        boolean bold = false;
        for (int i = 0; i < text.length(); i++) {
            int formatLength = ChatFormatting.codeLength(text, i);
            int rgb = formatLength > 0 ? ChatFormatting.rgb(text, i) : -1;
            if (rgb >= 0) {
                bold = false;
                i += formatLength - 1;
                continue;
            }
            int codepoint = text.codePointAt(i);
            i += Character.charCount(codepoint) - 1;
            if (codepoint == SECTION && i < text.length() - 1 && !(text.charAt(i + 1) == '#' && formatLength == 0)) {
                int code = FORMATTING.indexOf(Character.toLowerCase(text.charAt(++i)));
                if (code == 17) bold = true;
                else if (code < 16 || code == 21) bold = false;
                continue;
            }
            float width = codepoint == SECTION && i < text.length() - 1 && text.charAt(i + 1) == '#'
                    ? this.fonts.glyph(codepoint, unicode).advance : this.charWidth(codepoint, unicode);
            total += width;
            if (bold && width > 0.0F) total += 1.0F;
        }

        int rounded = Math.round(total);
        if (cache) {
            this.widthCache.put(key, rounded);
            if (this.widthCache.size() > WIDTH_CACHE_SIZE) this.widthCache.clear();
        }
        return rounded;
    }

    public void setColor(float red, float green, float blue, float alpha) {
        this.red = red;
        this.green = green;
        this.blue = blue;
        this.alpha = alpha;
    }

    public boolean shouldFlushBeforeImmediate(String text) {
        return this.shouldFlushBeforeImmediate(text, 0);
    }

    public boolean shouldFlushBeforeImmediate(String text, int style) {
        return this.elementBatchDepth > 0 && this.beforeImmediateText != null
                && text != null && !text.isEmpty()
                && (!this.batching || this.vanilla || !cacheable(text) || (style & OBFUSCATED) != 0);
    }

    public void runBeforeImmediateText() {
        if (this.beforeImmediateText != null) this.beforeImmediateText.run();
    }

    public float begin(String text, boolean shadow, int style, float x, float y, TextureManager textureManager,
            int[] colors, boolean unicode) {
        if (text.isEmpty()) return 0.0F;
        text = ChatFormatting.normalize(text);
        this.syncGlyphPolicy();
        if (this.vanilla) {
            this.flushElementBatch(textureManager);
            NameTagBatch names = NameTagBatch.active();
            if (names != null) names.flush();
            return Float.NaN;
        }
        this.ensureUnicodeMode(unicode);

        boolean batching = this.batching;
        this.pendingKey = null;
        this.pendingSegments.clear();
        this.appendable = false;
        this.nameTags = batching ? NameTagBatch.capturing() : null;
        if (this.nameTags != null && !this.nameTags.canCaptureText()) {
            this.nameTags.flush();
            this.nameTags = null;
        }

        if (!batching || !cacheable(text) || (style & OBFUSCATED) != 0) {
            this.flushElementBatch(textureManager);
            if (!batching) {
                NameTagBatch names = NameTagBatch.active();
                if (names != null) names.flush();
            }
            return this.draw(text, shadow, style, x, y, textureManager, colors, unicode);
        }
        this.appendable = this.elementBatchDepth > 0 || this.nameTags != null;

        GeometryKey key = this.lookupKey.set(text, shadow, style,
                Float.floatToIntBits(this.red), Float.floatToIntBits(this.green), Float.floatToIntBits(this.blue), unicode, this.generation
        );
        Geometry geometry = this.geometryCache.getAndMoveToLast(key);
        if (geometry != null) {
            try {
                int alpha = this.alphaByte();
                for (Segment segment : geometry.segments()) {
                    if (this.appendable) {
                        if (this.nameTags == null) segment.setAlpha(alpha);
                        this.append(segment, x, y);
                    } else {
                        textureManager.bindTexture(segment.texture);
                        this.drawCached(segment, alpha, x, y);
                    }
                }
                GlStateManager.color(geometry.red(), geometry.green(), geometry.blue(), this.alpha);
                this.setColor(geometry.red(), geometry.green(), geometry.blue(), this.alpha);
                this.endStyle = geometry.style();
                this.endColor = geometry.color();
                return geometry.advance();
            } finally {
                this.appendable = false;
                this.nameTags = null;
            }
        }

        this.pendingKey = new GeometryKey(key);
        this.originX = x;
        this.originY = y;
        return this.draw(text, shadow, style, x, y, textureManager, colors, unicode);
    }

    private float draw(String text, boolean shadow, int style, float x, float y, TextureManager textureManager,
            int[] colors, boolean unicode) {
        try {
            float advance = this.layout(text, shadow, style, x, y, textureManager, colors, unicode);
            this.end(x + advance, this.endStyle, this.endColor);
            return advance;
        } catch (RuntimeException | Error failure) {
            this.resetOwnedBuffer(failure, this.buffer);
            this.drawing = false;
            this.pendingKey = null;
            this.pendingSegments.clear();
            this.appendable = false;
            this.nameTags = null;
            throw failure;
        } finally {
            GlStateManager.color(this.red, this.green, this.blue, this.alpha);
        }
    }

    private float layout(String text, boolean shadow, int style, float x, float y, TextureManager textureManager,
            int[] colors, boolean unicode) {
        float red = this.red;
        float green = this.green;
        float blue = this.blue;
        float pen = x;
        this.endColor = -1;

        for (int i = 0; i < text.length(); i++) {
            int formatLength = ChatFormatting.codeLength(text, i);
            int rgb = formatLength > 0 ? ChatFormatting.rgb(text, i) : -1;
            if (rgb >= 0) {
                style = 0;
                int color = shadow ? (rgb & 0xFCFCFC) >> 2 : rgb;
                this.endColor = color;
                this.setColor((color >> 16 & 0xFF) / 255.0F, (color >> 8 & 0xFF) / 255.0F,
                        (color & 0xFF) / 255.0F, this.alpha);
                i += formatLength - 1;
                continue;
            }
            char character = text.charAt(i);
            if (character == SECTION && i + 1 < text.length() && !(text.charAt(i + 1) == '#' && formatLength == 0)) {
                int code = FORMATTING.indexOf(Character.toLowerCase(text.charAt(++i)));
                if (code < 16) {
                    style = 0;
                    int color = colors[(code < 0 ? 15 : code) + (shadow ? 16 : 0)];
                    this.endColor = color;
                    this.setColor((color >> 16 & 0xFF) / 255.0F, (color >> 8 & 0xFF) / 255.0F, (color & 0xFF) / 255.0F, this.alpha);
                } else if (code == 21) {
                    style = 0;
                    this.setColor(red, green, blue, this.alpha);
                } else {
                    style |= 1 << (code - 16);
                }
                continue;
            }

            int codepoint = text.codePointAt(i);
            i += Character.charCount(codepoint) - 1;
            if ((style & OBFUSCATED) != 0) codepoint = this.obfuscate(codepoint, unicode);
            Glyph glyph = this.fonts.glyph(codepoint, unicode);
            float advance = glyph.advance;
            if (glyph.visible()) {
                boolean half = unicode || glyph.unicodePage;
                float shift = unicode ? 0.5F : 1.0F;
                float pull = shadow && half ? shift : 0.0F;
                boolean italic = (style & ITALIC) != 0;
                this.glyph(glyph, pen - pull, y - pull, italic, textureManager);
                if ((style & BOLD) != 0) this.glyph(glyph, pen + shift - pull, y - pull, italic, textureManager);
            }
            if ((style & BOLD) != 0) advance++;
            if ((style & STRIKETHROUGH) != 0) this.decoration(pen, y + 4.0F, pen + advance, y + 3.0F, textureManager, unicode);
            if ((style & UNDERLINED) != 0) this.decoration(pen - 1.0F, y + 9.0F, pen + advance, y + 8.0F, textureManager, unicode);
            pen += (int) advance;
        }

        this.endStyle = style;
        return pen - x;
    }

    private int obfuscate(int codepoint, boolean unicode) {
        if (codepoint >= Character.MIN_SUPPLEMENTARY_CODE_POINT) return codepoint;

        if (this.obfuscationUnicode != unicode) {
            this.asciiObfuscation = null;
            this.unicodeObfuscation = null;
            this.obfuscationUnicode = unicode;
        }
        Int2ObjectMap<int[]> buckets;
        if (CHARACTERS.indexOf(codepoint) != -1) {
            if (this.asciiObfuscation == null) this.asciiObfuscation = this.byWidth(CHARACTERS.chars(), unicode);
            buckets = this.asciiObfuscation;
        } else {
            if (this.unicodeObfuscation == null) {
                this.unicodeObfuscation = this.byWidth(IntStream.range(0, Character.MIN_SUPPLEMENTARY_CODE_POINT)
                        .filter(candidate -> this.fonts.glyph(candidate, unicode).visible()), unicode);
            }
            buckets = this.unicodeObfuscation;
        }
        int[] candidates = buckets.get(Math.round(this.charWidth(codepoint, unicode)));
        return candidates == null ? codepoint : candidates[this.random.nextInt(candidates.length)];
    }

    private Int2ObjectMap<int[]> byWidth(IntStream codepoints, boolean unicode) {
        Int2ObjectMap<IntArrayList> lists = new Int2ObjectOpenHashMap<>();
        codepoints.forEach(codepoint -> lists.computeIfAbsent(Math.round(this.charWidth(codepoint, unicode)), ignored -> new IntArrayList()).add(codepoint));
        Int2ObjectMap<int[]> buckets = new Int2ObjectOpenHashMap<>();
        lists.forEach((width, candidates) -> buckets.put((int) width, candidates.toIntArray()));
        return buckets;
    }

    private void glyph(Glyph glyph, float x, float y, boolean italic, TextureManager textureManager) {
        ResourceLocation page = this.fonts.bake(glyph);
        if (page == null) return;

        this.useTexture(textureManager, page);
        float top = y + glyph.top;
        float bottom = top + glyph.height - 0.01F;
        float right = x + glyph.width;
        float topSlant = italic ? 1.0F - 0.25F * glyph.top : 0.0F;
        float bottomSlant = italic ? 1.0F - 0.25F * (glyph.top + glyph.height) : 0.0F;
        this.quad(
                x + topSlant, top, glyph.u0, glyph.v0,
                x + bottomSlant, bottom, glyph.u0, glyph.v1,
                right + topSlant, top, glyph.u1, glyph.v0,
                right + bottomSlant, bottom, glyph.u1, glyph.v1
        );
    }

    private void decoration(float x0, float y0, float x1, float y1, TextureManager textureManager, boolean unicode) {
        this.useTexture(textureManager, this.fonts.whitePage(this.drawing ? this.texture : null, unicode));
        float white = FontSet.whiteUv();
        this.vertex(x0, y0, white, white);
        this.vertex(x1, y0, white, white);
        this.vertex(x1, y1, white, white);
        this.vertex(x0, y1, white, white);
    }

    public int endStyle() {
        return this.endStyle;
    }

    public int endColor() {
        return this.endColor;
    }

    public void end(float x, int style, int color) {
        this.flush();
        if (!this.pendingSegments.isEmpty()) {
            this.geometryCache.put(this.pendingKey, new Geometry(this.pendingSegments.toArray(new Segment[0]),
                    x - this.originX, style, this.red, this.green, this.blue,
                    hasColorCode(this.pendingKey.text) ? color : -1));
            if (this.geometryCache.size() > GEOMETRY_CACHE_SIZE) {
                delete(this.geometryCache.removeFirst());
            }
        }
        this.pendingKey = null;
        this.pendingSegments.clear();
        this.appendable = false;
        this.nameTags = null;
    }

    public void beginElementBatch(Runnable beforeImmediateText) {
        if (this.elementBatchDepth++ == 0) this.beforeImmediateText = beforeImmediateText;
    }

    public void endElementBatch(TextureManager textureManager) {
        if (this.elementBatchDepth == 0) throw new IllegalStateException("Text batch not active");
        if (--this.elementBatchDepth == 0) {
            try {
                this.flushElementBatch(textureManager);
            } finally {
                this.beforeImmediateText = null;
            }
        }
    }

    public void invalidateGeometry() {
        Throwable failure = null;
        for (Geometry geometry : this.geometryCache.values()) {
            failure = cleanup(failure, () -> delete(geometry));
        }
        this.geometryCache.clear();
        if (failure != null) throwFailure(failure);
    }

    private static void delete(Geometry geometry) {
        Throwable failure = null;
        for (Segment segment : geometry.segments()) {
            if (segment.buffer != null) failure = cleanup(failure, segment.buffer::deleteGlBuffers);
        }
        if (failure != null) throwFailure(failure);
    }

    public void setBlend(boolean blend) {
        this.blend = blend;
    }

    public boolean isBlending() {
        return this.blend;
    }

    private boolean pushBlend() {
        if (!this.blend || GlStateManager.isBlendEnabled()) return false;
        this.blendSrcRgb = GlStateManager.getBlendSrcRgb();
        this.blendDstRgb = GlStateManager.getBlendDstRgb();
        this.blendSrcAlpha = GlStateManager.getBlendSrcAlpha();
        this.blendDstAlpha = GlStateManager.getBlendDstAlpha();
        GlStateManager.enableBlend();
        try {
            GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        } catch (RuntimeException | Error failure) {
            Throwable cleanup = cleanup(failure, GlStateManager::disableBlend);
            cleanup = cleanup(cleanup, () -> GlStateManager.tryBlendFuncSeparate(
                    this.blendSrcRgb, this.blendDstRgb, this.blendSrcAlpha, this.blendDstAlpha));
            throwFailure(cleanup);
        }
        return true;
    }

    private void popBlend(boolean pushed) {
        if (pushed) {
            Throwable failure = cleanup(null, GlStateManager::disableBlend);
            failure = cleanup(failure, () -> GlStateManager.tryBlendFuncSeparate(
                    this.blendSrcRgb, this.blendDstRgb, this.blendSrcAlpha, this.blendDstAlpha));
            if (failure != null) throwFailure(failure);
        }
    }

    private void upload(WorldRenderer buffer) {
        boolean pushed = false;
        boolean bindingsSaved = false;
        boolean client = false;
        int vao = 0;
        int arrayBuffer = 0;
        Throwable failure = null;
        try {
            pushed = this.pushBlend();
            vao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
            arrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
            bindingsSaved = true;
            GL30.glBindVertexArray(0);
            GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT);
            client = true;
            prepareClientArrays();
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
            this.uploader.draw(buffer);
        } catch (RuntimeException | Error e) {
            failure = e;
        } finally {
            if (client) failure = cleanup(failure, GL11::glPopClientAttrib);
            if (bindingsSaved) {
                int savedBuffer = arrayBuffer;
                int savedVao = vao;
                failure = cleanup(failure, () -> GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, savedBuffer));
                failure = cleanup(failure, () -> GL30.glBindVertexArray(savedVao));
            }
            if (pushed) failure = cleanup(failure, () -> this.popBlend(true));
        }
        if (failure != null) throwFailure(failure);
    }

    private void flush() {
        if (!this.drawing) return;
        Throwable failure = null;
        try {
            this.buffer.finishDrawing();
            if (this.pendingKey == null && this.nameTags != null) {
                this.nameTags.text(this.texture, this.buffer.getByteBuffer().asIntBuffer(), this.alphaByte());
            } else if (this.pendingKey == null) {
                this.upload(this.buffer);
            } else {
                IntBuffer source = this.buffer.getByteBuffer().asIntBuffer();
                int[] vertices = new int[source.remaining()];
                source.get(vertices);
                Segment segment = new Segment(this.texture, vertices, this.alphaByte());
                this.pendingSegments.add(segment);
                if (this.appendable) {
                    this.append(segment, this.originX, this.originY);
                } else {
                    int mode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
                    GL11.glMatrixMode(GL11.GL_MODELVIEW);
                    GlStateManager.pushMatrix();
                    try {
                        GlStateManager.translate(this.originX, this.originY, 0.0F);
                        this.upload(this.buffer);
                    } finally {
                        GlStateManager.popMatrix();
                        GL11.glMatrixMode(mode);
                    }
                }
            }
        } catch (RuntimeException | Error e) {
            failure = e;
        } finally {
            this.drawing = false;
            failure = this.resetOwnedBuffer(failure, this.buffer);
        }
        if (failure != null) throwFailure(failure);
    }

    private void useTexture(TextureManager textureManager, ResourceLocation texture) {
        if (this.drawing && (texture == this.texture || texture.equals(this.texture))) return;

        this.flush();
        textureManager.bindTexture(texture);
        this.texture = texture;
        this.buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_COLOR);
        this.drawing = true;
    }

    private void quad(float x0, float y0, float u0, float v0,
            float x1, float y1, float u1, float v1,
            float x2, float y2, float u2, float v2,
            float x3, float y3, float u3, float v3) {
        this.vertex(x0, y0, u0, v0);
        this.vertex(x1, y1, u1, v1);
        this.vertex(x3, y3, u3, v3);
        this.vertex(x2, y2, u2, v2);
    }

    private void vertex(float x, float y, float u, float v) {
        if (this.pendingKey != null) {
            x -= this.originX;
            y -= this.originY;
        }
        this.buffer.pos(x, y, 0.0D).tex(u, v)
                .color(this.red, this.green, this.blue, this.alpha)
                .endVertex();
    }

    private static boolean hasColorCode(String text) {
        for (int i = 0; i + 1 < text.length(); i++) {
            if (text.charAt(i) != SECTION) continue;
            int length = ChatFormatting.codeLength(text, i);
            if (length == 0) {
                if (text.charAt(i + 1) != '#') return true;
            } else {
                int rgb = ChatFormatting.rgb(text, i);
                char code = Character.toLowerCase(text.charAt(i + 1));
                if (rgb >= 0 || code >= '0' && code <= '9' || code >= 'a' && code <= 'f') return true;
                i += length - 1;
            }
        }
        return false;
    }

    private static boolean cacheable(String text) {
        if (text.isEmpty() || hasInvalidRgbLiteral(text)) return false;

        for (int i = 0; i < text.length(); i++) {
            int length = ChatFormatting.codeLength(text, i);
            if (length > 2) {
                i += length - 1;
            } else if (length == 2) {
                if (Character.toLowerCase(text.charAt(i + 1)) == 'k') return false;
                i++;
            } else if (text.charAt(i) == SECTION && i + 1 < text.length()) {
                char formatting = Character.toLowerCase(text.charAt(++i));
                // obfuscated text changes every frame
                if (formatting == 'k') return false;
            }
        }
        return true;
    }

    private static boolean hasInvalidRgbLiteral(String text) {
        for (int i = 0; i + 1 < text.length(); i++)
            if (text.charAt(i) == SECTION && text.charAt(i + 1) == '#' && ChatFormatting.codeLength(text, i) == 0) return true;
        return false;
    }

    private int alphaByte() {
        return (int) (this.alpha * 255.0F);
    }

    private void drawCached(Segment segment, int alpha, float x, float y) {
        if (segment.buffer != null && segment.bufferAlpha == alpha) {
            this.draw(segment.buffer, segment.format, x, y);
            return;
        }

        segment.setAlpha(alpha);
        if (segment.lastAlpha == alpha) {
            if (segment.buffer == null) segment.buffer = new VertexBuffer(segment.format);
            this.bufferData(segment.buffer, this.uploadBuffer(segment.vertices));
            segment.bufferAlpha = alpha;
            this.draw(segment.buffer, segment.format, x, y);
            return;
        }

        segment.lastAlpha = alpha;
        this.buffer.begin(GL11.GL_QUADS, segment.format);
        Throwable failure = null;
        try {
            this.buffer.argentum$appendTranslated(segment.vertices, x, y);
            this.buffer.finishDrawing();
            this.upload(this.buffer);
        } catch (RuntimeException | Error e) {
            failure = e;
        } finally {
            failure = this.resetOwnedBuffer(failure, this.buffer);
        }
        if (failure != null) throwFailure(failure);
    }

    private ByteBuffer uploadBuffer(int[] vertices) {
        int bytes = vertices.length * Integer.BYTES;
        if (this.uploadBuffer == null || this.uploadBuffer.capacity() < bytes) {
            this.uploadBuffer = BufferUtils.createByteBuffer(Math.max(bytes, 16 * 1024));
        }
        this.uploadBuffer.clear();
        this.uploadBuffer.asIntBuffer().put(vertices);
        this.uploadBuffer.limit(bytes);
        return this.uploadBuffer;
    }

    private void bufferData(VertexBuffer buffer, ByteBuffer data) {
        int previous = GL15.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        Throwable failure = null;
        try {
            buffer.bufferData(data);
        } catch (RuntimeException | Error e) {
            failure = e;
        } finally {
            failure = cleanup(failure, () -> GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, previous));
        }
        if (failure != null) throwFailure(failure);
    }

    private void draw(VertexBuffer buffer, VertexFormat format, float x, float y) {
        boolean pushed = false;
        boolean matrix = false;
        boolean client = false;
        int vao = 0;
        int arrayBuffer = 0;
        int mode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        boolean bindingsSaved = false;
        Throwable failure = null;
        try {
            pushed = this.pushBlend();
            vao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
            arrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
            bindingsSaved = true;
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GlStateManager.pushMatrix();
            matrix = true;
            GlStateManager.translate(x, y, 0.0F);
            GL30.glBindVertexArray(0);
            GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT);
            client = true;
            prepareClientArrays();
            buffer.bindBuffer();
            GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);
            GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
            GL11.glEnableClientState(GL11.GL_COLOR_ARRAY);
            int stride = format.getNextOffset();
            GL11.glVertexPointer(3, GL11.GL_FLOAT, stride, format.getOffset(0));
            GL11.glTexCoordPointer(2, GL11.GL_FLOAT, stride, format.getUvOffsetById(0));
            GL11.glColorPointer(4, GL11.GL_UNSIGNED_BYTE, stride, format.getColorOffset());
            buffer.drawArrays(GL11.GL_QUADS);
        } catch (RuntimeException | Error e) {
            failure = e;
        } finally {
            if (client) failure = cleanup(failure, GL11::glPopClientAttrib);
            if (bindingsSaved) {
                int savedBuffer = arrayBuffer;
                int savedVao = vao;
                failure = cleanup(failure, () -> GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, savedBuffer));
                failure = cleanup(failure, () -> GL30.glBindVertexArray(savedVao));
            }
            if (matrix) failure = cleanup(failure, GlStateManager::popMatrix);
            failure = cleanup(failure, () -> GL11.glMatrixMode(mode));
            if (pushed) failure = cleanup(failure, () -> this.popBlend(true));
        }
        if (failure != null) throwFailure(failure);
    }

    private static void prepareClientArrays() {
        GL11.glDisableClientState(GL11.GL_NORMAL_ARRAY);
        GL11.glDisableClientState(GL11.GL_INDEX_ARRAY);
        GL11.glDisableClientState(GL11.GL_EDGE_FLAG_ARRAY);
        int units = GL11.glGetInteger(GL13.GL_MAX_TEXTURE_UNITS);
        for (int unit = 0; unit < units; unit++) {
            GL13.glClientActiveTexture(GL13.GL_TEXTURE0 + unit);
            GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        }
        GL13.glClientActiveTexture(GL13.GL_TEXTURE0);
    }

    private void append(Segment segment, float x, float y) {
        ResourceLocation texture = segment.texture;
        int[] vertices = segment.vertices;
        if (this.nameTags != null) {
            this.nameTags.text(texture, vertices, vertices.length, x, y, this.alphaByte(), segment.quads);
            return;
        }
        WorldRenderer buffer = this.elementBuffers.get(texture);
        if (buffer == null) {
            buffer = new WorldRenderer(256 * 1024 / Integer.BYTES);
            this.elementBuffers.put(texture, buffer);
        }
        if (buffer.getVertexCount() == 0) {
            buffer.begin(GL11.GL_QUADS, FORMAT);
        }
        buffer.argentum$appendTranslated(vertices, x, y);
    }

    private void flushElementBatch(TextureManager textureManager) {
        Throwable failure = null;
        for (Map.Entry<ResourceLocation, WorldRenderer> entry : this.elementBuffers.entrySet()) {
            WorldRenderer buffer = entry.getValue();
            if (buffer.getVertexCount() == 0) continue;
            try {
                buffer.finishDrawing();
                textureManager.bindTexture(entry.getKey());
                this.upload(buffer);
            } catch (RuntimeException | Error e) {
                failure = appendFailure(failure, e);
            } finally {
                failure = this.resetOwnedBuffer(failure, buffer);
            }
        }
        if (failure != null) throwFailure(failure);
    }

    private static final class GeometryKey {
        private String text;
        private boolean shadow;
        private boolean unicode;
        private int style;
        private int red;
        private int green;
        private int blue;
        private int generation;

        private GeometryKey() {
        }

        private GeometryKey(GeometryKey key) {
            this.set(key.text, key.shadow, key.style, key.red, key.green, key.blue, key.unicode, key.generation);
        }

        private GeometryKey set(String text, boolean shadow, int style, int red, int green, int blue, boolean unicode, int generation) {
            this.text = text;
            this.shadow = shadow;
            this.unicode = unicode;
            this.style = style;
            this.red = red;
            this.green = green;
            this.blue = blue;
            this.generation = generation;
            return this;
        }

        @Override
        public boolean equals(Object object) {
            if (this == object) return true;
            if (!(object instanceof GeometryKey key)) return false;
            return this.shadow == key.shadow
                    && this.unicode == key.unicode
                    && this.style == key.style
                    && this.red == key.red
                    && this.green == key.green
                    && this.blue == key.blue
                    && this.generation == key.generation
                    && this.text.equals(key.text);
        }

        @Override
        public int hashCode() {
            int hash = this.text.hashCode();
            hash = 31 * hash + Boolean.hashCode(this.shadow);
            hash = 31 * hash + Boolean.hashCode(this.unicode);
            hash = 31 * hash + this.style;
            hash = 31 * hash + this.red;
            hash = 31 * hash + this.green;
            hash = 31 * hash + this.blue;
            return 31 * hash + this.generation;
        }
    }

    private record WidthKey(String text, boolean unicode, int generation) {}

    private static final class Segment {
        private final ResourceLocation texture;
        private final VertexFormat format;
        private final int[] vertices;
        private final NameTagQuadCache quads = new NameTagQuadCache();
        private int verticesAlpha;
        private int lastAlpha;
        private VertexBuffer buffer;
        private int bufferAlpha;

        private Segment(ResourceLocation texture, int[] vertices, int alpha) {
            this.texture = texture;
            this.format = FORMAT;
            this.vertices = vertices;
            this.verticesAlpha = alpha;
            this.lastAlpha = alpha;
        }

        private void setAlpha(int alpha) {
            if (alpha == this.verticesAlpha) return;
            int stride = this.format.getIntegerSize();
            for (int i = this.format.getColorOffset() / Integer.BYTES; i < this.vertices.length; i += stride) {
                this.vertices[i] = this.vertices[i] & ~(0xFF << ALPHA_SHIFT) | alpha << ALPHA_SHIFT;
            }
            this.verticesAlpha = alpha;
        }
    }

    private record Geometry(Segment[] segments, float advance, int style, float red, float green, float blue, int color) {}

    private static Throwable cleanup(Throwable failure, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException | Error e) {
            if (failure == null) return e;
            if (failure != e) failure.addSuppressed(e);
        }
        return failure;
    }

    private static Throwable appendFailure(Throwable failure, Throwable next) {
        if (failure == null) return next;
        if (failure != next) failure.addSuppressed(next);
        return failure;
    }

    private static void throwFailure(Throwable failure) {
        if (failure instanceof Error) throw (Error) failure;
        throw (RuntimeException) failure;
    }
}
