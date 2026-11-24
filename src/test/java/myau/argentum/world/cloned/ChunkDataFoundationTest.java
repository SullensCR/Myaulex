package myau.argentum.world.cloned;

import static org.junit.Assert.*;

import java.util.Arrays;
import myau.argentum.api.world.biome.BiomeColorSource;
import myau.argentum.world.biome.BiomeColorCache;
import net.minecraft.client.multiplayer.ChunkProviderClient;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.world.*;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import org.embeddedt.embeddium.impl.util.position.SectionPos;
import org.junit.BeforeClass;
import org.junit.Test;

public class ChunkDataFoundationTest {
    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    @Test
    public void snapshotCopiesArraysAndDoesNotReadWorldAfterCapture() {
        TestWorld world = new TestWorld(0);
        Chunk chunk = load(world, -1, -1);
        ExtendedBlockStorage section = section(chunk, 2, true);
        section.set(0, 3, 4, Blocks.stone.getDefaultState());
        section.set(15, 3, 4, Blocks.dirt.getDefaultState());
        section.getBlocklightArray().set(0, 3, 4, 7);
        section.getSkylightArray().set(0, 3, 4, 11);
        Arrays.fill(chunk.getBiomeArray(), (byte)BiomeGenBase.desert.biomeID);
        Chunk neighbor = load(world, 0, -1);
        section(neighbor, 3, true).set(0, 0, 0, Blocks.gold_block.getDefaultState());
        ChunkRenderContext context = prepare(world, -1, 2, -1);
        section.set(0, 3, 4, Blocks.air.getDefaultState());
        section.getBlocklightArray().set(0, 3, 4, 1);
        section.getSkylightArray().set(0, 3, 4, 2);
        Arrays.fill(chunk.getBiomeArray(), (byte)BiomeGenBase.forest.biomeID);
        neighbor.getBlockStorageArray()[3].set(0, 0, 0, Blocks.air.getDefaultState());
        world.forbidReads = true;
        assertEquals(0x8001, context.originNonAirRow(3, 4));
        assertEquals(0, context.originNonAirRow(4, 4));
        assertSame(Blocks.stone.getDefaultState(), context.getOriginBlockState(0, 3, 4));
        assertSame(Blocks.dirt.getDefaultState(), context.getBlockState(-1, 35, -12));
        assertSame(Blocks.gold_block.getDefaultState(), context.getBlockState(0, 48, -16));
        assertTrue(context.isAirBlock(new BlockPos(16, 32, -16)));
        assertSame(BiomeGenBase.desert, context.getBiomeGenForCoords(new BlockPos(-16, 35, -12)));
        assertEquals((11 << 20) | (7 << 4), context.getCombinedLight(-16, 35, -12, 0));
        assertEquals((11 << 20) | (9 << 4), context.getCombinedLight(-16, 35, -12, 9));
        assertEquals(WorldType.DEFAULT, context.getWorldType());
        assertFalse(context.extendedLevelsInChunkCache());
        assertEquals(0, context.getStrongPower(new BlockPos(-16, 35, -12), EnumFacing.UP));
    }

    @Test
    public void missingAndEmptyOriginsAndActualClientProviderBehavior() {
        TestWorld world = new TestWorld(0);
        ChunkProviderClient provider = (ChunkProviderClient)world.getChunkProvider();
        assertTrue(provider.chunkExists(12, -9));
        assertTrue(provider.provideChunk(12, -9).isEmpty());
        ClonedChunkSectionCache cache = new ClonedChunkSectionCache(world);
        assertNull(cache.acquire(12, 0, -9));
        assertNull(ChunkRenderContext.prepare(world, new SectionPos(12, 0, -9), cache));
        Chunk chunk = load(world, 12, -9);
        assertFalse(chunk.isEmpty());
        assertNull(ChunkRenderContext.prepare(world, new SectionPos(12, 0, -9), cache));
        section(chunk, 0, true);
        assertNull(ChunkRenderContext.prepare(world, new SectionPos(12, 0, -9), cache));
        chunk.getBlockStorageArray()[0].set(0, 0, 0, Blocks.stone.getDefaultState());
        assertNotNull(ChunkRenderContext.prepare(world, new SectionPos(12, 0, -9), cache));
        assertEquals(1, provider.getLoadedChunkCount());
        assertTrue(ChunkRenderContext.isSectionEmpty(world, 12, -1, -9));
        assertTrue(ChunkRenderContext.isSectionEmpty(world, 12, 16, -9));
        world.gateMissing = true;
        int reads = world.reads;
        assertNull(cache.acquire(99, 0, 99));
        assertEquals(reads, world.reads);
    }

    @Test
    public void emptySectionSkyUsesCapturedHeightAndNoSkyStaysDark() {
        TestWorld world = new TestWorld(0);
        Chunk chunk = load(world, 0, 0);
        chunk.getHeightMap()[0] = 20;
        chunk.getHeightMap()[1] = 100;
        chunk.getHeightMap()[2] = 0;
        ClonedChunkSection empty = new ClonedChunkSectionCache(world).acquire(0, 1, 0);
        Arrays.fill(chunk.getHeightMap(), 0);
        assertEquals(0, empty.getLight(EnumSkyBlock.SKY, 0, 3, 0));
        assertEquals(15, empty.getLight(EnumSkyBlock.SKY, 0, 4, 0));
        assertEquals(0, empty.getLight(EnumSkyBlock.SKY, 1, 15, 0));
        assertEquals(15, empty.getLight(EnumSkyBlock.SKY, 2, 0, 0));
        assertEquals(0, empty.getLight(EnumSkyBlock.BLOCK, 2, 0, 0));
        assertEquals(15, new ClonedChunkSectionCache(world).acquire(0, -1, 0).getLight(EnumSkyBlock.SKY, 0, 0, 0));
        ExtendedBlockStorage storage = section(chunk, 1, true);
        storage.getSkylightArray().set(1, 2, 3, 6);
        assertEquals(6, new ClonedChunkSectionCache(world).acquire(0, 1, 0).getLight(EnumSkyBlock.SKY, 1, 2, 3));
        TestWorld nether = new TestWorld(-1);
        Chunk dark = load(nether, 0, 0);
        section(dark, 0, false).set(0, 0, 0, Blocks.stone.getDefaultState());
        ChunkRenderContext context = prepare(nether, 0, 0, 0);
        assertEquals(0, context.getCombinedLight(0, -1, 0, 0));
        assertEquals(0, context.getCombinedLight(0, 16, 0, 0));
        assertEquals(0, new ClonedChunkSectionCache(nether).acquire(0, 1, 0).getLight(EnumSkyBlock.SKY, 0, 0, 0));
    }

    @Test
    public void neighborBrightnessCrossesSectionAndChunkEdges() {
        TestWorld world = new TestWorld(0);
        Chunk chunk = load(world, 0, 0);
        ExtendedBlockStorage origin = section(chunk, 0, true);
        origin.set(15, 15, 1, Blocks.stone_slab.getDefaultState());
        assertTrue(Blocks.stone_slab.getUseNeighborBrightness());
        ExtendedBlockStorage east = section(load(world, 1, 0), 0, true);
        east.getBlocklightArray().set(0, 15, 1, 12);
        ExtendedBlockStorage above = section(chunk, 1, true);
        above.getSkylightArray().set(15, 0, 1, 13);
        ChunkRenderContext context = prepare(world, 0, 0, 0);
        assertEquals((13 << 20) | (12 << 4), context.getCombinedLight(15, 15, 1, 0));
        assertEquals(15 << 20, context.getCombinedLight(0, 256, 0, 0));
        assertEquals(15 << 20, context.getCombinedLight(-17, 0, 0, 0));
    }

    @Test
    public void invalidationRecapturesAndLruRetainsRecentlyUsedSnapshots() {
        TestWorld world = new TestWorld(0);
        Chunk chunk = load(world, 0, 0);
        ExtendedBlockStorage source = section(chunk, 0, true);
        source.set(0, 0, 0, Blocks.stone.getDefaultState());
        ClonedChunkSectionCache cache = new ClonedChunkSectionCache(world);
        ClonedChunkSection first = cache.acquire(0, 0, 0);
        ClonedChunkSection second = cache.acquire(0, 1, 0);
        source.set(0, 0, 0, Blocks.dirt.getDefaultState());
        assertSame(first, cache.acquire(0, 0, 0));
        cache.invalidate(0, 0, 0);
        ClonedChunkSection fresh = cache.acquire(0, 0, 0);
        assertNotSame(first, fresh);
        assertSame(Blocks.dirt.getDefaultState(), fresh.getBlockState(0, 0, 0));
        for (int y = 2; y <= 2048; y++) cache.acquire(0, y, 0);
        assertSame(fresh, cache.acquire(0, 0, 0));
        assertNotSame(second, cache.acquire(0, 1, 0));
        assertNull(cache.acquire(1, 0, 0));
        load(world, 1, 0);
        assertNotNull(cache.acquire(1, 0, 0));
    }

    @Test
    public void lightCacheCoversBothBorderCellsAndCanBeReusedAfterCapture() {
        TestWorld world = new TestWorld(0);
        Chunk origin = load(world, -1, -1);
        section(origin, 1, true).set(0, 0, 0, Blocks.stone.getDefaultState());
        ExtendedBlockStorage west = section(load(world, -2, -1), 1, true);
        ExtendedBlockStorage east = section(load(world, 0, -1), 1, true);
        west.getBlocklightArray().set(14, 0, 0, 3);
        west.getBlocklightArray().set(13, 0, 0, 4);
        east.getBlocklightArray().set(1, 0, 0, 5);
        east.getBlocklightArray().set(2, 0, 0, 6);
        short[] scratch = new short[20 * 20 * 20];
        Arrays.fill(scratch, (short)123);
        ChunkRenderContext context = prepare(world, -1, 1, -1);
        context.resetCaches(scratch, new BiomeColorCache(0));
        assertEquals(3 << 4, context.getCombinedLight(-18, 16, -16, 0));
        assertEquals(4 << 4, context.getCombinedLight(-19, 16, -16, 0));
        assertEquals(5 << 4, context.getCombinedLight(1, 16, -16, 0));
        assertEquals(6 << 4, context.getCombinedLight(2, 16, -16, 0));
        west.getBlocklightArray().set(14, 0, 0, 9);
        assertEquals(3 << 4, context.getCombinedLight(-18, 16, -16, 0));
        ChunkRenderContext fresh = prepare(world, -1, 1, -1);
        fresh.resetCaches(scratch, new BiomeColorCache(0));
        assertEquals(9 << 4, fresh.getCombinedLight(-18, 16, -16, 0));
    }

    @Test
    public void tileEntityReferenceAndPositionArePreserved() {
        TestWorld world = new TestWorld(0);
        Chunk chunk = load(world, -1, 0);
        section(chunk, 0, true).set(15, 2, 3, Blocks.chest.getDefaultState());
        BlockPos pos = new BlockPos(-1, 2, 3);
        TileEntityChest tile = new TileEntityChest();
        chunk.addTileEntity(pos, tile);
        BlockPos originalPosition = tile.getPos();
        ChunkRenderContext context = prepare(world, -1, 0, 0);
        assertSame(originalPosition, tile.getPos());
        chunk.getTileEntityMap().clear();
        world.forbidReads = true;
        assertSame(tile, context.getTileEntity(pos));
        assertNull(context.getTileEntity(new BlockPos(16, 2, 3)));
    }

    @Test
    public void realCommonBiomeCacheBlendsAndResetsAcrossCaptures() {
        TestWorld world = new TestWorld(0);
        Chunk left = load(world, -1, 0);
        Chunk right = load(world, 0, 0);
        section(right, 0, true).set(0, 0, 0, Blocks.stone.getDefaultState());
        Arrays.fill(left.getBiomeArray(), (byte)BiomeGenBase.desert.biomeID);
        Arrays.fill(right.getBiomeArray(), (byte)BiomeGenBase.forest.biomeID);
        BiomeColorCache colors = new BiomeColorCache(1);
        ChunkRenderContext context = prepare(world, 0, 0, 0);
        colors.update(context);
        context.resetCaches(new short[20 * 20 * 20], colors);
        BiomeColorSource resolver = (biome, pos) -> biome == BiomeGenBase.desert ? 0xffff0000 : 0xff0000ff;
        assertEquals(0xff5500aa, context.getBiomeColor(new BlockPos(0, 0, 8), resolver));
        assertEquals(0xff0000ff, context.getBiomeColor(new BlockPos(4, 0, 8), resolver));
        Arrays.fill(right.getBiomeArray(), (byte)BiomeGenBase.desert.biomeID);
        assertEquals(0xff0000ff, context.getBiomeColor(new BlockPos(4, 0, 8), resolver));
        ChunkRenderContext fresh = prepare(world, 0, 0, 0);
        colors.update(fresh);
        fresh.resetCaches(new short[20 * 20 * 20], colors);
        assertEquals(0xffff0000, fresh.getBiomeColor(new BlockPos(4, 0, 8), resolver));
        BiomeColorCache unblended = new BiomeColorCache(0);
        unblended.update(fresh);
        fresh.resetCaches(new short[20 * 20 * 20], unblended);
        BlockPos pos = new BlockPos(4, 0, 8);
        assertEquals(BiomeGenBase.desert.waterColorMultiplier, fresh.getBiomeColor(pos, BiomeColorCache.ColorType.WATER));
        assertEquals(BiomeGenBase.desert.getGrassColorAtPos(pos), fresh.getBiomeColor(pos, BiomeColorCache.ColorType.GRASS));
        assertEquals(BiomeGenBase.desert.getFoliageColorAtPos(pos), fresh.getBiomeColor(pos, BiomeColorCache.ColorType.FOLIAGE));
    }

    private static Chunk load(TestWorld world, int x, int z) {
        return ((ChunkProviderClient)world.getChunkProvider()).loadChunk(x, z);
    }

    private static ExtendedBlockStorage section(Chunk chunk, int y, boolean sky) {
        ExtendedBlockStorage storage = new ExtendedBlockStorage(y << 4, sky);
        chunk.getBlockStorageArray()[y] = storage;
        return storage;
    }

    private static ChunkRenderContext prepare(TestWorld world, int x, int y, int z) {
        ChunkRenderContext context = ChunkRenderContext.prepare(world, new SectionPos(x, y, z), new ClonedChunkSectionCache(world));
        assertNotNull(context);
        BiomeColorCache colors = new BiomeColorCache(0);
        colors.update(context);
        context.resetCaches(new short[20 * 20 * 20], colors);
        return context;
    }

    private static final class TestWorld extends WorldClient {
        boolean forbidReads;
        boolean gateMissing;
        int reads;

        TestWorld(int dimension) {
            super(null, new WorldSettings(1L, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT),
                    dimension, EnumDifficulty.NORMAL, new Profiler());
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            return new ChunkProviderClient(this) {
                @Override
                public boolean chunkExists(int x, int z) {
                    return !gateMissing || !super.provideChunk(x, z).isEmpty();
                }
            };
        }

        @Override
        public Chunk getChunkFromChunkCoords(int x, int z) {
            if (forbidReads) throw new AssertionError("Live world read after capture");
            reads++;
            return super.getChunkFromChunkCoords(x, z);
        }
    }
}
