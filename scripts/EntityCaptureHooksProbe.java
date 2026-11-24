package myau.argentum.render.entity.instancing;

import myau.argentum.render.terrain.ArgentumWorldRenderer;
import myau.platform.GlfwProbeContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** Verifies direct capture hooks; intentionally does not qualify entity drawing. */
public final class EntityCaptureHooksProbe {
    private static Object get(Object object, Class<?> type, String name) throws Exception {
        var field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    private static void set(Object object, Class<?> type, String name, Object value) throws Exception {
        var field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static Matrix4f actualMatrix(int name) {
        var data = BufferUtils.createFloatBuffer(16);
        GL11.glGetFloatv(name, data);
        return new Matrix4f(data);
    }

    private static void matrix(Matrix4fc expected, Matrix4fc actual, String message) {
        check(new Matrix4f(expected).equals(actual, 0.00001f), message + ": " + actual);
    }

    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        try (var context = new GlfwProbeContext(32, 32)) {
            var field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            var unsafe = (sun.misc.Unsafe) field.get(null);
            var previous = Minecraft.getMinecraft();
            var client = (Minecraft) unsafe.allocateInstance(Minecraft.class);
            client.gameSettings = new net.minecraft.client.settings.GameSettings();
            var global = (RenderGlobal) unsafe.allocateInstance(RenderGlobal.class);
            client.renderGlobal = global;
            var owner = new ArgentumWorldRenderer(client);
            set(global, RenderGlobal.class, "argentumTerrain", owner);
            set(null, Minecraft.class, "theMinecraft", client);
            var backend = owner.getModelInstancer();
            var instancing = owner.getEntityInstancing();
            var textures = new TextureManager(null);
            var resource = new ResourceLocation("probe:capture-hooks");
            var texture = new DynamicTexture(1, 1);
            try {
                textures.loadTexture(resource, texture);
                GlStateManager.matrixMode(GL11.GL_MODELVIEW);
                GlStateManager.loadIdentity();
                GlStateManager.color(1, 1, 1, 1);
                // Only the CPU queue is activated: this probe tests hooks, not shaders or batch setup.
                set(backend, ModelInstancer.class, "batchActive", true);
                for (boolean preserve : new boolean[]{false, true}) {
                    try (var capture = instancing.beginEntity(new EntityArmorStand(null), new ModelBase(){},
                            resource, false, preserve, 0, 0, 0, 0, 0, 0)) {
                        check(capture != null && EntityCapture.current() == capture, "production current capture lookup");
                        GlStateManager.pushMatrix();
                        GlStateManager.translate(1f, 2f, 3f);
                        GlStateManager.translate(0.25d, 0.5d, 0.75d);
                        GlStateManager.rotate(30, 0, 2, 0);
                        GlStateManager.scale(2f, 3f, 4f);
                        GlStateManager.scale(0.5d, 0.25d, 0.125d);
                        var expected = new Matrix4f().translation(1.25f, 2.5f, 3.75f)
                                .rotateY((float) Math.toRadians(30)).scale(2, 3, 4).scale(.5f, .25f, .125f);
                        matrix(expected, (Matrix4fc) get(capture, EntityCapture.class, "matrices"), "one captured transform per overload");
                        matrix(preserve ? expected : new Matrix4f(), actualMatrix(GL11.GL_MODELVIEW_MATRIX), "fixed-function suppression/preservation");
                        GlStateManager.popMatrix();
                        matrix(new Matrix4f(), (Matrix4fc) get(capture, EntityCapture.class, "matrices"), "capture stack pop");
                        matrix(new Matrix4f(), actualMatrix(GL11.GL_MODELVIEW_MATRIX), "driver stack pop");
                        capture.setColor(0, 0, 0, 0);
                        GlStateManager.color(1, 1, 1);
                        check(new Vector4f(1).equals((Vector4f) get(capture, EntityCapture.class, "color")), "cached three-component color reaches capture");
                        GlStateManager.color(.2f, .3f, .4f, .5f);
                        var color = new Vector4f();
                        GlStateManager.getCachedColor(color);
                        check(color.equals((Vector4f) get(capture, EntityCapture.class, "color")), "four-component color agrees with cache");
                        GlStateManager.color(1, 1, 1, 1);
                        textures.bindTexture(resource);
                        capture.setTexture(null);
                        textures.bindTexture(resource);
                        check(resource.equals(get(capture, EntityCapture.class, "boundTexture")), "repeated texture selection reaches capture");
                        check(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D) == texture.getGlTextureId(), "actual texture bound");
                        GlStateManager.matrixMode(GL11.GL_TEXTURE);
                        GlStateManager.pushMatrix();
                        GlStateManager.translate(3f, 4f, 0f);
                        matrix(new Matrix4f().translation(3, 4, 0), (Matrix4fc) get(capture, EntityCapture.class, "textureMatrices"), "texture transform tracked separately");
                        GlStateManager.loadIdentity();
                        matrix(new Matrix4f(), (Matrix4fc) get(capture, EntityCapture.class, "textureMatrices"), "texture load identity");
                        GlStateManager.popMatrix();
                        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
                    }
                    check(EntityCapture.current() == null, "capture released");
                }
                instancing.discardBatch();
                GlStateManager.translate(7f, 8f, 9f);
                matrix(new Matrix4f().translation(7, 8, 9), actualMatrix(GL11.GL_MODELVIEW_MATRIX), "ordinary inactive path");
                GlStateManager.loadIdentity();
                int deleted = texture.getGlTextureId();
                textures.deleteTexture(resource);
                check(textures.getTexture(resource) == null, "closed texture removed from lookup");
                check(!GL11.glIsTexture(deleted), "closed texture GPU allocation deleted");
                textures.deleteTexture(resource);
                check(GL11.glGetError() == GL11.GL_NO_ERROR, "GL error");
                System.out.println("Capture hooks passed: float/double transforms, fixed-function modes, color cache, texture binding, texture matrices, release, inactive fallback and closed texture eviction");
            } finally {
                instancing.discardBatch();
                backend.close(null);
                texture.deleteGlTexture();
                set(null, Minecraft.class, "theMinecraft", previous);
            }
        }
    }
}
