package myau.argentum.render.gui;

import myau.argentum.render.gui.font.FontSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.resources.IResource;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResourceManagerReloadListener;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.data.IMetadataSection;
import net.minecraft.util.ResourceLocation;
import org.junit.Test;
import sun.misc.Unsafe;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

public class FontRendererBatchTest {
    private static final ResourceLocation ASCII = new ResourceLocation("minecraft", "textures/font/ascii.png");
    private static final ResourceLocation SIZES = new ResourceLocation("minecraft", "font/glyph_sizes.bin");

    private static final class Resource implements IResource {
        final ResourceLocation id;
        final byte[] bytes;
        Resource(ResourceLocation id, byte[] bytes) { this.id = id; this.bytes = bytes; }
        @Override public ResourceLocation getResourceLocation() { return this.id; }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(this.bytes); }
        @Override public boolean hasMetadata() { return false; }
        @Override public <T extends IMetadataSection> T getMetadata(String key) { return null; }
        @Override public String getResourcePackName() { return "generated"; }
    }

    private static final class Resources implements IReloadableResourceManager {
        final Map<ResourceLocation, Resource> resources = new HashMap<>();
        @Override public Set<String> getResourceDomains() { return Set.of("minecraft"); }
        @Override public IResource getResource(ResourceLocation id) throws IOException {
            Resource resource = this.resources.get(id);
            if (resource == null) throw new IOException("missing " + id);
            return resource;
        }
        @Override public List<IResource> getAllResources(ResourceLocation id) { return List.of(); }
        @Override public void reloadResources(List<IResourcePack> packs) { }
        @Override public void registerReloadListener(IResourceManagerReloadListener listener) { }
    }

    @Test public void reloadFeedsRealMetricsAndExtensionMethodsReachOwnedBatcher() throws Exception {
        BufferedImage image = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        int slot = FontSet.CHARACTERS.indexOf('A');
        image.setRGB(slot % 16 * 16 + 5, slot / 16 * 16 + 4, 0xFFFFFFFF);
        Resources resources = new Resources();
        resources.resources.put(ASCII, new Resource(ASCII, png(image)));
        resources.resources.put(SIZES, new Resource(SIZES, new byte[65536]));
        try (MinecraftResources ignored = new MinecraftResources(resources)) {
            FontRenderer renderer = renderer(ASCII, new TextBatcher());
            var readWidths = FontRenderer.class.getDeclaredMethod("argentum$readWidths");
            readWidths.setAccessible(true);
            readWidths.invoke(renderer);

            assertNotNull(renderer.argentum$getBatcher());
            assertEquals(ASCII, renderer.argentum$getFontLocation());
            assertEquals(4.0F, renderer.argentum$getBatcher().getCharWidth('A'), 0.0F);
            assertEquals(4, renderer.getStringWidth("A"));
            assertEquals(4, renderer.getCharWidth('A'));
            assertEquals(1, renderer.getCharWidth(FontSet.CHARACTERS.charAt(167)));

            renderer.argentum$beginBatch(null);
            assertEquals(1, intField(renderer.argentum$getBatcher(), "elementBatchDepth"));
            renderer.argentum$endBatch();
            assertEquals(0, intField(renderer.argentum$getBatcher(), "elementBatchDepth"));
            renderer.argentum$invalidateTextCache();
        }
    }

    @Test public void unsafeBareFontRendererKeepsVanillaMeasurementFallback() throws Exception {
        FontRenderer renderer = (FontRenderer) unsafe().allocateInstance(FontRenderer.class);
        int[] widths = new int[256];
        widths[FontSet.CHARACTERS.indexOf('A')] = 6;
        set(renderer, "charWidth", widths);
        set(renderer, "glyphWidth", new byte[65536]);
        assertNull(renderer.argentum$getBatcher());
        assertEquals(6, renderer.getStringWidth("A"));
        assertEquals(6, renderer.getCharWidth('A'));
    }

    @Test public void sgaFontReadsItsOwnSheetThroughTheBatcher() throws Exception {
        ResourceLocation sga = new ResourceLocation("textures/font/ascii_sga.png");
        Resources resources = new Resources();
        BufferedImage image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        int slot = FontSet.CHARACTERS.indexOf('A');
        image.setRGB(slot % 16 * 8 + 4, slot / 16 * 8, -1);
        resources.resources.put(sga, new Resource(sga, png(image)));
        resources.resources.put(SIZES, new Resource(SIZES, new byte[65536]));
        try (MinecraftResources ignored = new MinecraftResources(resources)) {
            FontRenderer renderer = renderer(sga, new TextBatcher());
            var read = FontRenderer.class.getDeclaredMethod("argentum$readWidths"); read.setAccessible(true); read.invoke(renderer);
            assertEquals(6, renderer.getStringWidth("A"));
            assertEquals(6, renderer.getCharWidth('A'));
            assertEquals(sga, renderer.argentum$getBatcher().fonts().glyph('A', false).texture());
            renderer.argentum$getBatcher().setCharWidth('A', 7.0F);
            assertEquals(7, renderer.getStringWidth("A"));
            assertEquals(7, renderer.getCharWidth('A'));
        }
    }

    @Test public void retirementContinuesAfterOneOwnerFailsAndSkipsDuplicateOwner() throws Exception {
        FontRenderer broken = (FontRenderer) unsafe().allocateInstance(FailingFont.class);
        FontRenderer healthy = renderer(ASCII, new TextBatcher());
        int before = healthy.argentum$getBatcher().generation();
        var retire = Minecraft.class.getDeclaredMethod("retireFontRenderers", FontRenderer.class, FontRenderer.class);
        retire.setAccessible(true);
        retire.invoke(null, broken, healthy);
        assertTrue(healthy.argentum$getBatcher().generation() > before);

        int next = healthy.argentum$getBatcher().generation();
        retire.invoke(null, healthy, healthy);
        assertEquals(next + 1, healthy.argentum$getBatcher().generation());
    }

    private static final class FailingFont extends FontRenderer {
        private FailingFont() { super(null, null, null, false); }
        @Override public void argentum$shutdownTextRenderer() { throw new IllegalStateException("deliberate font retirement failure"); }
    }

    private static FontRenderer renderer(ResourceLocation location, TextBatcher batcher) throws Exception {
        FontRenderer renderer = (FontRenderer) unsafe().allocateInstance(FontRenderer.class);
        set(renderer, "locationFontTexture", location);
        set(renderer, "charWidth", new int[256]);
        set(renderer, "glyphWidth", new byte[65536]);
        set(renderer, "colorCode", new int[32]);
        set(renderer, "argentum$batcher", batcher);
        return renderer;
    }

    private static int intField(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.getInt(target);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        unsafe().putObject(target, unsafe().objectFieldOffset(field), value);
    }

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static Unsafe unsafe() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (Unsafe) field.get(null);
    }

    private static final class MinecraftResources implements AutoCloseable {
        final Field singleton = field(Minecraft.class, "theMinecraft");
        final Object previous;
        MinecraftResources(Resources resources) throws Exception {
            this.previous = this.singleton.get(null);
            Unsafe unsafe = unsafe();
            Minecraft minecraft = (Minecraft) unsafe.allocateInstance(Minecraft.class);
            unsafe.putObject(minecraft, unsafe.objectFieldOffset(field(Minecraft.class, "mcResourceManager")), resources);
            unsafe.putObject(minecraft, unsafe.objectFieldOffset(field(Minecraft.class, "mcThread")), Thread.currentThread());
            this.singleton.set(null, minecraft);
        }
        @Override public void close() throws Exception { this.singleton.set(null, this.previous); }
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
