package myau.argentum.render.blockentity;

import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;

import java.io.IOException;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** Bounded cache of rectangular pixel regions inside a borrowed block atlas. */
public final class SlotSheet {
    private static final long IDLE_BEFORE_REUSE = TimeUnit.SECONDS.toNanos(2);
    private static final int[] UNPACK_STATES = {GL11.GL_UNPACK_ALIGNMENT, GL11.GL_UNPACK_ROW_LENGTH,
            GL11.GL_UNPACK_SKIP_ROWS, GL11.GL_UNPACK_SKIP_PIXELS, GL11.GL_UNPACK_SWAP_BYTES,
            GL11.GL_UNPACK_LSB_FIRST};

    private final int glId, x, y, columns, rows, slotWidth, slotHeight, textureHeight, mipLevels;
    private final float atlasWidth, atlasHeight;
    private final PixelSource source;
    private final Entry[] slots;
    private final Map<ResourceLocation, Entry> entries = new ConcurrentHashMap<>();
    private final Set<ResourceLocation> rejected = ConcurrentHashMap.newKeySet();

    private SlotSheet(TextureMap atlas, EntityTextureSprite sheet, int mipLevels, int slotWidth,
                      int slotHeight, int textureHeight, PixelSource source) {
        this.x = sheet.getOriginX();
        this.y = sheet.getOriginY();
        int sheetWidth = sheet.getIconWidth(), sheetHeight = sheet.getIconHeight();
        this.atlasWidth = BakedTextureRegion.atlasSize(sheetWidth, sheet.getMinU(), sheet.getMaxU());
        this.atlasHeight = BakedTextureRegion.atlasSize(sheetHeight, sheet.getMinV(), sheet.getMaxV());
        if (this.x < 0 || this.y < 0 || (long)this.x + sheetWidth > (long)this.atlasWidth
                || (long)this.y + sheetHeight > (long)this.atlasHeight
                || slotWidth <= 0 || slotHeight <= 0 || textureHeight <= 0
                || sheetWidth % slotWidth != 0 || sheetHeight % slotHeight != 0
                || textureHeight > sheetHeight || mipLevels < 0
                || !powerOfTwo(slotWidth) || !powerOfTwo(slotHeight)
                || mipLevels > maxMipLevels(slotWidth, slotHeight)
                || (this.x & (1 << mipLevels) - 1) != 0 || (this.y & (1 << mipLevels) - 1) != 0) {
            throw new IllegalArgumentException("Invalid block-entity slot-sheet geometry");
        }
        this.columns = sheetWidth / slotWidth;
        this.rows = sheetHeight / slotHeight;
        if (columns <= 0 || rows <= 0) throw new IllegalArgumentException("Slot sheet has no slots");
        this.glId = atlas.getGlTextureId();
        if (this.glId <= 0) throw new IllegalArgumentException("Slot sheet atlas has no texture id");
        this.slotWidth = slotWidth;
        this.slotHeight = slotHeight;
        this.textureHeight = textureHeight;
        this.mipLevels = mipLevels;
        this.source = Objects.requireNonNull(source, "source");
        this.slots = new Entry[Math.multiplyExact(columns, rows)];
    }

    public static SlotSheet of(TextureMap atlas, String name, int mipLevels, int slotWidth,
                               int slotHeight, int textureHeight, PixelSource source) {
        TextureAtlasSprite sprite = atlas.getAtlasSprite(name);
        return sprite instanceof EntityTextureSprite entity
                ? new SlotSheet(atlas, entity, mipLevels, slotWidth, slotHeight, textureHeight, source) : null;
    }

    public Entry entry(ResourceLocation key) {
        Entry entry = this.entries.get(Objects.requireNonNull(key, "key"));
        return entry != null && entry.use() ? entry : null;
    }

    /** Decode and upload on the client render thread; readers may use the returned entry concurrently. */
    public synchronized Entry upload(ResourceLocation key) {
        Objects.requireNonNull(key, "key");
        Entry entry = this.entry(key);
        if (entry != null || this.rejected.contains(key)) return entry;
        int slot = this.freeSlot();
        if (slot < 0) return null;
        Entry previous = this.slots[slot];
        boolean committed = false;
        try {
            int[] pixels = this.readPixels(key);
            if (!validPixels(pixels)) return null;

            int slotX = this.x + slot % this.columns * this.slotWidth;
            int slotY = this.y + slot / this.columns * this.slotHeight;
            this.write(slotX, slotY, pixels);

            BakedTextureRegion region = new BakedTextureRegion(slotX / this.atlasWidth, slotY / this.atlasHeight,
                    this.slotWidth / this.atlasWidth, this.textureHeight / this.atlasHeight,
                    pixels, this.slotWidth, this.textureHeight);
            entry = new Entry(key, region, slotX, slotY);
            if (previous != null) {
                synchronized (previous) {
                    previous.evicted = true;
                    previous.reserved = false;
                }
                this.entries.remove(previous.key, previous);
            }
            this.slots[slot] = entry;
            this.entries.put(key, entry);
            committed = true;
            return entry;
        } finally {
            if (!committed && previous != null) {
                synchronized (previous) { previous.reserved = false; }
            }
        }
    }

    public synchronized void refresh(ResourceLocation key) {
        Entry entry = this.entries.get(Objects.requireNonNull(key, "key"));
        if (entry == null || entry.evicted) return;
        int[] pixels = this.readPixels(key);
        if (!validPixels(pixels)) return;
        this.write(entry.slotX, entry.slotY, pixels);
    }

    private int[] readPixels(ResourceLocation key) {
        try {
            return this.source.pixels(key);
        } catch (IOException exception) {
            this.rejected.add(key);
            return null;
        }
    }

    private boolean validPixels(int[] pixels) {
        return pixels != null && pixels.length == (long)this.slotWidth * this.slotHeight;
    }

    private void write(int slotX, int slotY, int[] pixels) {
        int[][] levels = new int[this.mipLevels + 1][];
        levels[0] = pixels;
        int actualUnit = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int cachedUnit = GlStateManager.getActiveTextureUnit();
        GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        int actualTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int cachedTexture = GlStateManager.getBoundTexture(GL13.GL_TEXTURE0);
        int[] unpack = new int[UNPACK_STATES.length];
        for (int i = 0; i < UNPACK_STATES.length; i++) unpack[i] = GL11.glGetInteger(UNPACK_STATES[i]);
        boolean pbo = GL.getCapabilities().OpenGL21 || GL.getCapabilities().GL_ARB_pixel_buffer_object;
        int unpackBuffer = pbo ? GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING) : 0;
        try {
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            if (pbo) GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            for (int i = 0; i < UNPACK_STATES.length; i++) {
                GL11.glPixelStorei(UNPACK_STATES[i], i == 0 ? 4 : 0);
            }
            int[][] mipmap = TextureUtil.generateMipmapData(this.mipLevels, this.slotWidth, levels);
            GlStateManager.bindTexture(this.glId);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, this.glId);
            TextureUtil.uploadTextureMipmap(mipmap, this.slotWidth, this.slotHeight,
                    slotX, slotY, false, false);
        } finally {
            for (int i = 0; i < UNPACK_STATES.length; i++) GL11.glPixelStorei(UNPACK_STATES[i], unpack[i]);
            if (pbo) GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
            GlStateManager.bindTexture(cachedTexture >= 0 ? cachedTexture : actualTexture);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, actualTexture);
            GlStateManager.setActiveTexture(cachedUnit);
            GL13.glActiveTexture(actualUnit);
        }
    }

    private int freeSlot() {
        long now = System.nanoTime();
        int oldest = -1;
        for (int slot = 0; slot < this.slots.length; slot++) {
            Entry entry = this.slots[slot];
            if (entry == null) return slot;
            synchronized (entry) {
                if (!entry.reserved && entry.references == 0 && now - entry.lastUsed > IDLE_BEFORE_REUSE
                        && (oldest < 0 || entry.lastUsed < this.slots[oldest].lastUsed)) oldest = slot;
            }
        }
        if (oldest >= 0) {
            Entry entry = this.slots[oldest];
            synchronized (entry) {
                if (entry.reserved || entry.references != 0 || now - entry.lastUsed <= IDLE_BEFORE_REUSE) return -1;
                entry.reserved = true;
            }
        }
        return oldest;
    }

    public synchronized void clear() {
        for (Entry entry : this.slots) if (entry != null) entry.evicted = true;
        Arrays.fill(this.slots, null);
        this.entries.clear();
        this.rejected.clear();
    }

    private static boolean powerOfTwo(int value) { return value > 0 && (value & value - 1) == 0; }

    private static int maxMipLevels(int width, int height) {
        int levels = 0;
        for (int size = Math.min(width, height); size > 1; size >>= 1) levels++;
        return levels;
    }

    @FunctionalInterface
    public interface PixelSource {
        int[] pixels(ResourceLocation key) throws IOException;
    }

    public static final class Entry {
        private final ResourceLocation key;
        private final BakedTextureRegion region;
        private final int slotX, slotY;
        private volatile long lastUsed = System.nanoTime();
        private volatile boolean evicted;
        private boolean reserved;
        private volatile int references;

        private Entry(ResourceLocation key, BakedTextureRegion region, int slotX, int slotY) {
            this.key = key;
            this.region = region;
            this.slotX = slotX;
            this.slotY = slotY;
        }

        public BakedTextureRegion region() { return this.region; }

        public synchronized boolean use() {
            this.lastUsed = System.nanoTime();
            return !this.evicted && !this.reserved;
        }

        public synchronized boolean acquire() {
            if (this.evicted || this.reserved) return false;
            this.references++;
            return true;
        }

        public synchronized void release() {
            if (this.references > 0 && --this.references == 0 && !this.evicted) this.lastUsed = System.nanoTime();
        }
    }
}
