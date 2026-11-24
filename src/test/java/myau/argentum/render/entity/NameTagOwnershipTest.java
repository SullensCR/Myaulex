package myau.argentum.render.entity;

import java.lang.reflect.Field;
import myau.argentum.render.terrain.ArgentumWorldRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import org.joml.Matrix4f;
import org.junit.Test;

import static org.junit.Assert.*;

public class NameTagOwnershipTest {
    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static sun.misc.Unsafe unsafe() throws Exception {
        Field field = field(sun.misc.Unsafe.class, "theUnsafe");
        return (sun.misc.Unsafe) field.get(null);
    }

    private static Object get(Object target, String name) throws Exception {
        return field(target.getClass(), name).get(target);
    }

    private static final class Fixture implements AutoCloseable {
        final Field singleton;
        final Object previousMinecraft;
        final Minecraft minecraft;
        final ArgentumWorldRenderer owner = new ArgentumWorldRenderer(null);

        Fixture() throws Exception {
            this.singleton = field(Minecraft.class, "theMinecraft");
            this.previousMinecraft = this.singleton.get(null);
            this.minecraft = (Minecraft) unsafe().allocateInstance(Minecraft.class);
            RenderGlobal renderGlobal = (RenderGlobal) unsafe().allocateInstance(RenderGlobal.class);
            this.minecraft.renderGlobal = renderGlobal;
            field(RenderGlobal.class, "argentumTerrain").set(renderGlobal, this.owner);
            this.singleton.set(null, this.minecraft);
        }

        @Override public void close() throws Exception {
            this.owner.discardEntityBatch();
            this.singleton.set(null, this.previousMinecraft);
        }
    }

    private static final class GenericRenderer extends Render<Entity> {
        GenericRenderer(RenderManager manager) { super(manager); }
        @Override protected ResourceLocation getEntityTexture(Entity entity) { return null; }
        void renderLabel(Entity entity) { this.renderLivingLabel(entity, "tag", 0, 0, 0, 64); }
    }

    @Test public void unloadedOwnerAndDiscardClearNameCaptureWithoutGraphics() throws Exception {
        try (Fixture fixture = new Fixture()) {
            NameTagBatch batch = fixture.owner.getNameTagBatch();
            assertNull(NameTagBatch.active());
            assertFalse(fixture.owner.beginEntityBatch(true));
            assertNull(NameTagBatch.active());

            batch.begin(new Matrix4f(), true);
            batch.enter();
            assertSame(batch, NameTagBatch.capturing());
            fixture.owner.discardEntityBatch();

            assertNull(NameTagBatch.active());
            assertNull(NameTagBatch.capturing());
            assertEquals(0, get(batch, "depth"));
            assertNull(get(batch, "camera"));
            assertFalse(fixture.owner.beginEntityBatch(false));
            assertNull(NameTagBatch.active());
        }
    }

    @Test public void genericLabelDistanceFailureBalancesCaptureDepth() throws Exception {
        try (Fixture fixture = new Fixture()) {
            NameTagBatch batch = fixture.owner.getNameTagBatch();
            batch.begin(new Matrix4f(), true);
            GenericRenderer renderer = new GenericRenderer(
                    (RenderManager) unsafe().allocateInstance(RenderManager.class));

            try {
                renderer.renderLabel(null);
                fail("expected null entity distance failure");
            } catch (NullPointerException expected) {
                assertEquals(0, get(batch, "depth"));
            }
        }
    }
}
