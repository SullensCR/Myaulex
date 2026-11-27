package myau.argentum.world.cloned;

import org.embeddedt.embeddium.impl.util.position.SectionPos;

import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.WorldType;
import myau.argentum.api.world.biome.BiomeColorSource;
import myau.argentum.world.biome.BiomeColorCache;

import java.util.Arrays;

/** Capture on the client thread. Array reads use snapshots; tile entity references remain client-thread-only. */
public final class ChunkRenderContext implements IBlockAccess {
    private static final int SECTION_LENGTH = 3;
    private static final int SECTION_COUNT = SECTION_LENGTH * SECTION_LENGTH * SECTION_LENGTH;

    private final World world;
    private final SectionPos origin;
    private final ClonedChunkSection[] sections;
    private final ClonedChunkSection originSection;
    private final WorldType generatorType;
    private final boolean hasSky;
    private short[] lightCache;
    private BiomeColorCache biomeColorCache;

    private ChunkRenderContext(World world, SectionPos origin, ClonedChunkSection[] sections) {
        this.world = world;
        this.origin = origin;
        this.sections = sections;
        this.originSection = sections[getSectionIndex(1, 1, 1)];
        this.generatorType = world.getWorldType();
        this.hasSky = !world.provider.getHasNoSky();
    }

    public void resetCaches(short[] lightCache, BiomeColorCache biomeColorCache) {
        this.lightCache = lightCache;
        this.biomeColorCache = biomeColorCache;
        Arrays.fill(this.lightCache, (short)-1);
    }

    public static ChunkRenderContext prepare(World world, SectionPos origin, ClonedChunkSectionCache cache) {
        if (isSectionEmpty(world, origin.x(), origin.y(), origin.z())) {
            return null;
        }

        ClonedChunkSection[] sections = new ClonedChunkSection[SECTION_COUNT];
        for (int x = 0; x < SECTION_LENGTH; x++) {
            for (int y = 0; y < SECTION_LENGTH; y++) {
                for (int z = 0; z < SECTION_LENGTH; z++) {
                    sections[getSectionIndex(x, y, z)] = cache.acquire(origin.x() + x - 1, origin.y() + y - 1, origin.z() + z - 1);
                }
            }
        }

        return new ChunkRenderContext(world, origin, sections);
    }

    public static boolean isSectionEmpty(World world, int x, int y, int z) {
        Chunk chunk = ClonedChunkSectionCache.getLoadedChunk(world, x, z);
        if (chunk == null) {
            return true;
        }

        ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();
        return y < 0 || y >= sections.length || sections[y] == null || sections[y].isEmpty();
    }

    public World world() {
        return this.world;
    }

    public SectionPos origin() {
        return this.origin;
    }

    /**
     * {@return a bitmask over x of the blocks in the origin section's row (y, z) that are not air}
     *
     * Coordinates are local to the origin section. The mask is conservative, so callers must still check the state
     * they read for air.
     */
    public int originNonAirRow(int y, int z) {
        return this.originSection.getNonAirRow(y, z);
    }

    /** {@return the state at the given coordinates, which must be local to the origin section} */
    public IBlockState getOriginBlockState(int x, int y, int z) {
        return this.originSection.getBlockState(x, y, z);
    }

    @Override
    public IBlockState getBlockState(BlockPos pos) {
        return this.getBlockState(pos.getX(), pos.getY(), pos.getZ());
    }

    public IBlockState getBlockState(int x, int y, int z) {
        ClonedChunkSection section = this.getSection(x >> 4, y >> 4, z >> 4);
        return section == null ? Blocks.air.getDefaultState() : section.getBlockState(x & 15, y & 15, z & 15);
    }

    @Override
    public TileEntity getTileEntity(BlockPos pos) {
        ClonedChunkSection section = this.getSection(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
        return section == null ? null : section.getTileEntity(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
    }

    @Override
    public int getCombinedLight(BlockPos pos, int ambientLight) {
        return this.getCombinedLight(pos.getX(), pos.getY(), pos.getZ(), ambientLight);
    }

    public int getCombinedLight(int x, int y, int z, int ambientLight) {
        int cached = this.getCachedLight(x, y, z);
        int sky = cached >> 4;
        int block = Math.max(cached & 15, ambientLight);
        return sky << 20 | block << 4;
    }

    private int getCachedLight(int x, int y, int z) {
        int index = this.getCacheIndex(x, y, z);
        if (index < 0) {
            return this.getBrightness(EnumSkyBlock.SKY, x, y, z) << 4 | this.getBrightness(EnumSkyBlock.BLOCK, x, y, z);
        }

        int light = this.lightCache[index];
        if (light < 0) {
            light = this.getBrightness(EnumSkyBlock.SKY, x, y, z) << 4 | this.getBrightness(EnumSkyBlock.BLOCK, x, y, z);
            this.lightCache[index] = (short)light;
        }
        return light;
    }

    private int getBrightness(EnumSkyBlock type, int x, int y, int z) {
        if (type == EnumSkyBlock.SKY && !this.hasSky) {
            return 0;
        }

        if (y < 0 || y >= 256) {
            return type.defaultLightValue;
        }

        if (!this.getBlockState(x, y, z).getBlock().getUseNeighborBrightness()) {
            return this.getLight(type, x, y, z);
        }

        int light = this.getLight(type, x - 1, y, z);
        light = Math.max(light, this.getLight(type, x + 1, y, z));
        light = Math.max(light, this.getLight(type, x, y - 1, z));
        light = Math.max(light, this.getLight(type, x, y + 1, z));
        light = Math.max(light, this.getLight(type, x, y, z - 1));
        return Math.max(light, this.getLight(type, x, y, z + 1));
    }

    private int getLight(EnumSkyBlock type, int x, int y, int z) {
        ClonedChunkSection section = this.getSection(x >> 4, y >> 4, z >> 4);
        return section == null ? type.defaultLightValue : section.getLight(type, x & 15, y & 15, z & 15);
    }

    @Override
    public BiomeGenBase getBiomeGenForCoords(BlockPos pos) {
        return this.getBiome(pos.getX(), pos.getZ());
    }

    public BiomeGenBase getBiome(int x, int z) {
        ClonedChunkSection section = this.getSection(x >> 4, this.origin.y(), z >> 4);
        return section == null ? BiomeGenBase.plains : section.getBiome(x & 15, z & 15);
    }

    public int getBiomeColor(BlockPos pos, BiomeColorSource type) {
        return this.biomeColorCache.getColor(type, pos.getX(), pos.getY(), pos.getZ());
    }

    @Override
    public boolean isAirBlock(BlockPos pos) {
        return this.getBlockState(pos).getBlock().getMaterial() == Material.air;
    }

    @Override
    public boolean extendedLevelsInChunkCache() {
        return false;
    }

    @Override
    public int getStrongPower(BlockPos pos, EnumFacing direction) {
        IBlockState state = this.getBlockState(pos);
        return state.getBlock().getStrongPower(this, pos, state, direction);
    }

    @Override
    public WorldType getWorldType() {
        return this.generatorType;
    }

    private ClonedChunkSection getSection(int x, int y, int z) {
        int localX = x - this.origin.x() + 1;
        int localY = y - this.origin.y() + 1;
        int localZ = z - this.origin.z() + 1;
        if ((localX | localY | localZ) < 0 || localX >= SECTION_LENGTH || localY >= SECTION_LENGTH || localZ >= SECTION_LENGTH) {
            return null;
        }
        return this.sections[getSectionIndex(localX, localY, localZ)];
    }

    private int getCacheIndex(int x, int y, int z) {
        int localX = x - this.origin.minX() + 2;
        int localY = y - this.origin.minY() + 2;
        int localZ = z - this.origin.minZ() + 2;
        return (localX | localY | localZ) < 0 || localX >= 20 || localY >= 20 || localZ >= 20
                ? -1 : (localY * 20 + localZ) * 20 + localX;
    }

    private static int getSectionIndex(int x, int y, int z) {
        return (x * SECTION_LENGTH + y) * SECTION_LENGTH + z;
    }
}
