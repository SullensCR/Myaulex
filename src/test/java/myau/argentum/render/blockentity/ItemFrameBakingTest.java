package myau.argentum.render.blockentity;

import myau.argentum.render.terrain.RenderPassConfigurationBuilder;
import myau.argentum.render.terrain.compile.PrimitiveBuiltRenderSectionData;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.entity.item.EntityItemFrame;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import org.embeddedt.embeddium.impl.model.quad.properties.ModelQuadFacing;
import org.embeddedt.embeddium.impl.render.chunk.compile.ChunkBuildBuffers;
import org.embeddedt.embeddium.impl.render.chunk.terrain.material.Material;
import org.embeddedt.embeddium.impl.render.chunk.vertex.format.impl.CompactChunkVertex;
import org.junit.BeforeClass;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class ItemFrameBakingTest {
    @BeforeClass public static void bootstrap() { net.minecraft.init.Bootstrap.register(); }

    @Test public void frameItemAndMapBakeIntoTheirOwnPassesAndRetainSuppression() throws Exception {
        try (BlockEntityBakerTest.Fixture fixture = new BlockEntityBakerTest.Fixture()) {
            EntityItemFrame entity = new EntityItemFrame(fixture.world);
            BakedTextureRegion mapRegion = new BakedTextureRegion(.5F, .5F, .25F, .25F, new int[1], 1, 1);
            SlotSheet.Entry map = entry(mapRegion);
            BakedBlockEntitySnapshot.Frame frame = new BakedBlockEntitySnapshot.Frame(entity, 123L, 0.0F, 3,
                    model(), model(), new int[]{0xFF0000}, map, true);
            BakedBlockEntitySnapshot.Value value = new BakedBlockEntitySnapshot.Value(
                    new BakedBlockEntitySnapshot.Position(8, 8, 8), Blocks.stone.getDefaultState(),
                    net.minecraft.client.renderer.tileentity.RenderItemFrame.class, frame);
            BakedBlockEntitySnapshot snapshot = BakedBlockEntitySnapshot.create(value, List.of(map));
            var config = RenderPassConfigurationBuilder.build(new CompactChunkVertex(), true, 0, true);
            PrimitiveBuiltRenderSectionData data = new PrimitiveBuiltRenderSectionData();
            ChunkBuildBuffers buffers = new ChunkBuildBuffers(config);
            try {
                buffers.init(data, 0);
                BlockEntityBaker baker = new BlockEntityBaker(Map.of(), false);
                assertTrue(baker.bakeFrame(snapshot, fixture.context, buffers, data, 0, 0, 0));
                Material cutout = config.getMaterialForRenderType(net.minecraft.util.EnumWorldBlockLayer.CUTOUT);
                Material decal = config.getMaterialForRenderType(RenderPassConfigurationBuilder.DECAL);
                assertEquals(8, count(buffers, cutout));
                assertEquals(4, count(buffers, decal));
                assertTrue("map quad uses the uploaded slot", uvIn(bytes(buffers, decal), mapRegion));
                assertBounds(bytes(buffers, cutout), 7.4F, 9.6F);
                assertTrue("flat item is tinted red", hasRedTint(bytes(buffers, cutout)));
            } catch (RuntimeException | Error failure) {
                snapshot.close();
                throw failure;
            } finally {
                buffers.destroy();
            }
            data.retain(snapshot);
            data.bake();
            data.adopt();
            assertEquals(123L, ((myau.argentum.ext.ItemFrameEntityExtension) entity).argentum$getBakedFrame());
            ((myau.argentum.ext.ItemFrameEntityExtension) entity).argentum$setBakedFrame(456L);
            data.close();
            assertEquals("a newer owner's state is left alone", 456L,
                    ((myau.argentum.ext.ItemFrameEntityExtension) entity).argentum$getBakedFrame());
            ((myau.argentum.ext.ItemFrameEntityExtension) entity).argentum$setBakedFrame(0L);
        }
    }

    @Test public void missingItemStillBakesTheFrameAndReportsNoItemSuppression() throws Exception {
        try (BlockEntityBakerTest.Fixture fixture = new BlockEntityBakerTest.Fixture()) {
            EntityItemFrame entity = new EntityItemFrame(fixture.world);
            BakedBlockEntitySnapshot.Frame frame = new BakedBlockEntitySnapshot.Frame(entity, 7L, 90.0F, 0,
                    model(), null, null, null, false);
            BakedBlockEntitySnapshot.Value value = new BakedBlockEntitySnapshot.Value(
                    new BakedBlockEntitySnapshot.Position(8, 8, 8), Blocks.stone.getDefaultState(),
                    net.minecraft.client.renderer.tileentity.RenderItemFrame.class, frame);
            BakedBlockEntitySnapshot snapshot = BakedBlockEntitySnapshot.create(value, List.of());
            var config = RenderPassConfigurationBuilder.build(new CompactChunkVertex(), true, 0, true);
            PrimitiveBuiltRenderSectionData data = new PrimitiveBuiltRenderSectionData();
            ChunkBuildBuffers buffers = new ChunkBuildBuffers(config);
            try {
                buffers.init(data, 0);
                BlockEntityBaker baker = new BlockEntityBaker(Map.of(), false);
                assertTrue(baker.bakeFrame(snapshot, fixture.context, buffers, data, 0, 0, 0));
                assertEquals(4, count(buffers, config.getMaterialForRenderType(net.minecraft.util.EnumWorldBlockLayer.CUTOUT)));
                assertEquals(0, count(buffers, config.getMaterialForRenderType(RenderPassConfigurationBuilder.DECAL)));
            } catch (RuntimeException | Error failure) {
                snapshot.close();
                throw failure;
            } finally {
                buffers.destroy();
            }
            data.retain(snapshot);
            data.bake();
            data.adopt();
            assertEquals(7L, ((myau.argentum.ext.ItemFrameEntityExtension) entity).argentum$getBakedFrame());
            data.close();
        }
    }

    @Test public void staleSectionCloseKeepsNewerOwnerSuppression() throws Exception {
        try (BlockEntityBakerTest.Fixture fixture = new BlockEntityBakerTest.Fixture()) {
            EntityItemFrame entity = new EntityItemFrame(fixture.world);
            entity.facingDirection = EnumFacing.NORTH;
            long state = BakedItemFrames.key(entity);

            PrimitiveBuiltRenderSectionData first = new PrimitiveBuiltRenderSectionData();
            first.retainFrame(entity, state);
            first.bake();
            first.adopt();

            PrimitiveBuiltRenderSectionData second = new PrimitiveBuiltRenderSectionData();
            second.retainFrame(entity, state);
            second.bake();
            second.adopt();
            try {
                assertTrue(BakedItemFrames.fullyBaked(entity));
                first.close();
                assertTrue("stale section close must keep the newer owner installed", BakedItemFrames.fullyBaked(entity));
            } finally {
                first.close();
                second.close();
            }
            assertFalse("last owner retirement clears suppression", BakedItemFrames.fullyBaked(entity));
        }
    }

    @Test public void namedItemStaysInTheEntityPassEvenIfItsGeometryIsBaked() {
        try (BlockEntityBakerTest.Fixture fixture = new BlockEntityBakerTest.Fixture()) {
            EntityItemFrame entity = new EntityItemFrame(fixture.world);
            entity.facingDirection = EnumFacing.NORTH;
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(net.minecraft.init.Items.paper);
            stack.setStackDisplayName("label");
            entity.setDisplayedItem(stack);
            long key = BakedItemFrames.key(entity);
            ((myau.argentum.ext.ItemFrameEntityExtension) entity).argentum$setBakedFrame(key | 1L << 61);
            assertTrue(BakedItemFrames.frameBaked(entity));
            assertTrue(BakedItemFrames.itemBaked(entity));
            assertFalse("the native name pass still needs the entity", BakedItemFrames.fullyBaked(entity));
        }
    }

    @Test public void inPlaceDisplayNameChangeKeepsRetainedComponentsAndSchedulesRebuild() throws Exception {
        try (BlockEntityBakerTest.Fixture fixture = new BlockEntityBakerTest.Fixture()) {
            EntityItemFrame entity = new EntityItemFrame(fixture.world, new net.minecraft.util.BlockPos(4, 4, 4), EnumFacing.SOUTH);
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(net.minecraft.init.Items.paper);
            entity.setDisplayedItem(stack);
            long state = BakedItemFrames.key(entity) | 1L << 61;
            ((myau.argentum.ext.ItemFrameEntityExtension) entity).argentum$setBakedFrame(state);
            int[] rebuilds = {0};
            var listener = (net.minecraft.world.IWorldAccess) java.lang.reflect.Proxy.newProxyInstance(
                    ItemFrameBakingTest.class.getClassLoader(), new Class<?>[]{net.minecraft.world.IWorldAccess.class},
                    (proxy, method, args) -> {
                        if (method.getDeclaringClass() == Object.class) return switch (method.getName()) {
                            case "equals" -> proxy == args[0];
                            case "hashCode" -> System.identityHashCode(proxy);
                            default -> "frame rebuild observer";
                        };
                        if (method.getName().equals("markBlockRangeForRenderUpdate")) rebuilds[0]++;
                        return null;
                    });
            fixture.world.addWorldAccess(listener);
            try {
                entity.getDisplayedItem().setStackDisplayName("label");
                BakedItemFrames.validateItemName(entity);
                assertTrue("the unchanged frame geometry stays suppressed", BakedItemFrames.frameBaked(entity));
                assertTrue("the unchanged item geometry stays suppressed", BakedItemFrames.itemBaked(entity));
                assertFalse("the entity remains for its native label", BakedItemFrames.fullyBaked(entity));
                assertEquals("the name-only bakeability change rebuilds the wall section", 1, rebuilds[0]);
                BakedItemFrames.validateItemName(entity);
                assertEquals("repeated validation does not schedule duplicate work", 1, rebuilds[0]);
            } finally {
                fixture.world.removeWorldAccess(listener);
                ((myau.argentum.ext.ItemFrameEntityExtension) entity).argentum$setBakedFrame(0L);
            }
        }
    }

    @Test public void animatedItemSpritesFallBackToTheNativeItemPath() throws Exception {
        var constructor = TextureAtlasSprite.class.getDeclaredConstructor(String.class);
        constructor.setAccessible(true);
        TextureAtlasSprite animated = constructor.newInstance("items/animated");
        var field = TextureAtlasSprite.class.getDeclaredField("animationMetadata");
        field.setAccessible(true);
        field.set(animated, new net.minecraft.client.resources.data.AnimationMetadataSection(
                List.of(new net.minecraft.client.resources.data.AnimationFrame(0, 1)), 16, 16, 1, false));
        int[] data = new int[7 * 4];
        IBakedModel animatedModel = new IBakedModel() {
            private final List<BakedQuad> quads = List.of(new BakedQuad(data, 0, EnumFacing.UP, animated));
            @Override public List<BakedQuad> getFaceQuads(EnumFacing facing) { return facing == EnumFacing.UP ? quads : Collections.emptyList(); }
            @Override public List<BakedQuad> getGeneralQuads() { return Collections.emptyList(); }
            @Override public boolean isAmbientOcclusion() { return false; }
            @Override public boolean isGui3d() { return false; }
            @Override public boolean isBuiltInRenderer() { return false; }
            @Override public TextureAtlasSprite getParticleTexture() { return null; }
            @Override public ItemCameraTransforms getItemCameraTransforms() { return ItemCameraTransforms.DEFAULT; }
        };
        assertNull("an animated sprite cannot be frozen into the frame's static item geometry",
                BakedItemFrames.tints(new net.minecraft.item.ItemStack(net.minecraft.init.Items.paper), animatedModel));
    }

    @Test public void horizontalItemLightingIgnoresFrameYaw() throws Exception {
        try (BlockEntityBakerTest.Fixture fixture = new BlockEntityBakerTest.Fixture()) {
            int[] north = itemColors(fixture, 0.0F);
            int[] east = itemColors(fixture, 90.0F);
            assertNotEquals("the horizontal face exercises standard item lighting", 0xFFFFFFFF, north[0]);
            assertArrayEquals("frame yaw positions lights but does not rotate the item normal", north, east);
        }
    }

    @Test public void emptyFrameSuppressionRequiresTheCurrentFacingRotationAndItemKey() {
        try (BlockEntityBakerTest.Fixture fixture = new BlockEntityBakerTest.Fixture()) {
            EntityItemFrame entity = new EntityItemFrame(fixture.world);
            entity.facingDirection = EnumFacing.NORTH;
            assertFalse(BakedItemFrames.fullyBaked(entity));
            long key = BakedItemFrames.key(entity);
            ((myau.argentum.ext.ItemFrameEntityExtension) entity).argentum$setBakedFrame(key);
            assertTrue(BakedItemFrames.frameBaked(entity));
            assertFalse(BakedItemFrames.itemBaked(entity));
            assertTrue("an empty baked frame can leave the entity pass", BakedItemFrames.fullyBaked(entity));
            entity.setItemRotation(1);
            assertFalse("rotation changes invalidate the installed state", BakedItemFrames.frameBaked(entity));
        }
    }

    private static IBakedModel model() {
        return model(EnumFacing.UP);
    }

    private static IBakedModel model(EnumFacing face) {
        return new IBakedModel() {
            private final List<BakedQuad> quads = List.of(quad(face));
            @Override public List<BakedQuad> getFaceQuads(EnumFacing facing) { return facing == face ? quads : Collections.emptyList(); }
            @Override public List<BakedQuad> getGeneralQuads() { return Collections.emptyList(); }
            @Override public boolean isAmbientOcclusion() { return false; }
            @Override public boolean isGui3d() { return false; }
            @Override public boolean isBuiltInRenderer() { return false; }
            @Override public TextureAtlasSprite getParticleTexture() { return null; }
            @Override public ItemCameraTransforms getItemCameraTransforms() { return ItemCameraTransforms.DEFAULT; }
        };
    }

    private static int[] itemColors(BlockEntityBakerTest.Fixture fixture, float yaw) throws Exception {
        EntityItemFrame entity = new EntityItemFrame(fixture.world);
        BakedBlockEntitySnapshot.Frame frame = new BakedBlockEntitySnapshot.Frame(entity, 19L, yaw, 0,
                model(), model(EnumFacing.EAST), null, null, false);
        BakedBlockEntitySnapshot.Value value = new BakedBlockEntitySnapshot.Value(
                new BakedBlockEntitySnapshot.Position(8, 8, 8), Blocks.stone.getDefaultState(),
                net.minecraft.client.renderer.tileentity.RenderItemFrame.class, frame);
        BakedBlockEntitySnapshot snapshot = BakedBlockEntitySnapshot.create(value, List.of());
        var config = RenderPassConfigurationBuilder.build(new CompactChunkVertex(), true, 0, true);
        PrimitiveBuiltRenderSectionData data = new PrimitiveBuiltRenderSectionData();
        ChunkBuildBuffers buffers = new ChunkBuildBuffers(config);
        boolean retained = false;
        try {
            buffers.init(data, 0);
            assertTrue(new BlockEntityBaker(Map.of(), false).bakeFrame(snapshot, fixture.context, buffers, data, 0, 0, 0));
            byte[] baked = bytes(buffers, config.getMaterialForRenderType(net.minecraft.util.EnumWorldBlockLayer.CUTOUT));
            ByteBuffer buffer = ByteBuffer.wrap(baked).order(ByteOrder.nativeOrder());
            int[] colors = new int[4];
            for (int vertex = 0; vertex < colors.length; vertex++) colors[vertex] = buffer.getInt((vertex + 4) * 24 + 8);
            data.retain(snapshot);
            retained = true;
            data.bake();
            data.adopt();
            return colors;
        } finally {
            buffers.destroy();
            if (retained) data.close(); else snapshot.close();
        }
    }

    private static BakedQuad quad() {
        return quad(EnumFacing.UP);
    }

    private static BakedQuad quad(EnumFacing face) {
        int[] data = new int[7 * 4];
        float[][] corners = { {0, 0, 0, 0, 0}, {1, 0, 0, 1, 0}, {1, 0, 1, 1, 1}, {0, 0, 1, 0, 1} };
        for (int i = 0; i < 4; i++) {
            int at = i * 7;
            data[at] = Float.floatToRawIntBits(corners[i][0]);
            data[at + 1] = Float.floatToRawIntBits(corners[i][1]);
            data[at + 2] = Float.floatToRawIntBits(corners[i][2]);
            data[at + 3] = -1;
            data[at + 4] = Float.floatToRawIntBits(corners[i][3]);
            data[at + 5] = Float.floatToRawIntBits(corners[i][4]);
            data[at + 6] = 0;
        }
        return new BakedQuad(data, 0, face);
    }

    private static SlotSheet.Entry entry(BakedTextureRegion region) throws Exception {
        Constructor<SlotSheet.Entry> constructor = SlotSheet.Entry.class.getDeclaredConstructor(
                ResourceLocation.class, BakedTextureRegion.class, int.class, int.class);
        constructor.setAccessible(true);
        return constructor.newInstance(new ResourceLocation("test", "map"), region, 0, 0);
    }

    private static int count(ChunkBuildBuffers buffers, Material material) {
        return buffers.getBuilderPasses().contains(material.pass)
                ? buffers.get(material).getVertexBuffer(ModelQuadFacing.UNASSIGNED).count() : 0;
    }

    private static byte[] bytes(ChunkBuildBuffers buffers, Material material) {
        ByteBuffer source = buffers.get(material).getVertexBuffer(ModelQuadFacing.UNASSIGNED).slice().duplicate();
        byte[] result = new byte[source.remaining()];
        source.get(result);
        return result;
    }

    private static boolean uvIn(byte[] bytes, BakedTextureRegion region) {
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder());
        for (int i = 0; i < bytes.length / 24; i++) {
            float u = Short.toUnsignedInt(buffer.getShort(i * 24 + 12)) / 32768F;
            float v = Short.toUnsignedInt(buffer.getShort(i * 24 + 14)) / 32768F;
            if (u >= region.u() && u <= region.u() + region.width()
                    && v >= region.v() && v <= region.v() + region.height()) return true;
        }
        return false;
    }

    private static void assertBounds(byte[] bytes, float lo, float hi) {
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder());
        for (int i = 0; i < bytes.length / 24; i++)
            for (int axis = 0; axis < 3; axis++) {
                int high = Short.toUnsignedInt(buffer.getShort(i * 24 + axis * 2));
                int low = (Short.toUnsignedInt(buffer.getShort(i * 24 + 6)) >> (axis * 5)) & 31;
                float value = CompactChunkVertex.decodePosition((high << 5) | low);
                assertTrue("axis " + axis + " vertex " + i + " = " + value, value >= lo && value <= hi);
            }
    }

    private static boolean hasRedTint(byte[] bytes) {
        for (int i = 0; i < bytes.length / 24; i++) {
            int at = i * 24 + 8;
            int red = bytes[at] & 255, green = bytes[at + 1] & 255, blue = bytes[at + 2] & 255;
            if (red > green + 40 && red > blue + 40) return true;
        }
        return false;
    }
}
