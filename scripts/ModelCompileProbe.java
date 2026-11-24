package myau.argentum;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.Arrays;
import myau.platform.GlfwProbeContext;
import net.minecraft.client.model.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** Generated model geometry through the real display-list compiler; no game loop. */
public final class ModelCompileProbe {
    private static final int SIZE = 128;
    private static final RuntimeException FAILURE = new IllegalStateException("deliberate compile failure");

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static Object get(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static final class CountingUploader extends WorldVertexBufferUploader {
        int calls, vertices, failStage, failedList;
        @Override public void draw(WorldRenderer renderer) {
            calls++;
            vertices += renderer.getVertexCount();
            int stage = failStage;
            failStage = 0;
            if (stage != 0) failedList = GL11.glGetInteger(GL11.GL_LIST_INDEX);
            if (stage == 1) throw FAILURE;
            super.draw(renderer);
            if (stage == 2) throw FAILURE;
        }
        void resetCounts() { calls = vertices = 0; }
    }

    private static ModelRenderer model() {
        ModelRenderer part = new ModelRenderer(new ModelBase() {});
        part.addBox(-6, -4, -2, 7, 7, 5, .2f);
        part.mirror = true;
        part.setTextureOffset(16, 8).addBox(2, -2, -1, 4, 5, 3, .1f);
        return part;
    }

    private static int reference(ModelRenderer part) {
        int list = GLAllocation.generateDisplayLists(1);
        GL11.glNewList(list, GL11.GL_COMPILE);
        // Each standalone face retains the original per-quad begin/draw path.
        for (ModelBox box : part.cubeList) for (TexturedQuad face : box.argentum$getFaces()) {
            face.draw(Tessellator.getInstance().getWorldRenderer(), .125f);
        }
        GL11.glEndList();
        return list;
    }

    private static byte[] frame(ModelRenderer part, int list, float angle) {
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadIdentity();
        GL11.glRotatef(23, 1, 0, 0);
        GL11.glRotatef(angle, 0, 1, 0);
        if (part != null) part.render(.125f); else GL11.glCallList(list);
        ByteBuffer pixels = BufferUtils.createByteBuffer(SIZE * SIZE * 4);
        GL11.glReadPixels(0, 0, SIZE, SIZE, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        byte[] result = new byte[pixels.remaining()];
        pixels.get(result);
        check(GL11.glGetError() == 0, "frame GL error");
        return result;
    }

    private static void setup() {
        GL11.glClearColor(0, 0, 0, 1);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_LIGHT0);
        GL11.glLightfv(GL11.GL_LIGHT0, GL11.GL_POSITION, BufferUtils.createFloatBuffer(4).put(new float[]{1, 2, 3, 0}).flip());
        GL11.glEnable(GL11.GL_COLOR_MATERIAL);
        GL11.glColorMaterial(GL11.GL_FRONT_AND_BACK, GL11.GL_AMBIENT_AND_DIFFUSE);
        GL11.glColor4f(1, 1, 1, 1);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glLoadIdentity();
        GL11.glOrtho(-1.4, 1.4, -1.4, 1.4, -8, 8);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadIdentity();
    }

    private static void assertRetired(ModelRenderer part, int list) throws Exception {
        WorldRenderer buffer = Tessellator.getInstance().getWorldRenderer();
        check(!(boolean)get(part, "compiled") && (int)get(part, "displayList") == 0, "failed part remains uncompiled");
        check(!buffer.argentum$isBuilding() && buffer.getVertexCount() == 0, "owned failed buffer released");
        check(GL11.glGetInteger(GL11.GL_LIST_INDEX) == 0, "failed display list closed");
        check(list != 0 && !GL11.glIsList(list), "failed display list deleted");
        check(GL11.glGetError() == 0, "cleanup GL error");
    }

    private static void failureChecks(CountingUploader uploader) throws Exception {
        WorldRenderer buffer = Tessellator.getInstance().getWorldRenderer();
        ModelRenderer broken = model();
        int[] failedList = {0};
        ModelBox failBox = new ModelBox(broken, 0, 0, 0, 0, 0, 1, 1, 1, 0) {
            @Override public void render(WorldRenderer target, float scale) {
                check(target.argentum$isBuilding() && target.getVertexCount() == 48, "failure follows partial geometry");
                failedList[0] = GL11.glGetInteger(GL11.GL_LIST_INDEX);
                throw FAILURE;
            }
        };
        broken.cubeList.add(failBox);
        try { broken.render(.125f); throw new AssertionError("model failure not raised"); }
        catch (RuntimeException failure) { check(failure == FAILURE, "original model exception retained"); }
        assertRetired(broken, failedList[0]);
        broken.cubeList.remove(failBox);
        uploader.resetCounts();
        frame(broken, 0, 0);
        check(uploader.calls == 1, "failed model can compile again");
        GLAllocation.deleteDisplayLists((int)get(broken, "displayList"));

        for (int stage = 1; stage <= 2; stage++) {
            ModelRenderer uploadFailure = model();
            uploader.failStage = stage;
            try { uploadFailure.render(.125f); throw new AssertionError("upload failure not raised"); }
            catch (RuntimeException failure) { check(failure == FAILURE, "original uploader exception retained"); }
            assertRetired(uploadFailure, uploader.failedList);
            frame(uploadFailure, 0, 0);
            GLAllocation.deleteDisplayLists((int)get(uploadFailure, "displayList"));
        }

        ModelRenderer whileBuilding = model();
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.OLDMODEL_POSITION_TEX_NORMAL);
        TexturedQuad face = whileBuilding.cubeList.get(0).argentum$getFaces()[0];
        face.draw(buffer, .125f);
        int original = buffer.getByteBuffer().getInt(0);
        try { whileBuilding.render(.125f); throw new AssertionError("nested begin accepted"); }
        catch (IllegalStateException failure) { check(failure.getMessage().contains("Already building"), "nested begin cause retained"); }
        check(buffer.argentum$isBuilding() && buffer.getVertexCount() == 4, "caller buffer remains active and intact");
        check(buffer.getByteBuffer().getInt(0) == original, "caller vertex data retained");
        check((int)get(whileBuilding, "displayList") == 0 && GL11.glGetInteger(GL11.GL_LIST_INDEX) == 0, "nested failed list cleaned");
        Tessellator.getInstance().draw();
        frame(whileBuilding, 0, 0);
        GLAllocation.deleteDisplayLists((int)get(whileBuilding, "displayList"));
        check(GL11.glGetError() == 0, "recovery GL error");
    }

    public static void main(String[] args) throws Exception {
        try (GlfwProbeContext context = new GlfwProbeContext(SIZE, SIZE)) {
            System.out.println("GPU: " + GL11.glGetString(GL11.GL_RENDERER));
            Field field = Tessellator.class.getDeclaredField("vboUploader");
            field.setAccessible(true);
            Object previous = field.get(Tessellator.getInstance());
            CountingUploader uploader = new CountingUploader();
            field.set(Tessellator.getInstance(), uploader);
            int texture = GL11.glGenTextures();
            int oldList = 0;
            ModelRenderer part = model();
            try {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
                ByteBuffer pattern = BufferUtils.createByteBuffer(64 * 32 * 4);
                for (int y = 0; y < 32; y++) for (int x = 0; x < 64; x++) {
                    pattern.put((byte)(50 + x * 3)).put((byte)(60 + y * 5)).put((byte)(((x / 2 + y / 2) % 2 == 0) ? 240 : 40)).put((byte)255);
                }
                pattern.flip();
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, 64, 32, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pattern);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                setup();
                oldList = reference(part);
                check(uploader.calls == 12 && uploader.vertices == 48, "old two-box path uses twelve uploads");
                uploader.resetCounts();
                byte[] actual = frame(part, 0, 29);
                check(uploader.calls == 1 && uploader.vertices == 48, "batched two-box compilation uses one upload");
                check(Arrays.equals(actual, frame(null, oldList, 29)), "patterned lit reference pixels differ");
                uploader.resetCounts();
                for (float angle : new float[]{0, 87, 151}) {
                    check(Arrays.equals(frame(part, 0, angle), frame(null, oldList, angle)), "pixel parity at angle " + angle);
                }
                check(uploader.calls == 0, "cached render has no compilation upload");
                int visible = 0;
                for (int p = 0; p < actual.length; p += 4) if ((actual[p] | actual[p + 1] | actual[p + 2]) != 0) visible++;
                check(visible > 500, "nonempty model comparison: " + visible);

                TexturedQuad face = part.cubeList.get(0).argentum$getFaces()[0];
                face.draw(Tessellator.getInstance().getWorldRenderer(), .125f);
                check(uploader.calls == 1, "standalone quad submits once");
                WorldRenderer buffer = Tessellator.getInstance().getWorldRenderer();
                buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.OLDMODEL_POSITION_TEX_NORMAL);
                face.draw(buffer, .125f);
                face.draw(buffer, .125f);
                check(uploader.calls == 1 && buffer.getVertexCount() == 8 && buffer.argentum$isBuilding(), "caller-owned quads defer upload");
                Tessellator.getInstance().draw();
                check(uploader.calls == 2 && !buffer.argentum$isBuilding(), "caller finishes its own batch");
                failureChecks(uploader);
                System.out.println("PASS: 12 -> 1 compile uploads, 48 vertices, cached 0; exact patterned/lit RGBA parity at four angles (" + visible + " pixels); standalone/caller ownership and model/uploader failure cleanup/recovery");
            } finally {
                field.set(Tessellator.getInstance(), previous);
                if (oldList != 0) GLAllocation.deleteDisplayLists(oldList);
                int list = (int)get(part, "displayList");
                if (list != 0) GLAllocation.deleteDisplayLists(list);
                GL11.glDeleteTextures(texture);
            }
        }
    }
}
