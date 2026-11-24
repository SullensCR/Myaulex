package myau.argentum.render.gui.font;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.IResource;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResourceManagerReloadListener;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.data.IMetadataSection;
import net.minecraft.util.ResourceLocation;
import org.junit.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

public class FontSetTest {
    private static final ResourceLocation ASCII = new ResourceLocation("minecraft", "textures/font/ascii.png");
    private static final ResourceLocation DEFINITION = new ResourceLocation("font/default.json");

    private static final class Resource implements IResource {
        final ResourceLocation location;
        final String name;
        final byte[] data;
        int opens;
        int closes;

        Resource(ResourceLocation location, String name, byte[] data) {
            this.location = location;
            this.name = name;
            this.data = data;
        }

        @Override public ResourceLocation getResourceLocation() { return this.location; }
        @Override public InputStream getInputStream() {
            this.opens++;
            return new ByteArrayInputStream(this.data) {
                @Override public void close() throws IOException { Resource.this.closes++; super.close(); }
            };
        }
        @Override public boolean hasMetadata() { return false; }
        @Override public <T extends IMetadataSection> T getMetadata(String key) { return null; }
        @Override public String getResourcePackName() { return this.name; }
    }

    private static final class Resources implements IReloadableResourceManager {
        final Map<ResourceLocation, Resource> resources = new HashMap<>();
        List<IResource> definitions = List.of();
        Resources() { this.add(new ResourceLocation("minecraft", "font/glyph_sizes.bin"), new byte[65536]); }
        @Override public Set<String> getResourceDomains() { return Set.of("minecraft", "test"); }
        @Override public IResource getResource(ResourceLocation location) throws IOException {
            Resource resource = this.resources.get(location);
            if (resource == null) throw new IOException("missing " + location);
            return resource;
        }
        @Override public List<IResource> getAllResources(ResourceLocation location) { return this.definitions; }
        @Override public void reloadResources(List<IResourcePack> packs) { }
        @Override public void registerReloadListener(IResourceManagerReloadListener listener) { }
        Resource add(ResourceLocation id, byte[] data) {
            Resource resource = new Resource(id, id.toString(), data);
            this.resources.put(id, resource);
            return resource;
        }
        Resource definition(String pack, String json) {
            return new Resource(DEFINITION, pack, json.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static final class MinecraftResources implements AutoCloseable {
        final Field singleton;
        final Field resourceManager;
        final Object previous;

        MinecraftResources(Resources resources) throws Exception {
            this.singleton = Minecraft.class.getDeclaredField("theMinecraft");
            this.singleton.setAccessible(true);
            this.previous = this.singleton.get(null);
            Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            unsafeField.setAccessible(true);
            Minecraft mc = (Minecraft) ((sun.misc.Unsafe) unsafeField.get(null)).allocateInstance(Minecraft.class);
            this.resourceManager = Minecraft.class.getDeclaredField("mcResourceManager");
            this.resourceManager.setAccessible(true);
            this.resourceManager.set(mc, resources);
            this.singleton.set(null, mc);
        }

        @Override public void close() throws Exception { this.singleton.set(null, this.previous); }
    }

    @Test public void bitmapLoadsSupplementaryGlyphsAndCachesPixels() throws Exception {
        Resources resources = new Resources();
        BufferedImage image = new BufferedImage(4, 2, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(3, 0, 0x80402010);
        Resource bitmap = resources.add(new ResourceLocation("test", "textures/sample.png"), png(image));
        Resource definition = resources.definition("bitmap", "{\"providers\":[{" +
                "\"type\":\"bitmap\",\"file\":\"test:sample.png\",\"height\":4,\"ascent\":7,\"chars\":[\"A😀\"]}]}");
        resources.definitions = List.of(definition);
        try (MinecraftResources ignored = new MinecraftResources(resources)) {
            FontSet font = new FontSet(new float[256]);
            font.setSheet(ASCII);
            Glyph glyph = font.glyph(0x1F600, false);
            assertSame(glyph, font.glyph(0x1F600, false));
            assertEquals(5.0F, glyph.advance, 0.0F);
            assertEquals(3.99F, glyph.width, 0.0001F);
            assertEquals(4.0F, glyph.height, 0.0F);
            assertEquals(new ResourceLocation("test", "textures/sample.png"), glyph.texture());
            assertArrayEquals(new float[] {2.0F, 0.0F, 3.995F, 1.995F}, glyph.texels(), 0.0001F);
            assertEquals(0x80402010, glyph.sheet.pixels[3]);
            assertEquals(1, bitmap.opens);
            assertEquals(1, bitmap.closes);
            assertEquals(definition.opens, definition.closes);
        }
    }

    @Test public void asciiSheetKeepsRendererWidths() throws Exception {
        Resources resources = new Resources();
        resources.add(ASCII, png(new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB)));
        try (MinecraftResources ignored = new MinecraftResources(resources)) {
            float[] widths = new float[256];
            int slot = FontSet.CHARACTERS.indexOf('A');
            widths[slot] = 6.25F;
            FontSet font = new FontSet(widths);
            font.setSheet(ASCII);
            assertEquals(6.25F, font.glyph('A', false).advance, 0.0F);
        }
    }

    @Test public void precedenceFiltersSpaceAndSheetModeResetAreApplied() throws Exception {
        Resources resources = new Resources();
        resources.definitions = List.of(
                resources.definition("lower", "{\"providers\":[{\"type\":\"space\",\"advances\":{\"A\":2,\" \":3}}]}"),
                resources.definition("upper", "{\"providers\":[{\"type\":\"space\",\"filter\":{\"uniform\":true},\"advances\":{\"A\":7}},{\"type\":\"space\",\"advances\":{\"A\":5}}]}"));
        try (MinecraftResources ignored = new MinecraftResources(resources)) {
            float[] widths = new float[256];
            widths[32] = 4.5F;
            FontSet font = new FontSet(widths);
            font.setSheet(ASCII);
            assertEquals(5.0F, font.glyph('A', false).advance, 0.0F);
            assertEquals(4.5F, font.glyph(' ', false).advance, 0.0F);
            Glyph uniform = font.glyph('A', true);
            assertEquals(7.0F, uniform.advance, 0.0F);
            assertNotSame(uniform, font.glyph('A', false));
            font.setSheet(new ResourceLocation("test", "textures/other.png"));
            Glyph changedSheet = font.glyph('A', true);
            assertNotSame(uniform, changedSheet);
            assertEquals(0.0F, changedSheet.advance, 0.0F);
            assertSame(Glyph.EMPTY, font.glyph(-1, true));
            assertSame(Glyph.EMPTY, font.glyph(Character.MAX_CODE_POINT + 1, true));
        }
    }

    @Test public void legacyUnicodeMetricsAndMalformedProviderRecovery() throws Exception {
        Resources resources = new Resources();
        byte[] sizes = new byte[65536];
        sizes[0x1234] = 0x23;
        resources.add(new ResourceLocation("test", "sizes.bin"), sizes);
        BufferedImage page = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        page.setRGB(66, 48, 0xFFABCDEF);
        Resource unicodePage = resources.add(new ResourceLocation("test", "textures/font/page_12.png"), png(page));
        resources.definitions = List.of(resources.definition("mixed", "{\"providers\":[null," +
                "{\"type\":\"bitmap\",\"file\":\"test:bad.png\",\"height\":8,\"ascent\":7,\"chars\":[\"AB\",\"C\"]}," +
                "{\"type\":\"legacy_unicode\",\"sizes\":\"test:sizes.bin\",\"template\":\"test:font/page_%s.png\"}]}"));
        try (MinecraftResources ignored = new MinecraftResources(resources)) {
            FontSet font = new FontSet(new float[256]);
            font.setSheet(ASCII);
            assertSame(Glyph.EMPTY, font.glyph(-100, false));
            assertSame(Glyph.EMPTY, font.glyph(0x110000, false));
            Glyph glyph = font.glyph(0x1234, false);
            assertEquals(2.0F, glyph.advance, 0.0F);
            assertEquals(0.99F, glyph.width, 0.0001F);
            assertTrue(glyph.unicodePage);
            assertArrayEquals(new float[] {66, 48, 67.98F, 63.98F}, glyph.texels(), 0.001F);
            assertEquals(0xFFABCDEF, ((Glyph.Sheet) glyph.sheet).pixels[66 + 48 * 256]);
            assertEquals(1, unicodePage.opens);
            assertEquals(1, unicodePage.closes);
        }
    }

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return bytes.toByteArray();
    }

    @Test public void malformedDefinitionsAndAdvancesDoNotHideValidNegativeSpacing() throws Exception {
        Resources resources = new Resources();
        resources.definitions = List.of(
                resources.definition("lower", "{\"providers\":[{\"type\":\"space\",\"advances\":{\"A\":-3.5}}]}"),
                resources.definition("invalid", "{\"providers\":[42,{\"type\":\"space\",\"advances\":{\"A\":\"NaN\"}}," +
                        "{\"type\":\"space\",\"advances\":{\"AB\":2}},{\"type\":\"bitmap\",\"chars\":[]}]}"),
                resources.definition("wrong-shape", "{\"providers\":{}}"));
        try (MinecraftResources ignored = new MinecraftResources(resources)) {
            FontSet font = new FontSet(new float[256]);
            font.setSheet(ASCII);
            assertEquals(-3.5F, font.glyph('A', false).advance, 0.0F);
            assertFalse(font.glyph('A', false).visible());
            for (IResource resource : resources.definitions) {
                Resource entry = (Resource) resource;
                assertEquals(entry.opens, entry.closes);
            }
        }
    }
}
