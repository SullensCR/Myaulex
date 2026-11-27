package myau.argentum.render.blockentity;

import myau.argentum.ext.ItemFrameEntityExtension;
import org.embeddedt.embeddium.impl.render.chunk.sprite.SpriteTransparencyLevel;
import org.embeddedt.embeddium.impl.util.position.SectionPos;

import net.minecraft.block.material.MapColor;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItemFrame;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemMap;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Vec4b;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.storage.MapData;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** Captures item-frame geometry and owns the native-renderer suppression bits installed by built sections. */
public final class BakedItemFrames {
    public static final long NONE = 0L;
    private static final long VALID = 1L << 62;
    private static final long ITEM = 1L << 61;
    private static final long DISPLAY_NAME = 1L << 6;
    private static final int MAP_SIZE = 128;
    private static final String MAP_PREFIX = "map_";
    private static final ModelResourceLocation NORMAL_FRAME = new ModelResourceLocation("item_frame", "normal");
    private static final ModelResourceLocation MAP_FRAME = new ModelResourceLocation("item_frame", "map");
    private static final EnumFacing[] DIRECTIONS = EnumFacing.values();
    private static final AtomicLong OWNERS = new AtomicLong(1L);

    private BakedItemFrames() { }

    public static long nextOwner() { return OWNERS.getAndIncrement(); }

    /** Installs one section's ownership before its state becomes visible to the native renderer. */
    public static void install(EntityItemFrame frame, long state, long owner) {
        var extension = (ItemFrameEntityExtension) frame;
        extension.argentum$setBakedFrameOwner(owner);
        extension.argentum$setBakedFrame(state);
    }

    /** Retires only the exact state installed by this owner; a newer section keeps its suppression. */
    public static void retire(EntityItemFrame frame, long state, long owner) {
        var extension = (ItemFrameEntityExtension) frame;
        if (extension.argentum$getBakedFrameOwner() != owner || extension.argentum$getBakedFrame() != state) return;
        extension.argentum$setBakedFrame(NONE);
        extension.argentum$setBakedFrameOwner(NONE);
    }

    public static void reset(EntityItemFrame frame) {
        if (frame == null) return;
        var extension = (ItemFrameEntityExtension) frame;
        extension.argentum$setBakedFrame(NONE);
        extension.argentum$setBakedFrameOwner(NONE);
    }

    public record Baked(EntityItemFrame entity, long state) { }

    public static boolean frameBaked(EntityItemFrame frame) {
        long baked = ((ItemFrameEntityExtension) frame).argentum$getBakedFrame();
        return baked != NONE && (baked & ~(ITEM | DISPLAY_NAME)) == (key(frame) & ~DISPLAY_NAME);
    }

    public static boolean itemBaked(EntityItemFrame frame) {
        return frameBaked(frame) && (((ItemFrameEntityExtension) frame).argentum$getBakedFrame() & ITEM) != 0;
    }

    public static boolean fullyBaked(Entity entity) {
        if (!(entity instanceof EntityItemFrame frame) || !frameBaked(frame)) return false;
        ItemStack stack = frame.getDisplayedItem();
        return stack == null || !stack.hasDisplayName() && itemBaked(frame);
    }

    static long key(EntityItemFrame frame) {
        EnumFacing facing = frame.facingDirection;
        if (facing == null || facing.getFrontOffsetY() != 0) return NONE;
        long key = VALID | facing.getHorizontalIndex() | (long) (frame.getRotation() & 7) << 2;
        ItemStack stack = frame.getDisplayedItem();
        if (stack == null) return key;
        return key | 1L << 5 | (stack.hasDisplayName() ? DISPLAY_NAME : 0)
                | (long) (Item.getIdFromItem(stack.getItem()) & 0xFFFF) << 7
                | (long) (stack.getMetadata() & 0xFFFF) << 23;
    }

    public static void validateItemName(EntityItemFrame frame) {
        long baked = ((ItemFrameEntityExtension) frame).argentum$getBakedFrame();
        if (baked == NONE || ((baked ^ key(frame)) & DISPLAY_NAME) == 0) return;
        install(frame, baked ^ DISPLAY_NAME, ((ItemFrameEntityExtension) frame).argentum$getBakedFrameOwner());
        rebuild(frame);
    }

    /** Captures handoffs on the client thread; the wall block's section owns the frame geometry. */
    public static List<BakedBlockEntitySnapshot.Handoff> collect(Minecraft minecraft, World world, SectionPos section) {
        if (minecraft == null || world == null || !world.isRemote || !BakedBlockEntities.enabled()) return List.of();
        if (!minecraft.isCallingFromMinecraftThread()) return List.of();
        List<BakedBlockEntitySnapshot.Handoff> frames = null;
        for (int i = 0; i < 5; i++) {
            int chunkX = section.x() + (i == 1 ? 1 : i == 2 ? -1 : 0);
            int chunkZ = section.z() + (i == 3 ? 1 : i == 4 ? -1 : 0);
            Chunk chunk = loadedChunk(world, chunkX, chunkZ);
            if (chunk == null) continue;
            if (section.y() < 0 || section.y() >= chunk.getEntityLists().length) continue;
            for (Entity entity : chunk.getEntityLists()[section.y()].getByClass(EntityItemFrame.class)) {
                EntityItemFrame frame = (EntityItemFrame) entity;
                EnumFacing facing = frame.facingDirection;
                if (facing == null || frame.isDead || frame.getHangingPosition() == null) continue;
                BlockPos wall = frame.getHangingPosition().offset(facing.getOpposite());
                if (wall.getX() >> 4 != section.x() || wall.getY() >> 4 != section.y() || wall.getZ() >> 4 != section.z()) continue;
                BakedBlockEntitySnapshot snapshot = snapshot(minecraft, world, frame);
                if (snapshot == null) continue;
                if (frames == null) frames = new ArrayList<>();
                frames.add(snapshot.handoff());
            }
        }
        return frames == null ? List.of() : List.copyOf(frames);
    }

    private static Chunk loadedChunk(World world, int chunkX, int chunkZ) {
        if (!world.getChunkProvider().chunkExists(chunkX, chunkZ)) return null;
        return world.getChunkFromChunkCoords(chunkX, chunkZ);
    }

    private static BakedBlockEntitySnapshot snapshot(Minecraft minecraft, World world, EntityItemFrame frame) {
        ItemStack stack = frame.getDisplayedItem();
        boolean map = stack != null && stack.getItem() == Items.filled_map;
        SlotSheet.Entry mapEntry = null;
        boolean published = false;
        try {
            IBakedModel item = null;
            int[] tints = null;
            boolean reverse = false;
            var atlas = minecraft.getTextureMapBlocks();
            if (map) {
                if (stack.hasDisplayName()) return null;
                MapData data = ((ItemMap) Items.filled_map).getMapData(stack, world);
                SlotSheet maps = atlas == null ? null : atlas.argentum$getMaps();
                if (data != null && data.mapName != null && maps != null && bakeable(data)) {
                    mapEntry = maps.upload(mapKey(data));
                    if (mapEntry != null && !mapEntry.acquire()) mapEntry = null;
                }
                if (mapEntry == null) return null;
            } else if (stack != null && minecraft.getRenderItem() != null && !stack.hasDisplayName()) {
                IBakedModel itemModel = minecraft.getRenderItem().getItemModelMesher().getItemModel(stack);
                if (itemModel != null && !itemModel.isBuiltInRenderer() && !stack.hasEffect() && stack.getItem() != Items.compass)
                    tints = tints(stack, itemModel);
                if (tints != null) {
                    item = itemModel;
                    reverse = !itemModel.isGui3d() || stack.getItem() instanceof net.minecraft.item.ItemSkull;
                }
            }
            if (minecraft.getBlockRendererDispatcher() == null) return null;
            IBakedModel model = minecraft.getBlockRendererDispatcher().getBlockModelShapes().getModelManager()
                    .getModel(map ? MAP_FRAME : NORMAL_FRAME);
            if (model == null) return null;
            BlockPos hanging = frame.getHangingPosition();
            EnumFacing facing = frame.facingDirection;
            if (facing == null) return null;
            IBlockState wallState = world.getBlockState(hanging.offset(facing.getOpposite()));
            long state = key(frame) | (mapEntry != null || item != null ? ITEM : 0L);
            var value = new BakedBlockEntitySnapshot.Value(new BakedBlockEntitySnapshot.Position(hanging.getX(), hanging.getY(), hanging.getZ()),
                    wallState, net.minecraft.client.renderer.tileentity.RenderItemFrame.class,
                    new BakedBlockEntitySnapshot.Frame(frame, state, frame.rotationYaw, frame.getRotation(),
                            model, item, tints, mapEntry, reverse));
            List<SlotSheet.Entry> pins = mapEntry == null ? List.of() : List.of(mapEntry);
            BakedBlockEntitySnapshot snapshot = BakedBlockEntitySnapshot.create(value, pins);
            published = true;
            return snapshot;
        } finally {
            if (!published && mapEntry != null) mapEntry.release();
        }
    }

    static int[] tints(ItemStack stack, IBakedModel model) {
        int[] tints = new int[0];
        for (int i = 0; i <= DIRECTIONS.length; i++) {
            List<BakedQuad> quads = i < DIRECTIONS.length ? model.getFaceQuads(DIRECTIONS[i]) : model.getGeneralQuads();
            if (quads == null) continue;
            for (BakedQuad quad : quads) {
                TextureAtlasSprite sprite = quad.getSprite();
                if (sprite != null && (sprite.hasAnimationMetadata()
                        || sprite.embeddium$getTransparencyLevel() == SpriteTransparencyLevel.TRANSLUCENT)) return null;
                if (!quad.hasTintIndex()) continue;
                int index = quad.getTintIndex();
                if (index >= tints.length) tints = Arrays.copyOf(tints, index + 1);
                tints[index] = stack.getItem().getColorFromItemStack(stack, index);
            }
        }
        return tints;
    }

    private static boolean bakeable(MapData data) {
        byte[] colors = data.colors;
        if (colors == null || colors.length != MAP_SIZE * MAP_SIZE) return false;
        for (byte color : colors) if ((color & 255) / 4 == 0) return false;
        if (data.mapDecorations != null)
            for (Vec4b decoration : data.mapDecorations.values()) if (decoration.func_176110_a() == 1) return false;
        return true;
    }

    private static ResourceLocation mapKey(MapData data) {
        return new ResourceLocation("argentum", data.mapName);
    }

    /** Refreshes the atlas slot and rebuilds frames whose map just became bakeable or unbakeable. */
    public static void onMapUpdated(MapData data) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (data == null || data.mapName == null || minecraft == null || minecraft.theWorld == null
                || !BakedBlockEntities.enabled()) return;
        SlotSheet maps = minecraft.getTextureMapBlocks() == null ? null : minecraft.getTextureMapBlocks().argentum$getMaps();
        if (maps != null) maps.refresh(mapKey(data));
        if (!data.mapName.startsWith(MAP_PREFIX)) return;
        int number;
        try { number = Integer.parseInt(data.mapName.substring(MAP_PREFIX.length())); }
        catch (NumberFormatException exception) { return; }
        boolean bakeable = bakeable(data);
        for (Entity entity : minecraft.theWorld.getLoadedEntityList()) {
            if (!(entity instanceof EntityItemFrame frame)) continue;
            ItemStack stack = frame.getDisplayedItem();
            if (stack == null || stack.getItem() != Items.filled_map || stack.getMetadata() != number || stack.hasDisplayName()) continue;
            if (itemBaked(frame) != bakeable) rebuild(frame);
        }
    }

    public static void forget(World world) {
        if (world == null) return;
        for (Entity entity : world.getLoadedEntityList())
            if (entity instanceof EntityItemFrame frame) reset(frame);
    }

    public static void rebuild(EntityItemFrame frame) {
        if (frame == null || frame.worldObj == null || !frame.worldObj.isRemote
                || frame.facingDirection == null || frame.getHangingPosition() == null) return;
        BakedBlockEntities.rebuild(frame.worldObj, frame.getHangingPosition().offset(frame.facingDirection.getOpposite()));
    }
}
