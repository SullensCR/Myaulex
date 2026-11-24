package myau.argentum.render.entity;

import java.lang.reflect.Field;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.List;
import myau.argentum.render.terrain.ArgentumWorldRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.joml.Matrix4f;
import org.junit.Test;
import org.lwjgl.opengl.GL11;

import static org.junit.Assert.*;

public class NameTagPlatformHooksTest {
    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Object get(Object target, String name) throws Exception {
        return field(target.getClass(), name).get(target);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        field(target.getClass(), name).set(target, value);
    }

    private static sun.misc.Unsafe unsafe() throws Exception {
        Field field = field(sun.misc.Unsafe.class, "theUnsafe");
        return (sun.misc.Unsafe) field.get(null);
    }

    private static void quad(WorldRenderer buffer) {
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        buffer.pos(1, 2, 3).color(255, 0, 0, 255).endVertex();
        buffer.pos(2, 2, 3).color(255, 0, 0, 255).endVertex();
        buffer.pos(2, 3, 3).color(255, 0, 0, 255).endVertex();
        buffer.pos(1, 3, 3).color(255, 0, 0, 255).endVertex();
    }

    private static final class Fixture implements AutoCloseable {
        final Field singleton;
        final Object previousMinecraft;
        final Object previousBuffer;
        final Field activeTexture;
        final int previousActiveTexture;
        final Object lightingState;
        final Field currentState;
        final boolean previousLighting;
        final Object textureZeroState;
        final boolean previousTextureZero;
        final Field defaultTexture;
        final int previousDefaultTexture;
        final Minecraft minecraft;
        final RenderGlobal renderGlobal;
        final ArgentumWorldRenderer owner = new ArgentumWorldRenderer(null);
        final Tessellator tessellator = Tessellator.getInstance();
        final WorldRenderer source = new WorldRenderer(256);

        Fixture() throws Exception {
            this.singleton = field(Minecraft.class, "theMinecraft");
            this.previousMinecraft = this.singleton.get(null);
            this.minecraft = (Minecraft) unsafe().allocateInstance(Minecraft.class);
            this.renderGlobal = (RenderGlobal) unsafe().allocateInstance(RenderGlobal.class);
            this.minecraft.renderGlobal = this.renderGlobal;
            set(this.renderGlobal, "argentumTerrain", this.owner);
            this.singleton.set(null, this.minecraft);

            Field tessBuffer = field(Tessellator.class, "worldRenderer");
            this.previousBuffer = tessBuffer.get(this.tessellator);
            tessBuffer.set(this.tessellator, this.source);

            this.activeTexture = field(GlStateManager.class, "activeTextureUnit");
            this.previousActiveTexture = this.activeTexture.getInt(null);
            this.activeTexture.setInt(null, 0);
            this.defaultTexture = field(OpenGlHelper.class, "defaultTexUnit");
            this.previousDefaultTexture = this.defaultTexture.getInt(null);
            this.defaultTexture.setInt(null, org.lwjgl.opengl.GL13.GL_TEXTURE0);
            this.lightingState = field(GlStateManager.class, "lightingState").get(null);
            this.currentState = field(this.lightingState.getClass(), "currentState");
            this.previousLighting = this.currentState.getBoolean(this.lightingState);
            this.currentState.setBoolean(this.lightingState, false);
            Object[] textureStates = (Object[]) field(GlStateManager.class, "textureState").get(null);
            this.textureZeroState = get(textureStates[0], "texture2DState");
            this.previousTextureZero = this.currentState.getBoolean(this.textureZeroState);
            this.currentState.setBoolean(this.textureZeroState, false);
        }

        @Override public void close() throws Exception {
            this.owner.getNameTagBatch().discard();
            field(Tessellator.class, "worldRenderer").set(this.tessellator, this.previousBuffer);
            this.singleton.set(null, this.previousMinecraft);
            this.currentState.setBoolean(this.lightingState, this.previousLighting);
            this.currentState.setBoolean(this.textureZeroState, this.previousTextureZero);
            this.activeTexture.setInt(null, this.previousActiveTexture);
            this.defaultTexture.setInt(null, this.previousDefaultTexture);
        }
    }

    @Test public void tessellatorDrawTransfersAcceptedQuadToNameTagBatch() throws Exception {
        try (Fixture fixture = new Fixture()) {
            NameTagBatch batch = fixture.owner.getNameTagBatch();
            batch.begin(new Matrix4f(), true);
            batch.enter();
            batch.translate(10, 20, 30);
            batch.setLight(12, 34);
            quad(fixture.source);

            fixture.tessellator.draw();

            assertFalse(fixture.source.argentum$isBuilding());
            assertEquals(0, fixture.source.getVertexCount());
            List<?> passes = (List<?>) get(batch, "passes");
            assertEquals(1, get(batch, "passCount"));
            WorldRenderer captured = (WorldRenderer) get(passes.get(0), "buffer");
            assertEquals(4, captured.getVertexCount());
            IntBuffer data = captured.argentum$rawIntBuffer();
            assertEquals(11, Float.intBitsToFloat(data.get(0)), 0);
            assertEquals(22, Float.intBitsToFloat(data.get(1)), 0);
            assertEquals(33, Float.intBitsToFloat(data.get(2)), 0);
            assertEquals(ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0xFF0000FF : 0xFFFF0000, data.get(5));
            assertEquals(ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 12 | 34 << 16 : 34 | 12 << 16, data.get(6));
        }
    }

    @Test public void unsupportedEmptyDrawFallsThroughAndKeepsCaptureScope() throws Exception {
        try (Fixture fixture = new Fixture()) {
            NameTagBatch batch = fixture.owner.getNameTagBatch();
            batch.begin(new Matrix4f(), true);
            batch.enter();
            fixture.source.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);

            fixture.tessellator.draw();

            assertFalse(fixture.source.argentum$isBuilding());
            assertEquals(0, fixture.source.getVertexCount());
            assertSame(batch, NameTagBatch.capturing());
            assertEquals(0, get(batch, "passCount"));
        }
    }
}
