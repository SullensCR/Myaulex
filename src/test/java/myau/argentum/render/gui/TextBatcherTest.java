package myau.argentum.render.gui;

import myau.argentum.render.gui.font.FontSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.IResource;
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
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class TextBatcherTest {
    private static final ResourceLocation WIDTHS = new ResourceLocation("test", "font/widths.png");
    private static final ResourceLocation ASCII = new ResourceLocation("minecraft", "textures/font/ascii.png");
    private static final ResourceLocation DEFINITION = new ResourceLocation("font/default.json");

    private static final class Resource implements IResource {
        final ResourceLocation id;
        byte[] bytes;
        int closes;
        Resource(ResourceLocation id, byte[] bytes) { this.id = id; this.bytes = bytes; }
        @Override public ResourceLocation getResourceLocation() { return this.id; }
        @Override public InputStream getInputStream() {
            return new ByteArrayInputStream(this.bytes) {
                @Override public void close() throws IOException { Resource.this.closes++; super.close(); }
            };
        }
        @Override public boolean hasMetadata() { return false; }
        @Override public <T extends IMetadataSection> T getMetadata(String key) { return null; }
        @Override public String getResourcePackName() { return "memory"; }
    }

    private static final class Resources implements IReloadableResourceManager {
        final Map<ResourceLocation, Resource> values = new HashMap<>();
        final Resource definition = new Resource(DEFINITION, new byte[0]);
        Resources() { this.add(new ResourceLocation("minecraft", "font/glyph_sizes.bin"), new byte[65536]); }
        Resource add(ResourceLocation id, byte[] bytes) {
            Resource resource = new Resource(id, bytes);
            this.values.put(id, resource);
            return resource;
        }
        @Override public Set<String> getResourceDomains() { return Set.of("minecraft", "test"); }
        @Override public IResource getResource(ResourceLocation id) throws IOException {
            Resource value = this.values.get(id);
            if (value == null) throw new IOException("missing " + id);
            return value;
        }
        @Override public List<IResource> getAllResources(ResourceLocation id) {
            return id.equals(DEFINITION) ? List.of(this.definition) : List.of();
        }
        @Override public void reloadResources(List<IResourcePack> packs) { }
        @Override public void registerReloadListener(IResourceManagerReloadListener listener) { }
    }

    private static final class MinecraftResources implements AutoCloseable {
        final Field singleton = field(Minecraft.class, "theMinecraft");
        final Object previous;
        MinecraftResources(Resources resources) throws Exception {
            this.previous = this.singleton.get(null);
            sun.misc.Unsafe unsafe = unsafe();
            Minecraft minecraft = (Minecraft) unsafe.allocateInstance(Minecraft.class);
            unsafe.putObject(minecraft, unsafe.objectFieldOffset(field(Minecraft.class, "mcResourceManager")), resources);
            unsafe.putObject(minecraft, unsafe.objectFieldOffset(field(Minecraft.class, "mcThread")), Thread.currentThread());
            this.singleton.set(null, minecraft);
        }
        @Override public void close() throws Exception { this.singleton.set(null, this.previous); }
    }

    @Test public void readWidthsHandlesFractionalRoundingThresholdAndClosesStream() throws Exception {
        Resources resources = new Resources();
        BufferedImage image = new BufferedImage(48, 32, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(4, 8, 0xC0000000); // glyph A: two of three columns are occupied
        Resource sheet = resources.add(WIDTHS, png(image));
        try (MinecraftResources ignored = new MinecraftResources(resources)) {
            TextBatcher batcher = new TextBatcher();
            int[] vanilla = new int[256];
            batcher.readWidths(WIDTHS, vanilla, 127, false);
            assertEquals(19.0F / 3.0F, batcher.getCharWidth('A'), 0.0001F);
            assertEquals(6, vanilla['A']);
            assertEquals(4.0F, batcher.getCharWidth(' '), 0.0F);
            assertEquals(1, sheet.closes);

            batcher.readWidths(WIDTHS, vanilla, 127, true);
            assertEquals(6.0F, batcher.getCharWidth('A'), 0.0F);
            assertEquals(2, sheet.closes);

            batcher.readWidths(WIDTHS, vanilla, 192, true);
            assertEquals(1.0F, batcher.getCharWidth('A'), 0.0F);
            assertEquals(1, vanilla['A']);
            assertEquals(3, sheet.closes);
        }
    }

    @Test public void malformedAndMissingSheetsUseFallbackAndRetireGeneration() throws Exception {
        Resources resources = new Resources();
        Resource malformed = resources.add(WIDTHS, png(new BufferedImage(15, 16, BufferedImage.TYPE_INT_ARGB)));
        try (MinecraftResources ignored = new MinecraftResources(resources)) {
            TextBatcher batcher = new TextBatcher();
            int[] fallback = new int[256];
            fallback['A'] = 6;
            batcher.setCharWidth('A', 9.0F);
            int generation = batcher.generation();
            batcher.readWidths(WIDTHS, fallback);
            assertEquals(6.0F, batcher.getCharWidth('A'), 0.0F);
            assertTrue(batcher.generation() > generation);
            assertEquals(1, malformed.closes);

            generation = batcher.generation();
            batcher.readWidths(new ResourceLocation("test", "font/missing.png"), fallback);
            assertEquals(6.0F, batcher.getCharWidth('A'), 0.0F);
            assertTrue(batcher.generation() > generation);
            try {
                batcher.readWidths(WIDTHS, new int[255]);
                fail("short fallback array should be rejected");
            } catch (IllegalArgumentException expected) { }
        }
    }

    @Test public void stringWidthKeepsFormattingSeparateFromNegativeSpacingAndHandlesUnicode() throws Exception {
        Resources resources = new Resources();
        resources.definition.bytes = ("{\"providers\":[" +
                "{\"type\":\"space\",\"filter\":{\"uniform\":true},\"advances\":{\"A\":8}}," +
                "{\"type\":\"space\",\"advances\":{\"A\":-2,\"B\":4,\"\\uE000\":-2,\"😀\":5}}]}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try (MinecraftResources ignored = new MinecraftResources(resources)) {
            TextBatcher batcher = new TextBatcher();
            batcher.fonts().setSheet(ASCII);
            assertEquals(2, batcher.stringWidth("AB", false));
            assertEquals(2, batcher.stringWidth("\uE000B", false));
            assertEquals(9, batcher.stringWidth("§lB§rB", false));
            assertEquals(4, batcher.stringWidth("§aB", false));
            assertEquals(5, batcher.stringWidth("😀", false));
            seedGeometry(batcher);
            assertEquals(8, batcher.stringWidth("A", true));
            assertOnlyUnicodeModeCache(batcher, true);
            assertEquals(-2, batcher.stringWidth("A", false));
            assertOnlyUnicodeModeCache(batcher, false);
            assertEquals(0, batcher.stringWidth(null, false));
        }
    }

    @Test public void rgbFormattingResetsStylesNormalizesAmpersandAndKeepsInvalidHexLiteral() throws Exception {
        Resources resources = new Resources();
        resources.definition.bytes = ("{\"providers\":[{\"type\":\"space\",\"advances\":{\"A\":4,\"B\":4,\"#\":3,\"§\":2,\"😀\":5}}]}")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try (MinecraftResources ignored = new MinecraftResources(resources)) {
            TextBatcher batcher = new TextBatcher();
            batcher.fonts().setSheet(ASCII);
            assertEquals(9, batcher.stringWidth("§lA§#FF0000B", false));
            assertEquals(9, batcher.stringWidth("§lA§x§1§2§3§4§5§6B", false));
            assertEquals(4, batcher.stringWidth("&#12ABCD A", false));
            assertEquals(6, batcher.stringWidth("##", false));
            assertEquals(9, batcher.stringWidth("§#12ZZZZA", false));
            assertEquals(5, batcher.stringWidth("😀", false));

            Object[] layoutArgs = {"§#FF0000A", false, 0, 0.0F, 0.0F, null, new int[32], false};
            assertEquals(4.0F, ((Number) invokeInstance(batcher, "layout", layoutArgs)).floatValue(), 0.0F);
            assertEquals(0xFF0000, batcher.endColor());
            invokeInstance(batcher, "layout", "§#FFFFFFA", true, 0, 0.0F, 0.0F, null, new int[32], false);
            assertEquals(0x3F3F3F, batcher.endColor());
            assertTrue((boolean) invokeStatic(TextBatcher.class, "hasColorCode", new Class<?>[]{String.class}, "§#FF0000"));
            assertFalse((boolean) invokeStatic(TextBatcher.class, "hasColorCode", new Class<?>[]{String.class}, "§#GG0000"));
            assertTrue((boolean) invokeStatic(TextBatcher.class, "hasColorCode", new Class<?>[]{String.class}, "§Q"));
            assertFalse((boolean) invokeStatic(TextBatcher.class, "cacheable", new Class<?>[]{String.class}, "§#GG0000"));
        }
    }

    @Test public void widthChangesAdvanceGenerationAndClearWidthCache() throws Exception {
        Resources resources = new Resources();
        resources.add(ASCII, png(new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB)));
        try (MinecraftResources ignored = new MinecraftResources(resources)) {
            TextBatcher batcher = new TextBatcher();
            batcher.fonts().setSheet(ASCII);
            assertEquals(0, batcher.stringWidth("A", false));
            int generation = batcher.generation();
            batcher.setCharWidth('A', 7.0F);
            assertTrue(batcher.generation() > generation);
            assertEquals(7, batcher.stringWidth("A", false));
        }
    }

    @Test public void elementBatchNestingCallbackAndFailureContracts() {
        TextBatcher batcher = new TextBatcher();
        AtomicInteger outer = new AtomicInteger();
        AtomicInteger inner = new AtomicInteger();
        batcher.beginElementBatch(outer::incrementAndGet);
        batcher.beginElementBatch(inner::incrementAndGet);
        assertFalse(batcher.shouldFlushBeforeImmediate("plain"));
        assertTrue(batcher.shouldFlushBeforeImmediate("plain", TextBatcher.OBFUSCATED));
        assertTrue(batcher.shouldFlushBeforeImmediate("§ktext"));
        assertTrue(batcher.shouldFlushBeforeImmediate("§#GG0000"));
        batcher.setBatching(false);
        assertTrue(batcher.shouldFlushBeforeImmediate("plain"));
        batcher.runBeforeImmediateText();
        assertEquals(1, outer.get());
        assertEquals(0, inner.get());
        batcher.endElementBatch(null);
        batcher.endElementBatch(null);
        try {
            batcher.endElementBatch(null);
            fail("unbalanced end must fail");
        } catch (IllegalStateException expected) { }

        batcher.beginElementBatch(() -> { throw new IllegalStateException("callback"); });
        try {
            batcher.runBeforeImmediateText();
            fail("callback failure must propagate");
        } catch (IllegalStateException expected) { assertEquals("callback", expected.getMessage()); }
        batcher.endElementBatch(null);
    }

    @Test public void translatedElementSegmentPreservesCoordinatesAndChangesOnlyAlpha() throws Exception {
        TextBatcher batcher = new TextBatcher();
        ResourceLocation texture = new ResourceLocation("test", "font/page.png");
        int stride = net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION_TEX_COLOR.getIntegerSize();
        int colorIndex = net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION_TEX_COLOR.getColorOffset() / Integer.BYTES;
        int[] vertices = new int[stride * 4];
        for (int vertex = 0; vertex < 4; vertex++) {
            int at = vertex * stride;
            vertices[at] = Float.floatToRawIntBits(1.0F + vertex);
            vertices[at + 1] = Float.floatToRawIntBits(2.0F + vertex);
            vertices[at + 2] = 0;
            vertices[at + 3] = Float.floatToRawIntBits(0.25F);
            vertices[at + 4] = Float.floatToRawIntBits(0.75F);
            vertices[at + colorIndex] = 0x11223344;
        }
        Class<?> segmentClass = Class.forName("myau.argentum.render.gui.TextBatcher$Segment");
        Constructor<?> constructor = segmentClass.getDeclaredConstructor(ResourceLocation.class, int[].class, int.class);
        constructor.setAccessible(true);
        Object segment = constructor.newInstance(texture, vertices, 0x11);
        Field alpha = segmentClass.getDeclaredField("verticesAlpha");
        alpha.setAccessible(true);
        var setAlpha = segmentClass.getDeclaredMethod("setAlpha", int.class);
        setAlpha.setAccessible(true);
        setAlpha.invoke(segment, 0x7A);
        assertEquals(0x7A, alpha.getInt(segment));
        int shift = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 24 : 0;
        int packed = vertices[colorIndex];
        assertEquals(0x7A, packed >>> shift & 0xFF);
        assertEquals(0x11223344 & ~(0xFF << shift) | 0x7A << shift, packed);

        var append = TextBatcher.class.getDeclaredMethod("append", segmentClass, float.class, float.class);
        append.setAccessible(true);
        append.invoke(batcher, segment, 10.0F, 20.0F);
        Field buffers = TextBatcher.class.getDeclaredField("elementBuffers");
        buffers.setAccessible(true);
        Object buffer = ((Map<?, ?>) buffers.get(batcher)).get(texture);
        var bytes = ((net.minecraft.client.renderer.WorldRenderer) buffer).getByteBuffer();
        assertEquals(4, ((net.minecraft.client.renderer.WorldRenderer) buffer).getVertexCount());
        assertEquals(11.0F, bytes.getFloat(0), 0.0F);
        assertEquals(22.0F, bytes.getFloat(Integer.BYTES), 0.0F);
    }

    private static Field field(Class<?> type, String name) {
        try {
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static Object invokeInstance(Object receiver, String method, Object... arguments) throws Exception {
        Class<?>[] types = new Class<?>[arguments.length];
        for (int i = 0; i < types.length; i++) types[i] = arguments[i] == null ? net.minecraft.client.renderer.texture.TextureManager.class
                : arguments[i] instanceof Float ? float.class : arguments[i] instanceof Integer ? int.class : arguments[i] instanceof Boolean ? boolean.class : arguments[i].getClass();
        var target = receiver.getClass().getDeclaredMethod(method, types);
        target.setAccessible(true);
        return target.invoke(receiver, arguments);
    }

    private static Object invokeStatic(Class<?> type, String method, Class<?>[] parameters, Object... arguments) throws Exception {
        var target = type.getDeclaredMethod(method, parameters);
        target.setAccessible(true);
        return target.invoke(null, arguments);
    }

    private static void assertOnlyUnicodeModeCache(TextBatcher batcher, boolean unicode) throws Exception {
        var cacheField = TextBatcher.class.getDeclaredField("widthCache");
        cacheField.setAccessible(true);
        var cache = (it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<?>) cacheField.get(batcher);
        assertEquals(1, cache.size());
        Field mode = cache.keySet().iterator().next().getClass().getDeclaredField("unicode");
        mode.setAccessible(true);
        assertEquals(unicode, mode.getBoolean(cache.keySet().iterator().next()));
        var geometryField = TextBatcher.class.getDeclaredField("geometryCache");
        geometryField.setAccessible(true);
        assertTrue(((Map<?, ?>) geometryField.get(batcher)).isEmpty());
    }

    private static void seedGeometry(TextBatcher batcher) throws Exception {
        Class<?> keyType = Class.forName("myau.argentum.render.gui.TextBatcher$GeometryKey");
        Constructor<?> keyConstructor = keyType.getDeclaredConstructor();
        keyConstructor.setAccessible(true);
        Object key = keyConstructor.newInstance();
        var set = keyType.getDeclaredMethod("set", String.class, boolean.class, int.class,
                int.class, int.class, int.class, boolean.class, int.class);
        set.setAccessible(true);
        set.invoke(key, "sentinel", false, 0, 0, 0, 0, false, batcher.generation());
        Class<?> segmentType = Class.forName("myau.argentum.render.gui.TextBatcher$Segment");
        Class<?> geometryType = Class.forName("myau.argentum.render.gui.TextBatcher$Geometry");
        Constructor<?> geometryConstructor = geometryType.getDeclaredConstructor(
                Array.newInstance(segmentType, 0).getClass(), float.class, int.class,
                float.class, float.class, float.class, int.class);
        geometryConstructor.setAccessible(true);
        Object geometry = geometryConstructor.newInstance(Array.newInstance(segmentType, 0), 0.0F, 0,
                1.0F, 1.0F, 1.0F, -1);
        var cacheField = TextBatcher.class.getDeclaredField("geometryCache");
        cacheField.setAccessible(true);
        ((Map<Object, Object>) cacheField.get(batcher)).put(key, geometry);
    }

    private static sun.misc.Unsafe unsafe() throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (sun.misc.Unsafe) field.get(null);
    }

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return bytes.toByteArray();
    }
}
