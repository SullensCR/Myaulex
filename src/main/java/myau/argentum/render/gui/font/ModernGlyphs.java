package myau.argentum.render.gui.font;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.function.IntFunction;

/**
 * Modern Minecraft glyphs for Theming's {@code Use modern Minecraft glyphs}.
 *
 * <p>The packaged mapping and atlases are derived from {@code Assets/glyph-database}
 * (Minecraft 26.3 font atlases compiled by the Minecraft Glyph Database generator).
 * Only non-ASCII code points are replaced, so ASCII text keeps the client's bitmap
 * font, widths and formatting behaviour. A code point without a modern glyph returns
 * {@code null}, which leaves the client's normal text fallback in charge. This is a
 * render-only layer: chat text that is sent, copied or logged is untouched.</p>
 */
public final class ModernGlyphs {
    private static final org.apache.logging.log4j.Logger LOGGER = org.apache.logging.log4j.LogManager.getLogger(ModernGlyphs.class);
    private static final String RESOURCE = "/assets/myau/glyphs/modern-glyphs.json";
    private static final int ASCII_LIMIT = 0x80;
    private static final IntFunction<Glyph> NONE = codepoint -> null;

    private static volatile Table table;
    private static boolean loaded;
    private static boolean applied;
    private static volatile int revision = 1;

    private ModernGlyphs() {
    }

    /** Effective policy; it is only meaningful once the client settings exist. */
    public static boolean enabled() {
        return myau.Myau.ready() && myau.Myau.settings().modernGlyphs.getValue();
    }

    /** Changes only when the effective toggle changes; callers drop cached glyph geometry. */
    public static int revision() {
        boolean current = enabled();
        if (current != applied) {
            applied = current;
            revision++;
        }
        return revision;
    }

    /** Provider for {@link FontSet#load(boolean, boolean)}; unmatched code points fall through. */
    public static IntFunction<Glyph> provider() {
        Table current = table();
        return current == null ? NONE : current::glyph;
    }

    private static Table table() {
        synchronized (ModernGlyphs.class) {
            if (!loaded) {
                table = load();
                loaded = true;
            }
            return table;
        }
    }

    private static Table load() {
        try (InputStream stream = ModernGlyphs.class.getResourceAsStream(RESOURCE)) {
            if (stream == null) throw new IllegalStateException("Missing packaged resource " + RESOURCE);
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return parse(JsonParser.parseReader(reader).getAsJsonObject());
            }
        } catch (Exception | LinkageError e) {
            LOGGER.warn("Modern Minecraft glyphs are unavailable; text keeps the normal fallback", e);
            return null;
        }
    }

    private static Table parse(JsonObject root) {
        JsonArray atlasArray = root.getAsJsonArray("atlases");
        if (atlasArray == null) throw new IllegalArgumentException("Modern glyph mapping has no atlases");
        Atlas[] atlases = new Atlas[atlasArray.size()];
        for (int i = 0; i < atlases.length; i++) {
            JsonObject atlas = atlasArray.get(i).getAsJsonObject();
            int width = atlas.get("width").getAsInt();
            int height = atlas.get("height").getAsInt();
            int columns = atlas.get("columns").getAsInt();
            int rows = atlas.get("rows").getAsInt();
            int ascent = atlas.get("ascent").getAsInt();
            int renderHeight = atlas.get("renderHeight").getAsInt();
            String file = atlas.get("file").getAsString();
            if (width <= 0 || height <= 0 || columns <= 0 || rows <= 0 || renderHeight <= 0 || ascent < 0
                    || width % columns != 0 || height % rows != 0
                    || file.isEmpty() || file.contains("/") || file.contains("\\")) {
                throw new IllegalArgumentException("Invalid modern glyph atlas " + atlas.get("name"));
            }
            atlases[i] = new Atlas(new ResourceLocation("myau", "glyphs/" + file),
                    width / columns, height / rows, columns, rows, ascent, renderHeight, width);
        }

        Int2IntOpenHashMap glyphs = new Int2IntOpenHashMap();
        glyphs.defaultReturnValue(-1);
        for (JsonElement element : root.getAsJsonArray("glyphs")) {
            JsonArray row = element.getAsJsonArray();
            int codepoint = row.get(0).getAsInt();
            int atlas = row.get(1).getAsInt();
            int cellRow = row.get(2).getAsInt();
            int cellColumn = row.get(3).getAsInt();
            int advance = row.get(4).getAsInt();
            if (codepoint < ASCII_LIMIT || codepoint > Character.MAX_CODE_POINT || atlas < 0 || atlas >= atlases.length
                    || advance <= 0 || advance > 255) {
                continue;
            }
            Atlas sheet = atlases[atlas];
            if (cellRow < 0 || cellRow >= sheet.rows || cellColumn < 0 || cellColumn >= sheet.columns) continue;
            glyphs.putIfAbsent(codepoint, atlas << 24 | cellRow << 16 | cellColumn << 8 | advance);
        }
        return new Table(atlases, glyphs);
    }

    private record Table(Atlas[] atlases, Int2IntOpenHashMap glyphs) {
        private Glyph glyph(int codepoint) {
            if (codepoint < ASCII_LIMIT) return null;
            int entry = this.glyphs.get(codepoint);
            if (entry == -1) return null;
            Atlas atlas = this.atlases[(entry >>> 24) & 0xFF];
            int cellRow = (entry >>> 16) & 0xFF;
            int cellColumn = (entry >>> 8) & 0xFF;
            int advance = entry & 0xFF;
            return new Glyph(advance, advance - 1.01F, 7 - atlas.ascent, atlas.renderHeight, 1.0F, false,
                    atlas.sheet(), cellColumn * atlas.cellWidth, cellRow * atlas.cellHeight,
                    atlas.cellWidth, atlas.cellHeight);
        }
    }

    /** One modern font atlas; the sheet stays unloaded until a glyph is first baked. */
    private static final class Atlas {
        private final ResourceLocation location;
        private final int cellWidth;
        private final int cellHeight;
        private final int columns;
        private final int rows;
        private final int ascent;
        private final int renderHeight;
        private final int width;
        private Glyph.Sheet sheet;

        private Atlas(ResourceLocation location, int cellWidth, int cellHeight, int columns, int rows,
                int ascent, int renderHeight, int width) {
            this.location = location;
            this.cellWidth = cellWidth;
            this.cellHeight = cellHeight;
            this.columns = columns;
            this.rows = rows;
            this.ascent = ascent;
            this.renderHeight = renderHeight;
            this.width = width;
        }

        private Glyph.Sheet sheet() {
            if (this.sheet == null) {
                this.sheet = new Glyph.Sheet(Minecraft.getMinecraft().getResourceManager(), this.location, this.width);
            }
            return this.sheet;
        }
    }
}
