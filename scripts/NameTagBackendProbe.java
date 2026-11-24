package myau.argentum.render.entity;

import java.lang.reflect.Field;
import java.util.*;
import myau.argentum.render.terrain.TerrainGlScope;
import myau.argentum.render.terrain.fog.ArgentumFogService;
import myau.platform.GlfwProbeContext;
import net.minecraft.client.renderer.GlStateManager;
import org.embeddedt.embeddium.impl.gl.GlObject;
import org.embeddedt.embeddium.impl.gl.device.RenderDevice;
import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;

/** Generated glyph quads through the real float-texture/instancing backend. */
public final class NameTagBackendProbe {
    private static final int[] UNPACK = {GL11.GL_UNPACK_ALIGNMENT, GL11.GL_UNPACK_ROW_LENGTH,
            GL11.GL_UNPACK_SKIP_ROWS, GL11.GL_UNPACK_SKIP_PIXELS, GL11.GL_UNPACK_SWAP_BYTES, GL11.GL_UNPACK_LSB_FIRST};
    private static final int[] VALUES = {8, 7, 2, 1, 1, 1};
    private static Object get(Object object, String name) throws Exception {
        for (Class<?> type = object.getClass(); type != null; type = type.getSuperclass()) try {
            Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(object);
        } catch (NoSuchFieldException ignored) {}
        throw new NoSuchFieldException(name);
    }
    private static void set(NameTagInstancing batch, String name, int value) throws Exception {
        Field field = NameTagInstancing.class.getDeclaredField(name); field.setAccessible(true); field.setInt(batch, value);
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static int[] quad() {
        int[] result = new int[24];
        float[][] corners = {{-.2f,-.25f,0,0},{-.2f,.25f,0,1},{.2f,.25f,1,1},{.2f,-.25f,1,0}};
        for (int v = 0; v < 4; v++) {
            int i = v * 6; result[i] = Float.floatToRawIntBits(corners[v][0]); result[i+1] = Float.floatToRawIntBits(corners[v][1]);
            result[i+3] = Float.floatToRawIntBits(corners[v][2]); result[i+4] = Float.floatToRawIntBits(corners[v][3]); result[i+5] = -1;
        }
        return result;
    }
    private static int texture(int unit, int... rgba) {
        int texture = GL11.glGenTextures(); GL13.glActiveTexture(unit); GlStateManager.setActiveTexture(unit);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture); GlStateManager.bindTexture(texture);
        var data = BufferUtils.createByteBuffer(rgba.length); for (int value : rgba) data.put((byte)value); data.flip();
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, rgba.length / 4, 1, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, data);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        return texture;
    }
    private static void state(int unpackBuffer, int texture3, int texture2) {
        check(GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE) == GL13.GL_TEXTURE3, "caller texture unit restored");
        check(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D) == texture3, "caller active texture restored");
        GL13.glActiveTexture(GL13.GL_TEXTURE2);
        check(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D) == texture2, "caller reserved texture restored");
        GL13.glActiveTexture(GL13.GL_TEXTURE3);
        check(GlStateManager.getActiveTextureUnit() == GL13.GL_TEXTURE3 && GlStateManager.getBoundTexture(GL13.GL_TEXTURE3) == texture3, "Minecraft cached unit/binding unchanged");
        check(GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING) == unpackBuffer, "unpack buffer restored");
        for (int i = 0; i < UNPACK.length; i++) check(GL11.glGetInteger(UNPACK[i]) == VALUES[i], "unpack state restored " + UNPACK[i]);
        check(GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) == 0 && GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING) == 0, "program/VAO restored");
        check(GL11.glGetError() == 0, "backend GL error");
    }
    private static byte[] frame(NameTagInstancing batch, int[] refs, float threshold) {
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        try (var scope = new TerrainGlScope(); var commands = RenderDevice.INSTANCE.createCommandList()) {
            check(batch.begin(commands), "real name-tag begin");
            try { batch.draw(commands, refs, refs.length / 2, threshold); }
            finally { batch.end(); }
        }
        var data = BufferUtils.createByteBuffer(64 * 64 * 4);
        GL11.glReadPixels(0, 0, 64, 64, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, data);
        byte[] result = new byte[data.remaining()]; data.get(result); return result;
    }
    private static int[] ref(int quad, int tag) { return new int[]{Float.floatToRawIntBits(quad), Float.floatToRawIntBits(tag)}; }
    private static void pixel(byte[] data, int x, int y, int r, int g) {
        int i = (y * 64 + x) * 4;
        check(Math.abs((data[i] & 255) - r) <= 1 && Math.abs((data[i+1] & 255) - g) <= 1, "glyph pixel " + x + "/" + y + ": " + (data[i] & 255) + "/" + (data[i+1] & 255));
    }
    private static void black(byte[] data) {
        for (int p = 0; p < data.length; p += 4) check((data[p] | data[p+1] | data[p+2]) == 0, "empty/rejected frame is black");
    }
    private static int[] ids(NameTagInstancing batch) throws Exception {
        List<Integer> ids = new ArrayList<>(); ids.add((int)get(batch, "quadTexture")); ids.add((int)get(batch, "tagTexture"));
        Object geometry = get(batch, "geometry");
        ids.add(((GlObject)get(geometry, "vertexBuffer")).handle()); ids.add(((GlObject)get(geometry, "instanceBuffer")).handle());
        for (Object program : ((Map<?,?>)get(batch, "programs")).values()) ids.add(((GlObject)program).handle());
        return ids.stream().mapToInt(Integer::intValue).toArray();
    }
    public static void main(String[] args) throws Exception {
        NameTagQuadCache persistent = new NameTagQuadCache();
        for (int cycle = 0; cycle < 2; cycle++) try (var context = new GlfwProbeContext(64, 64)) {
            // Minecraft's static cache outlives this probe's recreated contexts; seed driver and cache together.
            GL11.glDisable(GL11.GL_DEPTH_TEST); GL11.glDisable(GL11.GL_CULL_FACE); GL11.glDisable(GL11.GL_FOG);
            GL11.glEnable(GL11.GL_BLEND); GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glClearColor(0, 0, 0, 1); GlStateManager.disableDepth(); GlStateManager.disableCull(); GlStateManager.disableFog();
            GlStateManager.enableBlend(); GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glLoadIdentity(); GL11.glOrtho(-1, 1, -1, 1, -1, 1);
            GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glLoadIdentity();
            int glyph = texture(GL13.GL_TEXTURE0, 255,0,0,255, 0,255,0,255); GL11.glEnable(GL11.GL_TEXTURE_2D); GlStateManager.enableTexture2D();
            GL11.glMatrixMode(GL11.GL_TEXTURE); GL11.glLoadIdentity();
            int light = texture(GL13.GL_TEXTURE1, 128,64,255,255); GL11.glDisable(GL11.GL_TEXTURE_2D); GlStateManager.disableTexture2D(); GL11.glLoadIdentity();
            int reserved2 = texture(GL13.GL_TEXTURE2, 9,8,7,255);
            int reserved3 = texture(GL13.GL_TEXTURE3, 6,5,4,255);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            int pbo = GL15.glGenBuffers(); GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, pbo);
            GL15.glBufferData(GL21.GL_PIXEL_UNPACK_BUFFER, 1024, GL15.GL_STATIC_DRAW);
            for (int i = 0; i < UNPACK.length; i++) GL11.glPixelStorei(UNPACK[i], VALUES[i]);
            NameTagInstancing batch = new NameTagInstancing();
            try {
                ArgentumFogService.INSTANCE.capture();
                check(batch.available(), "name-tag capability/texture initialization"); state(pbo, reserved3, reserved2);
                int base = batch.quads(persistent, quad(), 24);
                check(base == 0 && (int)get(batch, "quadColumn") == 1, "new owner uploads previously cached glyph");
                check(batch.quads(persistent, new int[0], 0) == base && (int)get(batch, "quadColumn") == 1, "same-owner cache hit bypasses upload");
                state(pbo, reserved3, reserved2);
                int left = batch.tag(new Matrix4f().translation(-.5f, 0, 0), 0, 0, .5f, .5f, 255);
                int right = batch.tag(new Matrix4f().translation(.5f, 0, 0), 0, 0, .5f, .5f, 128);
                byte[] actual = frame(batch, new int[]{Float.floatToRawIntBits(base),Float.floatToRawIntBits(left),Float.floatToRawIntBits(base),Float.floatToRawIntBits(right)}, .1f);
                pixel(actual, 12, 32, 255, 0); pixel(actual, 20, 32, 0, 255);
                pixel(actual, 44, 32, 128, 0); pixel(actual, 52, 32, 0, 128); pixel(actual, 32, 32, 0, 0);
                state(pbo, reserved3, reserved2);

                int[] many = new int[512 * 24]; for (int i = 0; i < 512; i++) System.arraycopy(quad(), 0, many, i * 24, 24);
                int row = batch.quads(new NameTagQuadCache(), many, many.length);
                check(row == 512, "full glyph row rolls over");
                GlStateManager.setActiveTexture(GL13.GL_TEXTURE1); GlStateManager.enableTexture2D(); GlStateManager.setActiveTexture(GL13.GL_TEXTURE3);
                int tag = batch.tag(new Matrix4f(), 0, 0, .5f, .5f, 255);
                actual = frame(batch, ref(row + 511, tag), .1f); pixel(actual, 28, 32, 128, 0); pixel(actual, 36, 32, 0, 64);
                GlStateManager.setActiveTexture(GL13.GL_TEXTURE1); GlStateManager.disableTexture2D(); GlStateManager.setActiveTexture(GL13.GL_TEXTURE3);
                state(pbo, reserved3, reserved2);

                set(batch, "quadRow", 127); set(batch, "quadColumn", 512);
                check(batch.quads(new NameTagQuadCache(), quad(), 24) == -1, "full atlas falls back");
                batch.beginFrame();
                int reset = batch.quads(new NameTagQuadCache(), quad(), 24); check(reset == 0 && (int)get(batch, "generation") == 2, "full atlas generation reset");
                for (int i = 0; i < 1024; i++) batch.tag(new Matrix4f().translation(4, 4, 0), 0, 0, .5f, .5f, 255);
                tag = batch.tag(new Matrix4f(), 0, 0, .5f, .5f, 255); check(tag == 1024, "tag second row");
                actual = frame(batch, ref(reset, tag), .1f); pixel(actual, 28, 32, 255, 0); pixel(actual, 36, 32, 0, 255);
                tag = batch.tag(new Matrix4f(), 0, 0, .5f, .5f, 64); black(frame(batch, ref(reset, tag), .5f));
                black(frame(batch, new int[0], .1f)); state(pbo, reserved3, reserved2);
                var programs = (Map<?,?>)get(batch, "programs"); check(programs.size() == 4, "all four fog shader variants linked");
                for (Object program : programs.values()) {
                    int id = ((GlObject)program).handle();
                    for (String name : new String[]{"uTexture","uLightmap","uQuads","uTags"}) {
                        int expected = List.of("uTexture","uLightmap","uQuads","uTags").indexOf(name);
                        check(GL20.glGetUniformi(id, GL20.glGetUniformLocation(id, name)) == expected, "sampler " + name);
                    }
                }
                int[] allocated = ids(batch);
                try (var scope = new TerrainGlScope(); var commands = RenderDevice.INSTANCE.createCommandList()) { batch.close(commands); batch.close(commands); }
                for (int i = 0; i < allocated.length; i++) check(i < 2 ? !GL11.glIsTexture(allocated[i]) : i < 4 ? !GL15.glIsBuffer(allocated[i]) : !GL20.glIsProgram(allocated[i]), "backend resource deleted " + i);
                check(get(batch, "program") == null && get(batch, "tags") == null, "retired selected references released");
                state(pbo, reserved3, reserved2);
                System.out.println("PASS name-tag backend cycle=" + cycle + ": pixels/UV/alpha/lightmap, cache hit/new owner, glyph/tag rows, capacity reset, empty/alpha reject, samplers/fog links, unpack/cache/caller state and deletion; max texture=" + GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE));
            } finally {
                try (var scope = new TerrainGlScope(); var commands = RenderDevice.INSTANCE.createCommandList()) { batch.close(commands); }
                GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0); GL15.glDeleteBuffers(pbo);
                for (int id : new int[]{glyph,light,reserved2,reserved3}) GlStateManager.deleteTexture(id);
            }
        }
    }
}
