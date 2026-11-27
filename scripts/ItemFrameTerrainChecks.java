package myau.argentum.render.terrain.compile.pipeline;

import java.awt.image.BufferedImage;
import java.util.*;
import myau.argentum.ext.ItemFrameEntityExtension;
import myau.argentum.render.blockentity.*;
import myau.argentum.render.terrain.TerrainBuildOwnership;
import myau.argentum.render.terrain.compile.PrimitiveBuiltRenderSectionData;
import myau.config.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.renderer.tileentity.RenderItemFrame;
import net.minecraft.client.resources.model.*;
import net.minecraft.client.resources.data.*;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.entity.item.EntityItemFrame;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.*;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.storage.MapData;
import org.embeddedt.embeddium.impl.common.util.NativeBuffer;
import org.embeddedt.embeddium.impl.render.chunk.map.ChunkStatus;
import org.lwjgl.opengl.GL11;
import static myau.argentum.render.terrain.compile.pipeline.SkullTerrainProbe.*;

final class ItemFrameTerrainChecks {
    private static final ModelResourceLocation NORMAL = new ModelResourceLocation("item_frame", "normal");
    private static final ModelResourceLocation MAP = new ModelResourceLocation("item_frame", "map");
    private static final ModelResourceLocation PAPER = new ModelResourceLocation("paper", "inventory");
    private static final ModelResourceLocation APPLE = new ModelResourceLocation("apple", "inventory");
    private static final ModelResourceLocation COMPASS = new ModelResourceLocation("compass", "inventory");

    private static final class WatchingRenderer extends RenderItemFrame {
        int calls;
        WatchingRenderer(RenderManager manager, RenderItem items) { super(manager, items); }
        @Override public void doRender(EntityItemFrame frame, double x, double y, double z, float yaw, float ticks) {
            this.calls++;
            super.doRender(frame, x, y, z, yaw, ticks);
        }
    }

    private static final class Context {
        final CpuMeshingTest.Fixture fixture;
        final Minecraft mc;
        final RenderGlobal global;
        final RenderGlobal nativeGlobal;
        final EntityArmorStand camera;
        final long baseline;
        final ModelManager models;
        final RenderItem items;
        final RenderManager manager;
        final RenderItemFrame nativeRenderer;
        final IBakedModel frameModel;
        final IBakedModel mapFrameModel;
        final IBakedModel paperModel;
        final IBakedModel appleModel;
        final IBakedModel animatedModel;
        final IBakedModel customModel;
        final IBakedModel missingModel;
        WorldClient world;
        EntityItemFrame frame;
        EnumFacing frameFacing = EnumFacing.SOUTH;
        int number = 20000;
        int comparisons;

        Context(CpuMeshingTest.Fixture fixture, Minecraft mc, RenderGlobal global, EntityArmorStand camera, long baseline) throws Exception {
            this.fixture = fixture;
            this.mc = mc;
            this.global = global;
            this.camera = camera;
            this.baseline = baseline;
            this.world = fixture.world;
            this.models = new ModelManager(mc.getTextureMapBlocks());
            TextureAtlasSprite sprite = mc.getTextureMapBlocks().getAtlasSprite("minecraft:test");
            TextureAtlasSprite itemSprite = mc.getTextureMapBlocks().getAtlasSprite("minecraft:item");
            TextureAtlasSprite animated = animatedSprite();
            ItemTransformVec3f fixed = new ItemTransformVec3f(new myau.platform.math.Vector3f(),
                    new myau.platform.math.Vector3f(0, 0, .5F), new myau.platform.math.Vector3f(1, 1, 1));
            ItemCameraTransforms transforms = new ItemCameraTransforms(ItemCameraTransforms.DEFAULT) {
                @Override public ItemTransformVec3f getTransform(TransformType type) { return type == TransformType.FIXED ? fixed : super.getTransform(type); }
            };
            this.frameModel = CpuMeshingTest.model(sprite, false, false, 0, 16);
            this.mapFrameModel = CpuMeshingTest.model(sprite, false, false, 1, 15);
            this.paperModel = itemModel(itemSprite, false, false, transforms);
            this.appleModel = itemModel(itemSprite, true, false, transforms);
            this.animatedModel = itemModel(animated, false, false, transforms);
            this.customModel = itemModel(itemSprite, false, true, transforms);
            this.missingModel = CpuMeshingTest.model(sprite, false, false, 3, 13);
            populate();
            this.items = new RenderItem(mc.getTextureManager(), this.models);
            register(this.items, Items.paper, PAPER);
            register(this.items, Items.apple, APPLE);
            register(this.items, Items.compass, COMPASS);
            register(this.items, Items.dye, APPLE);
            this.manager = new RenderManager(mc.getTextureManager(), this.items);
            this.manager.setRenderShadow(false);
            this.nativeRenderer = (RenderItemFrame) this.manager.<EntityItemFrame>getEntityRenderObject(new EntityItemFrame(this.world));
            set(mc, Minecraft.class, "renderItem", this.items);
            set(mc, Minecraft.class, "renderManager", this.manager);
            set(global, RenderGlobal.class, "renderManager", this.manager);
            BlockRendererDispatcher dispatcher = new BlockRendererDispatcher(this.models.getBlockModelShapes(), mc.gameSettings);
            @SuppressWarnings("unchecked") var walls = (Map<net.minecraft.block.state.IBlockState, IBakedModel>) field(net.minecraft.client.renderer.BlockModelShapes.class, "bakedModelStore").get(dispatcher.getBlockModelShapes());
            walls.put(Blocks.stone.getDefaultState(), CpuMeshingTest.model(sprite, false, true, 0, 16));
            set(mc, Minecraft.class, "blockRenderDispatcher", dispatcher);
            this.nativeGlobal = new RenderGlobal(mc);
            set(this.nativeGlobal, RenderGlobal.class, "renderManager", this.manager);
        }

        void populate() throws Exception {
            RegistrySimple<ModelResourceLocation, IBakedModel> registry = new RegistrySimple<>();
            registry.putObject(NORMAL, frameFaceModel(this.frameModel, this.frameFacing));
            registry.putObject(MAP, frameFaceModel(this.mapFrameModel, EnumFacing.SOUTH));
            registry.putObject(PAPER, faceModel(this.paperModel, this.frameFacing));
            registry.putObject(APPLE, faceModel(this.appleModel, this.frameFacing));
            registry.putObject(COMPASS, this.paperModel);
            set(this.models, ModelManager.class, "modelRegistry", registry);
            set(this.models, ModelManager.class, "defaultModel", this.missingModel);
        }

        void repopulate() throws Exception {
            populate();
            this.items.getItemModelMesher().rebuildCache();
        }

        void clear() throws Exception {
            for (Entity entity : new ArrayList<>(this.world.getLoadedEntityList())) if (entity instanceof EntityItemFrame) this.world.removeEntity(entity);
            this.world.removeAllEntities();
            this.global.setWorldAndLoadRenderers(null);
            this.nativeGlobal.setWorldAndLoadRenderers(null);
            check(NativeBuffer.getTotalAllocated() == this.baseline, "frame native output balance");
        }

        void place(EntityItemFrame next, String label) throws Exception {
            clear();
            this.frame = next;
            WorldClient world = (WorldClient) next.worldObj;
            load(world, next.getHangingPosition().getX() >> 4, next.getHangingPosition().getZ() >> 4);
            BlockPos wall = next.getHangingPosition().offset(next.facingDirection.getOpposite());
            load(world, wall.getX() >> 4, wall.getZ() >> 4);
            wall(world, wall, Blocks.stone.getDefaultState());
            this.camera.posX = this.camera.prevPosX = this.camera.lastTickPosX = next.getHangingPosition().getX() + .5;
            this.camera.posY = this.camera.prevPosY = this.camera.lastTickPosY = 4.25;
            this.camera.posZ = this.camera.prevPosZ = this.camera.lastTickPosZ = next.getHangingPosition().getZ() + 4;
            this.mc.theWorld = world;
            this.world = world;
            world.spawnEntityInWorld(next);
            reset(false);
            boolean baking = Config.blockEntityBaking();
            set(null, Config.class, "blockEntityBaking", false);
            this.nativeGlobal.setWorldAndLoadRenderers(this.world);
            this.number = SkullTerrainProbe.settle(this.nativeGlobal, this.camera, this.number);
            set(null, Config.class, "blockEntityBaking", baking);
            this.global.setWorldAndLoadRenderers(this.world);
            settle(label);
        }

        void settle(String label) throws Exception {
            this.number = SkullTerrainProbe.settle(this.global, this.camera, this.number);
            var manager = this.global.getArgentumTerrain().getRenderSectionManager();
            var ownership = (TerrainBuildOwnership) field(myau.argentum.render.terrain.ArgentumRenderSectionManager.class, "ownership").get(manager);
            check(ownership.pendingCount() == 0, label + ": queued outputs adopted or discarded");
        }

        void compare(boolean frameBaked, boolean itemBaked, boolean fullyBaked, String label) throws Exception {
            compare(frameBaked, itemBaked, fullyBaked, label, false);
        }

        void compare(boolean expectedFrame, boolean expectedItem, boolean expectedFully, String label, boolean cull) throws Exception {
            check(BakedItemFrames.frameBaked(this.frame) == expectedFrame, label + ": retained frame membership");
            check(BakedItemFrames.itemBaked(this.frame) == expectedItem, label + ": retained item membership");
            check(BakedItemFrames.fullyBaked(this.frame) == expectedFully, label + ": native entity exclusion");
            byte[] terrain = terrain(this.global, this.camera);
            int retained = visible(terrain);
            check((retained > 20) == expectedFrame, label + ": retained frame pixels=" + retained);
            net.minecraft.client.renderer.RenderHelper.enableStandardItemLighting();
            entities(this.global, this.camera);
            byte[] actual = pixels();
            long owner = ((ItemFrameEntityExtension) this.frame).argentum$getBakedFrameOwner();
            long state = ((ItemFrameEntityExtension) this.frame).argentum$getBakedFrame();
            BakedItemFrames.reset(this.frame);
            byte[] expected;
            try {
                reset(true);
                if (cull) {
                    GlStateManager.enableCull();
                    GL11.glCullFace(GL11.GL_FRONT);
                }
                for (var layer : EnumWorldBlockLayer.values()) this.nativeGlobal.renderBlockLayer(layer, .5, 0, this.camera);
                net.minecraft.client.renderer.RenderHelper.enableStandardItemLighting();
                entities(this.nativeGlobal, this.camera);
                expected = pixels();
            } finally {
                BakedItemFrames.install(this.frame, state, owner);
            }
            System.out.println(label + " bounds retained=" + bounds(actual) + " native=" + bounds(expected) + worst(expected, actual));
            SkullTerrainProbe.compare(expected, actual, label);
            this.comparisons++;
            check(GL11.glGetError() == 0, label + ": GL errors");
        }

        void named(String label) throws Exception {
            this.mc.pointedEntity = this.frame;
            this.frame.getDisplayedItem().setStackDisplayName("generated label");
            compare(true, true, false, label + ": in-place rename");
            settle(label);
            compare(true, false, false, label + ": adopted named item");
            this.mc.pointedEntity = null;
        }
    }

    static void resources(SkullTerrainProbe.Resources resources) throws Exception {
        resources.put(new ResourceLocation("textures/map/map_background.png"), pattern(16, 16));
        var item = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) item.setRGB(x, y, 0xFFFFFFFF);
        resources.put(new ResourceLocation("textures/item.png"), item);
        resources.put(new ResourceLocation("textures/map/map_icons.png"), pattern(64, 64));
        // Native glint phase follows Minecraft.getSystemTime(), so a uniform texture keeps the pixel comparison
        // deterministic; phase-dependent glint motion is not pixel-compared.
        var glint = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) glint.setRGB(x, y, 0xFF9F7FFF);
        resources.put(new ResourceLocation("textures/misc/enchanted_item_glint.png"), glint);
    }

    private static void register(RenderItem items, net.minecraft.item.Item item, ModelResourceLocation location) {
        items.getItemModelMesher().register(item, 0, location);
    }

    private static IBakedModel frameFaceModel(IBakedModel base, EnumFacing face) {
        List<BakedQuad> ring = new ArrayList<>();
        int[][] rectangles = {{0, 0, 16, 2}, {0, 14, 16, 16}, {0, 2, 2, 14}, {14, 2, 16, 14}};
        for (int[] rectangle : rectangles) {
            ring.add(new FaceBakery().makeBakedQuad(point(face, rectangle[0], rectangle[1]), point(face, rectangle[2], rectangle[3]),
                    new BlockPartFace(face, -1, "minecraft:test", new BlockFaceUV(new float[]{0, 0, 16, 16}, 0)),
                    base.getParticleTexture(), face, ModelRotation.X0_Y0, null, false, true));
        }
        return new IBakedModel() {
            public List<BakedQuad> getFaceQuads(EnumFacing requested) { return requested == face ? ring : List.of(); }
            public List<BakedQuad> getGeneralQuads() { return List.of(); }
            public boolean isAmbientOcclusion() { return base.isAmbientOcclusion(); }
            public boolean isGui3d() { return base.isGui3d(); }
            public boolean isBuiltInRenderer() { return base.isBuiltInRenderer(); }
            public TextureAtlasSprite getParticleTexture() { return base.getParticleTexture(); }
            public ItemCameraTransforms getItemCameraTransforms() { return base.getItemCameraTransforms(); }
        };
    }

    private static myau.platform.math.Vector3f point(EnumFacing face, float horizontal, float vertical) {
        return switch (face) {
            case NORTH -> new myau.platform.math.Vector3f(horizontal, vertical, 0);
            case EAST -> new myau.platform.math.Vector3f(16, horizontal, vertical);
            case WEST -> new myau.platform.math.Vector3f(0, horizontal, vertical);
            default -> new myau.platform.math.Vector3f(horizontal, vertical, 16);
        };
    }

    private static IBakedModel faceModel(IBakedModel base, EnumFacing face) {
        return new IBakedModel() {
            public List<BakedQuad> getFaceQuads(EnumFacing requested) { return requested == face ? base.getFaceQuads(face) : List.of(); }
            public List<BakedQuad> getGeneralQuads() { return List.of(); }
            public boolean isAmbientOcclusion() { return base.isAmbientOcclusion(); }
            public boolean isGui3d() { return base.isGui3d(); }
            public boolean isBuiltInRenderer() { return base.isBuiltInRenderer(); }
            public TextureAtlasSprite getParticleTexture() { return base.getParticleTexture(); }
            public ItemCameraTransforms getItemCameraTransforms() { return base.getItemCameraTransforms(); }
        };
    }

    private static IBakedModel itemModel(TextureAtlasSprite sprite, boolean tint, boolean builtIn, ItemCameraTransforms transforms) {
        IBakedModel base = CpuMeshingTest.model(sprite, tint, false, 3, 13);
        return new IBakedModel() {
            public List<BakedQuad> getFaceQuads(EnumFacing face) { return base.getFaceQuads(face); }
            public List<BakedQuad> getGeneralQuads() { return base.getGeneralQuads(); }
            public boolean isAmbientOcclusion() { return false; }
            public boolean isGui3d() { return true; }
            public boolean isBuiltInRenderer() { return builtIn; }
            public TextureAtlasSprite getParticleTexture() { return sprite; }
            public ItemCameraTransforms getItemCameraTransforms() { return transforms; }
        };
    }

    private static TextureAtlasSprite animatedSprite() throws Exception {
        TextureAtlasSprite sprite = CpuMeshingTest.sprite(255);
        var frames = List.of(new AnimationFrame(0, 1));
        set(sprite, TextureAtlasSprite.class, "animationMetadata", new AnimationMetadataSection(frames, 16, 16, 1, false));
        return sprite;
    }

    private static void load(WorldClient world, int x, int z) {
        var provider = (net.minecraft.client.multiplayer.ChunkProviderClient) world.getChunkProvider();
        if (provider.provideChunk(x, z).isEmpty()) provider.loadChunk(x, z);
        var chunk = world.getChunkFromChunkCoords(x, z);
        if (chunk.getBlockStorageArray()[0] == null) {
            ExtendedBlockStorage storage = new ExtendedBlockStorage(0, true);
            for (int y = 0; y < 16; y++) for (int z1 = 0; z1 < 16; z1++) for (int x1 = 0; x1 < 16; x1++) storage.getSkylightArray().set(x1, y, z1, 15);
            chunk.getBlockStorageArray()[0] = storage;
            Arrays.fill(chunk.getBiomeArray(), (byte) net.minecraft.world.biome.BiomeGenBase.forest.biomeID);
        }
        world.sodium$getTracker().setRequiredNeighborRadius(0);
        world.sodium$getTracker().onChunkStatusAdded(x, z, ChunkStatus.FLAG_ALL);
    }

    private static void wall(WorldClient world, BlockPos pos, net.minecraft.block.state.IBlockState state) {
        var chunk = world.getChunkFromChunkCoords(pos.getX() >> 4, pos.getZ() >> 4);
        chunk.getBlockStorageArray()[0].set(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, state);
    }

    private static EntityItemFrame frame(Context context, ItemStack stack) {
        EntityItemFrame frame = new EntityItemFrame(context.world, new BlockPos(4, 4, 4), EnumFacing.SOUTH);
        frame.setDisplayedItem(stack);
        return frame;
    }

    private static MapData map(Context context, int id, int revision) {
        MapData data = new MapData("map_" + id);
        data.colors = new byte[128 * 128];
        for (int y = 0; y < 128; y++) for (int x = 0; x < 128; x++) data.colors[y * 128 + x] = (byte) (4 + (x / 16 + y / 16 * 5 + revision * 7) % 120);
        context.world.setItemData(data.mapName, data);
        context.mc.entityRenderer.getMapItemRenderer().updateMapTexture(data);
        return data;
    }

    private static int visible(byte[] pixels) {
        int count = 0;
        for (int i = 3; i < pixels.length; i += 4) if ((pixels[i] & 255) > 128) count++;
        return count;
    }

    private static String bounds(byte[] pixels) {
        int minX = 128, minY = 128, maxX = -1, maxY = -1, count = 0;
        for (int y = 0; y < 128; y++) for (int x = 0; x < 128; x++) {
            if ((pixels[(y * 128 + x) * 4] & 255) <= 5) continue;
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            count++;
        }
        return count + "@[" + minX + "," + minY + ".." + maxX + "," + maxY + "]";
    }

    private static String worst(byte[] expected, byte[] actual) {
        int worst = 0, offset = 0;
        for (int i = 0; i < 128 * 128; i++) {
            if ((expected[i * 4] & 255) <= 5 || (actual[i * 4] & 255) <= 5) continue;
            for (int c = 0; c < 3; c++) {
                int difference = Math.abs((expected[i * 4 + c] & 255) - (actual[i * 4 + c] & 255));
                if (difference > worst) { worst = difference; offset = i * 4; }
            }
        }
        if (worst <= 2) return "";
        return " worst=" + worst + "@" + (offset / 4 % 128) + "," + (offset / 4 / 128)
                + " native=" + (expected[offset] & 255) + "," + (expected[offset + 1] & 255) + "," + (expected[offset + 2] & 255)
                + " retained=" + (actual[offset] & 255) + "," + (actual[offset + 1] & 255) + "," + (actual[offset + 2] & 255);
    }

    private static void missingFrame(Context context) throws Exception {
        RegistrySimple<ModelResourceLocation, IBakedModel> registry = new RegistrySimple<>();
        registry.putObject(PAPER, context.paperModel);
        set(context.models, ModelManager.class, "modelRegistry", registry);
        context.items.getItemModelMesher().rebuildCache();
        context.place(frame(context, new ItemStack(Items.paper)), "missing frame model");
        context.compare(false, false, false, "missing frame model");
        context.repopulate();
    }

    private static void missingItem(Context context) throws Exception {
        RegistrySimple<ModelResourceLocation, IBakedModel> registry = new RegistrySimple<>();
        registry.putObject(NORMAL, frameFaceModel(context.frameModel, EnumFacing.SOUTH));
        registry.putObject(MAP, context.mapFrameModel);
        set(context.models, ModelManager.class, "modelRegistry", registry);
        context.items.getItemModelMesher().rebuildCache();
        context.place(frame(context, new ItemStack(Items.paper)), "missing item model");
        context.compare(true, false, false, "missing item model");
        context.repopulate();
    }

    @SuppressWarnings("unchecked") private static void customRenderer(Context context) throws Exception {
        var renderers = (Map<Class<? extends Entity>, net.minecraft.client.renderer.entity.Render<? extends Entity>>) field(RenderManager.class, "entityRenderMap").get(context.manager);
        WatchingRenderer custom = new WatchingRenderer(context.manager, context.items);
        renderers.put(EntityItemFrame.class, custom);
        try {
            context.place(frame(context, new ItemStack(Items.paper)), "custom entity renderer");
            context.compare(false, false, false, "custom entity renderer");
            check(custom.calls == 2, "custom renderer used by actual and reference entity passes");
        } finally {
            renderers.put(EntityItemFrame.class, context.nativeRenderer);
        }
    }

    private static void maps(Context context) throws Exception {
        MapData data = map(context, 7, 0);
        context.place(frame(context, new ItemStack(Items.filled_map, 1, 7)), "map");
        context.compare(true, true, true, "map texels");
        SlotSheet.Entry pin = context.mc.getTextureMapBlocks().argentum$getMaps().entry(new ResourceLocation("argentum", "map_7"));
        check(pin != null && references(pin) == 1, "installed map owns one slot pin");
        byte[] first = terrain(context.global, context.camera);
        data.colors[64 * 128 + 64] = (byte) 119;
        context.mc.entityRenderer.getMapItemRenderer().updateMapTexture(data);
        context.compare(true, true, true, "map texel refresh");
        byte[] refreshed = terrain(context.global, context.camera);
        check(!Arrays.equals(first, refreshed), "map refresh changes retained map pixels");
        check(references(pin) == 1, "in-place map refresh preserves the installed pin");
        Arrays.fill(data.colors, (byte) 0);
        context.mc.entityRenderer.getMapItemRenderer().updateMapTexture(data);
        context.settle("map becomes unbakeable");
        context.compare(false, false, false, "map becomes unbakeable");
        check(references(pin) == 0, "unbakeable map replacement releases its pin");
        data = map(context, 7, 2);
        context.settle("map becomes bakeable");
        context.compare(true, true, true, "map becomes bakeable");
        SlotSheet.Entry next = context.mc.getTextureMapBlocks().argentum$getMaps().entry(new ResourceLocation("argentum", "map_7"));
        check(next != null && references(next) == 1, "new map mesh owns its slot");
        data.mapDecorations.put("generated", new Vec4b((byte) 1, (byte) 0, (byte) 0, (byte) 0));
        context.mc.entityRenderer.getMapItemRenderer().updateMapTexture(data);
        context.settle("map decoration fallback");
        context.compare(false, false, false, "map decoration fallback");
        check(references(next) == 0, "decoration fallback releases map pin");

        MapData named = map(context, 8, 1);
        ItemStack namedStack = new ItemStack(Items.filled_map, 1, 8);
        namedStack.setStackDisplayName("named map");
        context.place(frame(context, namedStack), "named map");
        context.mc.pointedEntity = context.frame;
        context.compare(false, false, false, "named map native fallback");
        context.mc.pointedEntity = null;
        check(named.mapName.equals("map_8"), "named map uses generated data");

        context.place(frame(context, new ItemStack(Items.filled_map, 1, 99)), "missing map data");
        context.compare(false, false, false, "missing map data");

        MapData slots = map(context, 10, 0);
        context.place(frame(context, new ItemStack(Items.filled_map, 1, 10)), "slot owner replacement");
        SlotSheet.Entry old = context.mc.getTextureMapBlocks().argentum$getMaps().entry(new ResourceLocation("argentum", "map_10"));
        check(old != null && references(old) == 1, "first map owner pin");
        context.frame.setDisplayedItem(new ItemStack(Items.paper));
        context.settle("map to item replacement");
        check(references(old) == 0, "adopted non-map replacement releases old pin");
        context.compare(true, true, true, "map to item replacement");
        context.global.setWorldAndLoadRenderers(null);
        check(references(old) == 0 && old.use(), "retired map entry stays cached for reuse");
        context.global.setWorldAndLoadRenderers(context.world);
        context.settle("map world restore");
        check(slots.colors.length == 16384, "generated map byte count");
    }

    private static void lifecycle(Context context) throws Exception {
        context.place(frame(context, new ItemStack(Items.paper)), "lifecycle");
        PrimitiveBuiltRenderSectionData installed = data(context.global.getArgentumTerrain());
        context.compare(true, true, true, "paper item");
        check(Arrays.equals(checkedTerrain(context.global, context.camera), terrain(context.global, context.camera)), "caller GL state preserves frame pixels");
        context.frame.setDisplayedItem(new ItemStack(Items.apple));
        context.settle("item replacement");
        PrimitiveBuiltRenderSectionData replacement = data(context.global.getArgentumTerrain());
        check(installed != replacement, "item replacement adopts a new section token owner");
        context.compare(true, true, true, "item replacement");
        context.frame.setItemRotation(3);
        context.settle("rotation replacement");
        context.compare(true, true, true, "rotation replacement");
        context.named("display name");
        context.global.loadRenderers();
        context.settle("resource reload");
        context.compare(true, false, false, "resource reload named item");
        context.world.removeEntity(context.frame);
        context.world.removeAllEntities();
        context.settle("frame removal");
        check(Arrays.equals(terrain(context.global, context.camera), new byte[128 * 128 * 4]), "removal clears retained pixels");
        check(NativeBuffer.getTotalAllocated() == context.baseline, "removal native output balance");
    }

    private static void movement(Context context) throws Exception {
        context.place(frame(context, new ItemStack(Items.paper)), "movement before");
        context.frame.setPosition(5, 4, 4);
        context.settle("frame movement");
        context.compare(true, true, true, "frame movement");
        context.world.removeEntity(context.frame);
        context.world.removeAllEntities();
        context.settle("movement cleanup");
    }

    private static void worldReplacement(Context context) throws Exception {
        context.place(frame(context, new ItemStack(Items.paper)), "world replacement old");
        WorldClient replacement = new WorldClient(null, new WorldSettings(1, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT), 0, EnumDifficulty.NORMAL, new net.minecraft.profiler.Profiler());
        load(replacement, 0, 0);
        context.mc.theWorld = replacement;
        context.global.setWorldAndLoadRenderers(null);
        check(!BakedItemFrames.frameBaked(context.frame), "world replacement retires native suppression");
        context.world = replacement;
        context.place(frame(context, new ItemStack(Items.paper)), "world replacement new");
        context.compare(true, true, true, "world replacement new");
        context.clear();
        context.world = context.fixture.world;
        context.mc.theWorld = context.fixture.world;
    }

    static void run(CpuMeshingTest.Fixture fixture, Minecraft mc, RenderGlobal global, EntityArmorStand camera, long baseline) throws Exception {
        Object oldItems = field(Minecraft.class, "renderItem").get(mc);
        Object oldManager = field(Minecraft.class, "renderManager").get(mc);
        Object oldGlobalManager = field(RenderGlobal.class, "renderManager").get(global);
        Object oldDispatcher = mc.getBlockRendererDispatcher();
        Object oldPointed = mc.pointedEntity;
        boolean oldBaking = Config.blockEntityBaking();
        double oldX = camera.posX, oldY = camera.posY, oldZ = camera.posZ;
        Context context = new Context(fixture, mc, global, camera, baseline);
        try {
            set(null, Config.class, "blockEntityBaking", true);
            context.place(frame(context, null), "empty frame");
            context.compare(true, false, true, "empty frame");
            for (EnumFacing facing : List.of(EnumFacing.NORTH, EnumFacing.SOUTH, EnumFacing.WEST, EnumFacing.EAST)) {
                context.frameFacing = facing == EnumFacing.WEST ? EnumFacing.EAST : facing == EnumFacing.EAST ? EnumFacing.WEST : facing;
                context.repopulate();
                EntityItemFrame frame = new EntityItemFrame(context.world, new BlockPos(4, 4, 4), facing);
                context.place(frame, "facing " + facing);
                context.compare(true, false, true, "facing " + facing);
            }
            context.frameFacing = EnumFacing.SOUTH;
            context.repopulate();
            byte[][] rotations = new byte[8][];
            for (int rotation = 0; rotation < 8; rotation++) {
                EntityItemFrame frame = frame(context, new ItemStack(Items.apple));
                frame.setItemRotation(rotation);
                context.place(frame, "rotation " + rotation);
                context.compare(true, true, true, "tinted rotation " + rotation);
                rotations[rotation] = terrain(context.global, context.camera);
            }
            check(!Arrays.equals(rotations[0], rotations[1]), "item rotation changes generated pixels");
            context.place(frame(context, new ItemStack(Items.dye, 1, 1)), "dyed item");
            context.compare(true, true, true, "dyed item tint");
            context.frameFacing = EnumFacing.WEST;
            context.repopulate();
            EntityItemFrame boundary = new EntityItemFrame(context.world, new BlockPos(16, 4, 4), EnumFacing.EAST);
            boundary.setDisplayedItem(new ItemStack(Items.paper));
            context.place(boundary, "wall/chunk boundary");
            check(data(context.global.getArgentumTerrain()) != null, "wall section owns cross-chunk frame");
            var handoffs = BakedItemFrames.collect(context.mc, context.world, new org.embeddedt.embeddium.impl.util.position.SectionPos(0, 0, 0));
            System.out.println("wall/chunk boundary handoffs=" + handoffs.size() + " entityChunk=" + ((int) Math.floor(context.frame.posX) >> 4)
                    + " installed=" + field(PrimitiveBuiltRenderSectionData.class, "frameKeys").get(data(context.global.getArgentumTerrain()))
                    + " chunkFrames=" + java.util.stream.StreamSupport.stream(context.world.getChunkFromChunkCoords(1, 0).getEntityLists()[0].getByClass(EntityItemFrame.class).spliterator(), false).count()
                    + " hanging=" + context.frame.getHangingPosition() + " facing=" + context.frame.facingDirection);
            context.compare(true, true, true, "wall/chunk boundary");
            context.frameFacing = EnumFacing.SOUTH;
            context.repopulate();
            context.place(frame(context, new ItemStack(Items.paper)), "animated item");
            set(context.items.getItemModelMesher(), net.minecraft.client.renderer.ItemModelMesher.class, "simpleShapesCache", new HashMap<>(Map.of(Items.paper.getIdFromItem(Items.paper) << 16, context.animatedModel)));
            context.global.loadRenderers();
            context.settle("animated item rebuild");
            context.compare(true, false, false, "animated item fallback");
            context.items.getItemModelMesher().rebuildCache();

            ItemStack enchanted = new ItemStack(Items.paper);
            enchanted.setTagInfo("ench", new NBTTagList());
            enchanted.addEnchantment(net.minecraft.enchantment.Enchantment.unbreaking, 1);
            context.place(frame(context, enchanted), "enchanted item");
            context.compare(true, false, false, "enchanted item fallback");
            context.place(frame(context, new ItemStack(Items.compass)), "compass item");
            context.compare(true, false, false, "compass item fallback");

            RegistrySimple<ModelResourceLocation, IBakedModel> customRegistry = new RegistrySimple<>();
            customRegistry.putObject(NORMAL, frameFaceModel(context.frameModel, EnumFacing.SOUTH));
            customRegistry.putObject(MAP, context.mapFrameModel);
            customRegistry.putObject(PAPER, context.customModel);
            set(context.models, ModelManager.class, "modelRegistry", customRegistry);
            context.items.getItemModelMesher().rebuildCache();
            context.place(frame(context, new ItemStack(Items.paper)), "built-in item renderer");
            context.compare(true, false, false, "built-in item renderer fallback");
            context.repopulate();

            maps(context);
            lifecycle(context);
            movement(context);
            worldReplacement(context);
            missingFrame(context);
            missingItem(context);
            customRenderer(context);
            set(null, Config.class, "blockEntityBaking", false);
            context.place(frame(context, new ItemStack(Items.paper)), "disabled baking");
            context.compare(false, false, false, "disabled baking");
            set(null, Config.class, "blockEntityBaking", true);
            context.clear();
            System.out.println("ItemFrameTerrainChecks: " + context.comparisons + " retained/native comparisons passed");
        } finally {
            context.global.setWorldAndLoadRenderers(null);
            context.nativeGlobal.setWorldAndLoadRenderers(null);
            BakedItemFrames.forget(context.world);
            set(null, Config.class, "blockEntityBaking", oldBaking);
            set(mc, Minecraft.class, "renderItem", oldItems);
            set(mc, Minecraft.class, "renderManager", oldManager);
            set(global, RenderGlobal.class, "renderManager", oldGlobalManager);
            set(mc, Minecraft.class, "blockRenderDispatcher", oldDispatcher);
            mc.pointedEntity = (Entity) oldPointed;
            mc.theWorld = fixture.world;
            camera.posX = camera.prevPosX = camera.lastTickPosX = oldX;
            camera.posY = camera.prevPosY = camera.lastTickPosY = oldY;
            camera.posZ = camera.prevPosZ = camera.lastTickPosZ = oldZ;
            mc.entityRenderer.getMapItemRenderer().clearLoadedMaps();
            check(NativeBuffer.getTotalAllocated() == baseline, "frame fixture restores native allocation balance");
        }
    }
}
