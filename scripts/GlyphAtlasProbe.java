package myau.argentum.render.gui.font;

import java.lang.reflect.Field;
import java.io.*;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import java.util.*;
import myau.platform.GlfwProbeContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.*;
import net.minecraft.client.resources.data.IMetadataSerializer;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;

/** Generated atlas pixels and real TextureManager lifetime; no game or installed resources. */
public final class GlyphAtlasProbe {
    private static final RuntimeException FAILURE = new IllegalStateException("deliberate atlas registration failure");
    private static final int[] UNPACK = {GL11.GL_UNPACK_ALIGNMENT,GL11.GL_UNPACK_ROW_LENGTH,GL11.GL_UNPACK_SKIP_ROWS,
            GL11.GL_UNPACK_SKIP_PIXELS,GL11.GL_UNPACK_SWAP_BYTES,GL11.GL_UNPACK_LSB_FIRST};
    private static final int[] VALUES = {8,7,2,1,1,1};
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static Object get(Object object, String name) throws Exception {
        for (Class<?> type = object.getClass(); type != null; type = type.getSuperclass()) try {
            Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(object);
        } catch (NoSuchFieldException ignored) {}
        throw new NoSuchFieldException(name);
    }
    private static void set(Object object, Class<?> type, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name); field.setAccessible(true); field.set(object,value);
    }
    private static final class Manager extends TextureManager {
        boolean fail;
        AbstractTexture registered;
        Manager(IResourceManager resources) { super(resources); }
        @Override public boolean loadTexture(ResourceLocation id, ITextureObject texture) {
            boolean result = super.loadTexture(id,texture); registered = (AbstractTexture)texture;
            if (fail) { fail = false; throw FAILURE; }
            return result;
        }
    }
    private static final class Resources extends SimpleReloadableResourceManager {
        final Map<ResourceLocation,byte[]> data = new HashMap<>();
        int reads;
        Resources() { super(new IMetadataSerializer()); }
        @Override public IResource getResource(ResourceLocation id) throws IOException {
            byte[] bytes = data.get(id);
            if (bytes == null) throw new IOException("missing generated resource " + id);
            reads++;
            return new SimpleResource("generated",id,new ByteArrayInputStream(bytes),null,null);
        }
        @Override public List<IResource> getAllResources(ResourceLocation id) throws IOException { return List.of(getResource(id)); }
        void png(String id, int width, int height, int[] pixels) throws IOException {
            BufferedImage image = new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
            image.setRGB(0,0,width,height,pixels,0,width);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(); ImageIO.write(image,"png",bytes);
            data.put(new ResourceLocation(id),bytes.toByteArray());
        }
    }
    private static final class Replacement extends AbstractTexture {
        @Override public void loadTexture(IResourceManager resources) { }
    }
    private static int host(int unit) {
        int id = GL11.glGenTextures(); GL13.glActiveTexture(unit); GlStateManager.setActiveTexture(unit); GlStateManager.bindTexture(id);
        return id;
    }
    private static void state(int texture0, int texture2, int texture3, int pbo) {
        check(GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE) == GL13.GL_TEXTURE3, "actual active unit restored");
        check(GlStateManager.getActiveTextureUnit() == GL13.GL_TEXTURE2, "cached active unit restored independently");
        for (int[] entry : new int[][]{{GL13.GL_TEXTURE0,texture0},{GL13.GL_TEXTURE2,texture2},{GL13.GL_TEXTURE3,texture3}}) {
            GL13.glActiveTexture(entry[0]);
            check(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D) == entry[1], "actual binding restored on unit " + entry[0]);
            check(GlStateManager.getBoundTexture(entry[0]) == entry[1], "cached binding restored on unit " + entry[0]);
        }
        GL13.glActiveTexture(GL13.GL_TEXTURE3);
        check(GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING) == pbo, "unpack PBO restored");
        for (int i = 0; i < UNPACK.length; i++) check(GL11.glGetInteger(UNPACK[i]) == VALUES[i], "unpack setting restored " + UNPACK[i]);
        check(GL11.glGetError() == 0, "atlas GL error");
    }
    private static int[] pixels(int texture) {
        int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE); GL13.glActiveTexture(GL13.GL_TEXTURE0);
        int bound = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D,texture);
            check(GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D,0,GL11.GL_TEXTURE_WIDTH) == 512, "atlas width");
            var data = BufferUtils.createIntBuffer(512*512);
            GL11.glGetTexImage(GL11.GL_TEXTURE_2D,0,GL12.GL_BGRA,GL12.GL_UNSIGNED_INT_8_8_8_8_REV,data);
            int[] result = new int[data.remaining()]; data.get(result); return result;
        } finally { GL11.glBindTexture(GL11.GL_TEXTURE_2D,bound); GL13.glActiveTexture(active); }
    }
    private static Glyph glyph(int width, int height, int[] pixels) {
        return new Glyph(width,width,0,height,1,false,new Glyph.Sheet(new ResourceLocation("test:generated"),pixels,width),0,0,width,height);
    }
    private static void sample(Glyph glyph, int texture) {
        int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE), mode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL13.glActiveTexture(GL13.GL_TEXTURE0); GL11.glEnable(GL11.GL_TEXTURE_2D); GL11.glBindTexture(GL11.GL_TEXTURE_2D,texture);
        for (int unit = 1; unit < 4; unit++) { GL13.glActiveTexture(GL13.GL_TEXTURE0+unit); GL11.glDisable(GL11.GL_TEXTURE_2D); }
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glDisable(GL11.GL_BLEND); GL11.glDisable(GL11.GL_ALPHA_TEST); GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_LIGHTING); GL11.glDisable(GL11.GL_CULL_FACE); GL11.glDisable(GL11.GL_FOG); GL11.glColor4f(1,1,1,1);
        GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPushMatrix(); GL11.glLoadIdentity(); GL11.glOrtho(0,2,0,2,-1,1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPushMatrix(); GL11.glLoadIdentity();
        GL11.glMatrixMode(GL11.GL_TEXTURE); GL11.glPushMatrix(); GL11.glLoadIdentity();
        try {
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT); GL11.glBegin(GL11.GL_QUADS);
            GL11.glTexCoord2f(glyph.u0,glyph.v0); GL11.glVertex2f(0,0);
            GL11.glTexCoord2f(glyph.u1,glyph.v0); GL11.glVertex2f(2,0);
            GL11.glTexCoord2f(glyph.u1,glyph.v1); GL11.glVertex2f(2,2);
            GL11.glTexCoord2f(glyph.u0,glyph.v1); GL11.glVertex2f(0,2); GL11.glEnd();
            int[][] expected = {{8,8,255,0,0,255},{24,8,0,255,0,255},{8,24,0,0,255,255},{24,24,17,34,51,128}};
            for (int[] pixel : expected) {
                var data = BufferUtils.createByteBuffer(4); GL11.glReadPixels(pixel[0],pixel[1],1,1,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,data);
                for (int c = 0; c < 4; c++) check((data.get(c)&255) == pixel[2+c], "atlas UV sample " + pixel[0] + "/" + pixel[1] + " channel " + c);
            }
        } finally {
            GL11.glMatrixMode(GL11.GL_TEXTURE); GL11.glPopMatrix(); GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPopMatrix(); GL11.glMatrixMode(mode); GL11.glPopAttrib(); GL13.glActiveTexture(active);
        }
    }
    private static void fontSet(Resources resources, Manager manager, int texture0, int texture2, int texture3, int pbo) throws Exception {
        resources.data.put(new ResourceLocation("font/default.json"),
                "{\"providers\":[{\"type\":\"bitmap\",\"filter\":{\"uniform\":false},\"file\":\"test:sample.png\",\"height\":2,\"ascent\":2,\"chars\":[\"😀\"]}]}".getBytes(StandardCharsets.UTF_8));
        resources.png("test:textures/sample.png",2,2,new int[]{0xffff0000,0xff00ff00,0xff0000ff,0x80112233});
        byte[] sizes = new byte[65536]; sizes[0x1234] = 0x23;
        resources.data.put(new ResourceLocation("font/glyph_sizes.bin"),sizes);
        int[] unicode = new int[256*256]; Arrays.fill(unicode,0xffabcdee);
        resources.png("textures/font/unicode_page_12.png",256,256,unicode);
        FontSet font = new FontSet(new float[256]); font.setSheet(new ResourceLocation("textures/font/ascii.png"));
        try {
            Glyph first = font.glyph(0x1f600,false); int reads = resources.reads;
            ResourceLocation page = font.bake(first); check(page != null,"loaded supplementary glyph bakes");
            AbstractTexture texture = (AbstractTexture)manager.getTexture(page); int id = texture.getGlTextureId();
            check(font.bake(first) == page && resources.reads == reads,"repeat bake reuses CPU pixels and GPU page");
            sample(first,id); check(pixels(id)[1] == 0xffff0000,"FontSet source pixels reach atlas");
            check(font.whitePage(page,false) == page && pixels(id)[0] == -1,"FontSet decoration white shares glyph page");
            check(FontSet.whiteUv() == .5f/512,"white sample centered"); state(texture0,texture2,texture3,pbo);

            Glyph legacy = font.glyph(0x1234,true);
            check(!GL11.glIsTexture(id) && texture.argentum$getGeneration() == 1,"Unicode mode change retires bitmap page");
            check(legacy.unicodePage && legacy.page() == null,"legacy page stays lazy before bake");
            page = font.bake(legacy); texture = (AbstractTexture)manager.getTexture(page); id = texture.getGlTextureId();
            check(pixels(id)[1] == 0xffabcdee,"legacy Unicode resource bakes exact pixels");
            check(font.glyph(0x1f600,true) == Glyph.EMPTY,"uniform filter removes supplementary bitmap");
            state(texture0,texture2,texture3,pbo);

            font.setSheet(new ResourceLocation("test:textures/font/other.png"));
            check(!GL11.glIsTexture(id) && texture.argentum$getGeneration() == 1,"sheet change retires Unicode page");
            ResourceLocation white = font.whitePage(null,true); texture = (AbstractTexture)manager.getTexture(white); id = texture.getGlTextureId();
            check(pixels(id)[0] == -1,"empty font allocates white decoration page");
            font.reset(); font.reset(); check(!GL11.glIsTexture(id) && manager.getTexture(white) == null,"reset deletes page and registry entry");
            Glyph reloaded = font.glyph(0x1234,true); check(reloaded != legacy && font.bake(reloaded) != null,"FontSet reload resolves fresh glyphs and rebakes");
            state(texture0,texture2,texture3,pbo);
            System.out.println("PASS FontSet: generated provider/Unicode pixels, bake reuse, decoration white, mode/sheet retirement and reset/rebake");
        } finally { font.reset(); }
    }
    public static void main(String[] args) throws Exception {
        var previous = Minecraft.getMinecraft();
        try (var context = new GlfwProbeContext(32,32)) {
            var field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true);
            var unsafe = (sun.misc.Unsafe)field.get(null); Minecraft mc = (Minecraft)unsafe.allocateInstance(Minecraft.class);
            Resources resources = new Resources(); Manager manager = new Manager(resources); mc.gameSettings = new GameSettings();
            set(mc,Minecraft.class,"renderEngine",manager); set(mc,Minecraft.class,"mcResourceManager",resources); set(null,Minecraft.class,"theMinecraft",mc);
            int texture0 = host(GL13.GL_TEXTURE0), texture2 = host(GL13.GL_TEXTURE2), texture3 = host(GL13.GL_TEXTURE3);
            GlStateManager.setActiveTexture(GL13.GL_TEXTURE2); GL13.glActiveTexture(GL13.GL_TEXTURE3);
            int pbo = GL15.glGenBuffers(); GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER,pbo); GL15.glBufferData(GL21.GL_PIXEL_UNPACK_BUFFER,1024,GL15.GL_STATIC_DRAW);
            for (int i = 0; i < UNPACK.length; i++) GL11.glPixelStorei(UNPACK[i],VALUES[i]);
            Field texturesField = GlStateManager.class.getDeclaredField("textureState"); texturesField.setAccessible(true);
            Object[] cache = (Object[])texturesField.get(null);
            set(cache[0],cache[0].getClass(),"textureName",-1);
            check(unsafe.shouldBeInitialized(TextureUtil.class), "probe reaches first atlas upload before TextureUtil initializes");
            GlyphAtlas atlas = new GlyphAtlas("probe");
            try {
                Glyph first = glyph(2,2,new int[]{0xffff0000,0xff00ff00,0xff0000ff,0x80112233}); atlas.bake(first);
                state(texture0,texture2,texture3,pbo);
                AbstractTexture page0 = (AbstractTexture)manager.getTexture(first.page()); int id0 = page0.getGlTextureId(); int gen0 = page0.argentum$getGeneration();
                int[] data = pixels(id0); check(data[0] == -1,"white decoration pixel");
                check(data[1] == 0xffff0000 && data[2] == 0xff00ff00 && data[513] == 0xff0000ff && data[514] == 0x80112233,"uploaded ARGB rectangle");
                check(first.u0 == 1f/512 && first.u1 == 3f/512 && Math.abs(first.v1 - 1.99f/512) < .000001,"assigned glyph UVs"); sample(first,id0);
                state(texture0,texture2,texture3,pbo);
                int[] large = new int[510*510]; Arrays.fill(large,0x804488cc);
                Glyph fill = glyph(510,510,large); atlas.bake(fill); check(fill.page() == first.page(),"row fits first page");
                check(fill.u0 == 0 && fill.v0 == 2f/512,"row rollover coordinates");
                int x = (int)get(atlas,"x"), y = (int)get(atlas,"y"), row = (int)get(atlas,"rowHeight");
                manager.fail = true; Glyph second = glyph(510,510,large);
                try { atlas.bake(second); throw new AssertionError("registration failure not raised"); }
                catch (RuntimeException failure) { check(failure == FAILURE,"original registration exception"); }
                check(second.page() == null && ((List<?>)get(atlas,"pages")).size() == 1,"failed page not retained");
                check((int)get(atlas,"x") == x && (int)get(atlas,"y") == y && (int)get(atlas,"rowHeight") == row,"failed rollover restores cursors");
                check(manager.getTexture(new ResourceLocation("argentum:font/probe/1")) == null,"failed registry entry removed");
                check((int)get(manager.registered,"glTextureId") == -1 && manager.registered.argentum$getGeneration() == 0,"unallocated failed page not allocated during deletion");
                atlas.bake(second); check(second.page() != first.page() && ((List<?>)get(atlas,"pages")).size() == 2,"new atlas page");
                AbstractTexture page1 = (AbstractTexture)manager.getTexture(second.page()); int id1 = page1.getGlTextureId(), gen1 = page1.argentum$getGeneration();
                data = pixels(id1); check(data[0] == -1 && data[1] == 0x804488cc && data[509*512+510] == 0x804488cc,"second page white and edge pixels");
                check(atlas.whitePage(second.page()) == second.page() && atlas.whitePage(null) == first.page(),"white page selection");
                state(texture0,texture2,texture3,pbo);

                Replacement replacement = new Replacement(); manager.loadTexture(first.page(),replacement);
                int replacementId = replacement.getGlTextureId(); GL13.glActiveTexture(GL13.GL_TEXTURE0); GL11.glBindTexture(GL11.GL_TEXTURE_2D,replacementId); GL13.glActiveTexture(GL13.GL_TEXTURE3);
                atlas.reset(); atlas.reset();
                check(!GL11.glIsTexture(id0) && !GL11.glIsTexture(id1),"atlas GPU pages deleted");
                check(page0.argentum$getGeneration() == gen0+1 && page1.argentum$getGeneration() == gen1+1,"manager/owned deletion increments generations");
                check(manager.getTexture(first.page()) == replacement && GL11.glIsTexture(replacementId),"registry replacement preserved");
                check(manager.getTexture(second.page()) == null && ((List<?>)get(atlas,"pages")).isEmpty(),"owned registry/page list cleared");
                manager.deleteTexture(first.page()); check((int)get(replacement,"glTextureId") == -1 && replacement.argentum$getGeneration() == 1,"shared deletion resets allocated texture/counter");
                GL13.glActiveTexture(GL13.GL_TEXTURE0); GL11.glBindTexture(GL11.GL_TEXTURE_2D,texture0); GL13.glActiveTexture(GL13.GL_TEXTURE3);
                atlas.bake(glyph(2,2,new int[]{1,2,3,4})); check(((List<?>)get(atlas,"pages")).size() == 1,"atlas reusable after reset"); atlas.reset();
                state(texture0,texture2,texture3,pbo);
                System.out.println("PASS glyph atlas: cold upload, unknown-cache normalization, ARGB/UV/alpha samples, rows/pages, failed rollover cleanup, replacement safety, generation/eviction/reset reuse and unpack/PBO/cache state");
                fontSet(resources,manager,texture0,texture2,texture3,pbo);
            } finally {
                atlas.reset(); GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER,0); GL15.glDeleteBuffers(pbo);
                for (int id : new int[]{texture0,texture2,texture3}) GlStateManager.deleteTexture(id);
            }
        } finally { set(null,Minecraft.class,"theMinecraft",previous); }
    }
}
