package myau.argentum.render.gui.font;


import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Minecraft;
import javax.imageio.ImageIO;
import net.minecraft.client.resources.IResource;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;

import org.apache.commons.io.IOUtils;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntFunction;

public final class FontSet {
    private static final org.apache.logging.log4j.Logger LOGGER = org.apache.logging.log4j.LogManager.getLogger(FontSet.class);
    public static final String CHARACTERS = "ÀÁÂÈÊËÍÓÔÕÚßãõğİıŒœŞşŴŵžȇ\u0000\u0000\u0000\u0000\u0000\u0000\u0000 !\"#$%&'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_`abcdefghijklmnopqrstuvwxyz{|}~\u0000ÇüéâäàåçêëèïîìÄÅÉæÆôöòûùÿÖÜø£Ø×ƒáíóúñÑªº¿®¬½¼¡«»░▒▓│┤╡╢╖╕╣║╗╝╜╛┐└┴┬├─┼╞╟╚╔╩╦╠═╬╧╨╤╥╙╘╒╓╫╪┘┌█▄▌▐▀αβΓπΣσμτΦΘΩδ∞∅∈∩≡±≥≤⌠⌡÷≈°∙·√ⁿ²■\u0000";
    private static final ResourceLocation DEFINITION = new ResourceLocation("font/default.json");
    private static final ResourceLocation ASCII = new ResourceLocation("textures/font/ascii.png");
    private static final ResourceLocation GLYPH_SIZES = new ResourceLocation("font/glyph_sizes.bin");
    private static final String UNICODE_PAGES = "minecraft:font/unicode_page_%s.png";
    private static final String SPACES = " \u00a0\u202f\u2007";

    private final float[] widths;
    private final Glyph[][] blocks = new Glyph[0x1100][];
    private ResourceLocation sheet;
    private GlyphAtlas atlas;
    private List<IntFunction<Glyph>> providers;
    private boolean unicode;
    private boolean modern;

    public FontSet(float[] widths) {
        this.widths = widths;
    }

    public void setSheet(ResourceLocation sheet) {
        Objects.requireNonNull(sheet, "sheet");
        if (!sheet.equals(this.sheet)) {
            this.sheet = sheet;
            this.reset();
        }
    }

    public Glyph glyph(int codepoint, boolean unicode) {
        if (codepoint < 0 || codepoint > Character.MAX_CODE_POINT) return Glyph.EMPTY;
        this.ensureLoaded(unicode);

        Glyph[] block = this.blocks[codepoint >> 8];
        if (block == null) block = this.blocks[codepoint >> 8] = new Glyph[256];
        Glyph glyph = block[codepoint & 0xFF];
        if (glyph == null) glyph = block[codepoint & 0xFF] = this.resolve(codepoint);
        return glyph;
    }

    public ResourceLocation bake(Glyph glyph) {
        if (glyph.page == null) this.atlas.bake(glyph);
        return glyph.page;
    }

    public ResourceLocation whitePage(ResourceLocation current, boolean unicode) {
        this.ensureLoaded(unicode);
        return this.atlas.whitePage(current);
    }

    public static float whiteUv() {
        return GlyphAtlas.WHITE;
    }

    public void reset() {
        try {
            if (this.atlas != null) this.atlas.reset();
        } finally {
            this.atlas = null;
            this.providers = null;
            Arrays.fill(this.blocks, null);
        }
    }

    private Glyph resolve(int codepoint) {
        for (IntFunction<Glyph> provider : this.providers) {
            Glyph glyph = provider.apply(codepoint);
            if (glyph != null) return glyph;
        }
        return Glyph.EMPTY;
    }

    private void ensureLoaded(boolean unicode) {
        boolean modern = ModernGlyphs.enabled();
        if (this.providers == null || unicode != this.unicode || modern != this.modern) this.load(unicode, modern);
    }

    private void load(boolean unicode, boolean modern) {
        this.reset();
        this.unicode = unicode;
        this.modern = modern;
        this.atlas = new GlyphAtlas(this.sheet.getResourcePath());

        IResourceManager resources = Minecraft.getMinecraft().getResourceManager();
        List<IntFunction<Glyph>> providers = new ObjectArrayList<>();
        Glyph space = new Glyph(this.widths[32], false);
        providers.add(codepoint -> SPACES.indexOf(codepoint) == -1 ? null : space);
        // Theming's modern glyphs replace non-ASCII shapes only; unmatched code points keep the fallbacks below.
        if (modern) providers.add(ModernGlyphs.provider());
        boolean defined = false;
        if (this.sheet.getResourcePath().endsWith("font/ascii.png")) {
            List<IResource> stack = List.of();
            try {
                stack = resources.getAllResources(DEFINITION);
            } catch (IOException e) {
                LOGGER.warn("Could not read font definitions {}", DEFINITION, e);
            }
            for (int i = stack.size() - 1; i >= 0; i--) {
                defined |= this.loadDefinition(resources, stack.get(i), providers);
            }
        }

        if (!defined && !unicode) {
            try {
                providers.add(this.bitmap(resources, ASCII, characterGrid(), 8, 7));
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("Could not load the built-in bitmap font for {}", this.sheet, e);
            }
        }
        try {
            providers.add(legacyUnicode(resources, GLYPH_SIZES, UNICODE_PAGES));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not load the built-in Unicode font for {}", this.sheet, e);
        }
        this.providers = providers;
    }

    private boolean loadDefinition(IResourceManager resources, IResource resource, List<IntFunction<Glyph>> providers) {
        JsonObject definition;
        try (Reader reader = new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject() || !parsed.getAsJsonObject().has("providers")
                    || !parsed.getAsJsonObject().get("providers").isJsonArray()) {
                LOGGER.warn("Invalid font definition in {}", resource.getResourcePackName());
                return false;
            }
            definition = parsed.getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not read {} from {}", DEFINITION, resource.getResourcePackName(), e);
            return false;
        }

        int initialSize = providers.size();
        for (JsonElement element : definition.getAsJsonArray("providers")) {
            if (!element.isJsonObject()) {
                LOGGER.warn("Skipping non-object font provider in {}", resource.getResourcePackName());
                continue;
            }
            JsonObject provider = element.getAsJsonObject();
            try {
                JsonElement filter = provider.get("filter");
                if (filter != null && !filter.isJsonObject()) throw new IllegalArgumentException("filter must be an object");
                if (!this.passes(filter == null ? null : filter.getAsJsonObject())) continue;
                IntFunction<Glyph> loaded = this.provider(resources, provider);
                if (loaded != null) providers.add(loaded);
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("Could not load font provider {} from {}", provider, resource.getResourcePackName(), e);
            }
        }
        return providers.size() > initialSize;
    }

    private boolean passes(JsonObject filter) {
        if (filter == null) return true;
        for (Map.Entry<String, JsonElement> option : filter.entrySet()) {
            if (!option.getValue().isJsonPrimitive() || !option.getValue().getAsJsonPrimitive().isBoolean()) {
                throw new IllegalArgumentException("font filter values must be booleans");
            }
            boolean enabled = option.getKey().equals("uniform") && this.unicode;
            if (option.getValue().getAsBoolean() != enabled) return false;
        }
        return true;
    }

    private IntFunction<Glyph> provider(IResourceManager resources, JsonObject provider) throws IOException {
        String type = provider.get("type").getAsString();
        switch (type) {
            case "bitmap" -> {
                ResourceLocation file = new ResourceLocation(provider.get("file").getAsString());
                int height = provider.has("height") ? provider.get("height").getAsInt() : 8;
                JsonArray rows = provider.getAsJsonArray("chars");
                if (rows == null || rows.size() == 0) throw new IllegalArgumentException("bitmap chars must not be empty");
                int[][] grid = new int[rows.size()][];
                int columns = -1;
                for (int i = 0; i < grid.length; i++) {
                    grid[i] = rows.get(i).getAsString().codePoints().toArray();
                    if (grid[i].length == 0 || (columns != -1 && grid[i].length != columns))
                        throw new IllegalArgumentException("bitmap chars must form a nonempty rectangle");
                    columns = grid[i].length;
                }
                int ascent = provider.get("ascent").getAsInt();
                if (height <= 0 || ascent < 0) throw new IllegalArgumentException("invalid bitmap height or ascent");
                return this.bitmap(resources, new ResourceLocation(file.getResourceDomain(), "textures/" + file.getResourcePath()),
                        grid, height, ascent);
            }
            case "legacy_unicode" -> {
                return legacyUnicode(resources, new ResourceLocation(provider.get("sizes").getAsString()),
                        provider.get("template").getAsString());
            }
            case "space" -> {
                Int2ObjectMap<Glyph> glyphs = new Int2ObjectOpenHashMap<>();
                for (Map.Entry<String, JsonElement> advance : provider.getAsJsonObject("advances").entrySet()) {
                    String key = advance.getKey();
                    if (key.codePointCount(0, key.length()) != 1) throw new IllegalArgumentException("space key must be one codepoint");
                    int codepoint = key.codePointAt(0);
                    if (codepoint >= Character.MIN_SURROGATE && codepoint <= Character.MAX_SURROGATE)
                        throw new IllegalArgumentException("space key must be a Unicode codepoint");
                    float width = advance.getValue().getAsFloat();
                    if (!Float.isFinite(width)) throw new IllegalArgumentException("invalid space advance");
                    glyphs.put(codepoint, new Glyph(width, false));
                }
                return glyphs::get;
            }
            default -> {
                LOGGER.warn("Unsupported font provider type {}", type);
                return null;
            }
        }
    }

    private IntFunction<Glyph> bitmap(IResourceManager resources, ResourceLocation texture, int[][] grid, int height, int ascent)
            throws IOException {
        if (grid.length == 0 || grid[0].length == 0 || height <= 0 || ascent < 0)
            throw new IllegalArgumentException("invalid bitmap dimensions");
        int columns = grid[0].length;
        for (int[] row : grid) if (row.length != columns) throw new IllegalArgumentException("bitmap grid is not rectangular");
        boolean rendererSheet = texture.equals(ASCII);
        if (rendererSheet) texture = this.sheet;

        BufferedImage image;
        try (InputStream stream = resources.getResource(texture).getInputStream()) {
            image = ImageIO.read(stream);
        }
        if (image == null) throw new IOException("Unsupported or invalid font image: " + texture);
        int imageWidth = image.getWidth();
        int imageHeight = image.getHeight();
        if (imageWidth <= 0 || imageHeight <= 0 || imageWidth % columns != 0 || imageHeight % grid.length != 0)
            throw new IOException("Invalid bitmap dimensions for " + texture);
        int[] pixels = image.getRGB(0, 0, imageWidth, imageHeight, null, 0, imageWidth);
        int cellWidth = imageWidth / grid[0].length;
        int cellHeight = imageHeight / grid.length;
        float scale = (float) height / cellHeight;
        if (!Float.isFinite(scale) || scale <= 0.0F) throw new IOException("Invalid bitmap scale for " + texture);
        Glyph.Sheet sheet = new Glyph.Sheet(texture, pixels, imageWidth);

        Int2ObjectMap<Glyph> glyphs = new Int2ObjectOpenHashMap<>();
        for (int row = 0; row < grid.length; row++) {
            for (int column = 0; column < grid[row].length; column++) {
                int codepoint = grid[row][column];
                if (codepoint == 0) continue;

                int x = column * cellWidth;
                int y = row * cellHeight;
                int used = usedWidth(pixels, imageWidth, x, y, cellWidth, cellHeight);
                int slot = row * grid[row].length + column;
                float advance = rendererSheet && FontSet.CHARACTERS.indexOf(codepoint) == slot
                        ? this.widths[slot]
                        : (int) (0.5 + used * scale) + 1;
                if (!Float.isFinite(advance) || advance < 0.0F) throw new IOException("Invalid glyph advance for " + texture);
                glyphs.put(codepoint, new Glyph(advance, advance - 1.01F, 7 - ascent, height, 1.0F / scale, false,
                        used == 0 ? null : sheet, x, y, cellWidth, cellHeight));
            }
        }
        return glyphs::get;
    }

    private static int usedWidth(int[] pixels, int stride, int x, int y, int width, int height) {
        for (int column = width - 1; column >= 0; column--) {
            for (int row = 0; row < height; row++) {
                if ((pixels[(y + row) * stride + x + column] >>> 24) != 0) return column + 1;
            }
        }
        return 0;
    }

    private static IntFunction<Glyph> legacyUnicode(IResourceManager resources, ResourceLocation sizesLocation, String template)
            throws IOException {
        new ResourceLocation(String.format(template, "00"));
        byte[] sizes = new byte[65536];
        try (InputStream stream = resources.getResource(sizesLocation).getInputStream()) {
            IOUtils.read(stream, sizes);
        }

        Glyph.Sheet[] pages = new Glyph.Sheet[256];
        return codepoint -> {
            if (codepoint < 0 || codepoint > 0xFFFF) return null;
            if (sizes[codepoint] == 0) return null;

            int start = sizes[codepoint] >> 4 & 15;
            int columns = (sizes[codepoint] & 15) + 1 - start;
            if (columns <= 0) return null;

            int page = codepoint >> 8;
            if (pages[page] == null) {
                ResourceLocation name = new ResourceLocation(String.format(template, String.format("%02x", page)));
                pages[page] = new Glyph.Sheet(resources, new ResourceLocation(name.getResourceDomain(), "textures/" + name.getResourcePath()), 256);
            }
            return new Glyph(columns / 2 + 1, (columns - 0.02F) / 2.0F, 0.0F, 8.0F, 2.0F, true,
                    pages[page], (codepoint & 15) * 16 + start, (codepoint >> 4 & 15) * 16, columns, 16);
        };
    }

    private static int[][] characterGrid() {
        int[][] grid = new int[16][16];
        for (int i = 0; i < 256; i++) grid[i / 16][i % 16] = FontSet.CHARACTERS.charAt(i);
        return grid;
    }
}
