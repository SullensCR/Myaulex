package myau.argentum.render.gui.font;

import org.junit.Test;
import static org.junit.Assert.*;
import net.minecraft.client.resources.*;
import net.minecraft.client.resources.data.IMetadataSection;
import net.minecraft.util.ResourceLocation;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;

public class GlyphTest {
    private static final ResourceLocation ID = new ResourceLocation("test", "sheet.png");
    private static class Fixture implements IResourceManager, IResource {
        byte[] data; int reads; boolean closed;
        Fixture(byte[] data) { this.data = data; }
        public Set<String> getResourceDomains() { return Set.of("test"); }
        public IResource getResource(ResourceLocation location) { reads++; return this; }
        public List<IResource> getAllResources(ResourceLocation location) { return List.of(this); }
        public ResourceLocation getResourceLocation() { return ID; }
        public InputStream getInputStream() { return new ByteArrayInputStream(data) {
            public void close() throws IOException { closed = true; super.close(); }
        }; }
        public boolean hasMetadata() { return false; }
        public <T extends IMetadataSection> T getMetadata(String key) { return null; }
        public String getResourcePackName() { return "test"; }
    }
    @Test public void loadsAndCaches() throws Exception {
        BufferedImage image = new BufferedImage(4, 2, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(2, 0, 0x80402010);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        Fixture fixture = new Fixture(bytes.toByteArray());
        Glyph.Sheet sheet = new Glyph.Sheet(fixture, ID, 2);
        Glyph glyph = new Glyph(3, 1, 2, 1, 1, true, sheet, 1, 0, 1, 1);
        assertTrue(glyph.visible()); assertEquals(3f, glyph.advance, 0f); assertEquals(2f, glyph.top, 0f);
        assertTrue(glyph.unicodePage); assertArrayEquals(new float[]{2, 0, 4, 1.98f}, glyph.texels(), 0.0001f);
        assertEquals(0x80402010, sheet.pixels[2]); assertEquals(2, sheet.scale);
        assertTrue(fixture.closed); glyph.texels(); assertEquals(1, fixture.reads);
        Fixture broken = new Fixture(new byte[]{1,2,3});
        Glyph.Sheet failed = new Glyph.Sheet(broken, ID, 1);
        assertFalse(failed.load()); assertFalse(failed.load()); assertEquals(1, broken.reads); assertTrue(broken.closed);
    }
    @Test public void metricsAndInvalidRectanglesStayHeadless() {
        Glyph empty = new Glyph(4, false);
        assertFalse(empty.visible()); assertEquals(4f, empty.advance, 0f); assertEquals(8f, empty.height, 0f);
        Glyph.Sheet sheet = new Glyph.Sheet(ID, new int[4], 2);
        GlyphAtlas atlas = new GlyphAtlas("test");
        for (int[] rect : new int[][]{{-1,0,1,1},{0,0,3,1},{0,1,1,2},{0,0,0,1},{Integer.MAX_VALUE,0,Integer.MAX_VALUE,1}}) {
            Glyph glyph = new Glyph(1,1,0,1,1,false,sheet,rect[0],rect[1],rect[2],rect[3]);
            atlas.bake(glyph); assertNull(glyph.page());
        }
        atlas.reset();
    }
}
