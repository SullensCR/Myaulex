package myau.argentum.world.cloned;

import it.unimi.dsi.fastutil.shorts.Short2ObjectMap;
import it.unimi.dsi.fastutil.shorts.Short2ObjectOpenHashMap;
import org.embeddedt.embeddium.impl.util.position.SectionPos;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.chunk.NibbleArray;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import java.util.Arrays;

final class ClonedChunkSection {
    private static final char AIR_STATE_ID = (char)Block.BLOCK_STATE_IDS.get(Blocks.air.getDefaultState());

    private final SectionPos position;
    private final char[] blockStates;
    private final short[] nonAirRows;
    private final byte[] blockLight;
    private final byte[] skyLight;
    private final byte[] emptySectionSkyLight;
    private final boolean hasLightData;
    private final Short2ObjectMap<TileEntity> blockEntities = new Short2ObjectOpenHashMap<>();
    private final byte[] biomes;
    private final boolean hasSky;

    ClonedChunkSection(World world, int sectionX, int sectionY, int sectionZ) {
        this.position = new SectionPos(sectionX, sectionY, sectionZ);

        Chunk chunk = world.getChunkFromChunkCoords(sectionX, sectionZ);
        ExtendedBlockStorage source = getSection(chunk, sectionY);
        this.hasSky = !world.provider.getHasNoSky();

        if (source == null || source.isEmpty()) {
            this.blockStates = null;
            this.nonAirRows = null;
        } else {
            this.blockStates = Arrays.copyOf(source.getData(), source.getData().length);
            this.nonAirRows = computeNonAirRows(this.blockStates);
        }

        if (source == null) {
            this.hasLightData = false;
            this.blockLight = null;
            this.skyLight = null;
            this.emptySectionSkyLight = createEmptySectionSkyLight(chunk, sectionY, this.hasSky);
        } else {
            this.hasLightData = true;
            this.blockLight = copy(source.getBlocklightArray());
            this.skyLight = this.hasSky && source.getSkylightArray() != null ? copy(source.getSkylightArray()) : null;
            this.emptySectionSkyLight = null;
        }

        this.biomes = Arrays.copyOf(chunk.getBiomeArray(), 256);
        copyBlockEntities(chunk, sectionY);
    }

    private static ExtendedBlockStorage getSection(Chunk chunk, int sectionY) {
        ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();
        return sectionY >= 0 && sectionY < sections.length ? sections[sectionY] : null;
    }

    private static short[] computeNonAirRows(char[] blockStates) {
        short[] rows = new short[256];

        for (int i = 0; i < blockStates.length; i++) {
            if (blockStates[i] != AIR_STATE_ID) {
                // i >> 4 is the row and i & 15 is x
                rows[i >> 4] |= (short)(1 << (i & 15));
            }
        }

        return rows;
    }

    private static byte[] copy(NibbleArray source) {
        return Arrays.copyOf(source.getData(), source.getData().length);
    }

    private static byte[] createEmptySectionSkyLight(Chunk chunk, int sectionY, boolean hasSky) {
        if (!hasSky || sectionY < 0 || sectionY >= 16) {
            return null;
        }

        byte[] minLitY = new byte[256];
        int minY = sectionY << 4;
        int[] heightMap = chunk.getHeightMap();

        for (int i = 0; i < 256; i++) {
            minLitY[i] = (byte) Math.clamp(heightMap[i] - minY, 0, 17);
        }

        return minLitY;
    }

    private void copyBlockEntities(Chunk chunk, int sectionY) {
        if (this.blockStates == null) {
            return;
        }

        int chunkBaseX = this.position.x() << 4;
        int chunkBaseZ = this.position.z() << 4;

        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int row = this.nonAirRows[y << 4 | z] & 0xFFFF; row != 0; row &= row - 1) {
                    int x = Integer.numberOfTrailingZeros(row);
                    if (!getBlockState(x, y, z).getBlock().hasTileEntity()) {
                        continue;
                    }

                    // Tile entities remain client-thread-only references; never change their positions during capture.
                    BlockPos pos = new BlockPos(chunkBaseX + x, sectionY << 4 | y, chunkBaseZ + z);

                    TileEntity be = chunk.getTileEntity(pos, Chunk.EnumCreateEntityType.IMMEDIATE);

                    if (be != null) {
                        this.blockEntities.put(packLocal(x, y, z), be);
                    }
                }
            }
        }
    }

    IBlockState getBlockState(int x, int y, int z) {
        if (this.blockStates == null) {
            return Blocks.air.getDefaultState();
        }
        IBlockState state = Block.BLOCK_STATE_IDS.getByValue(this.blockStates[y << 8 | z << 4 | x]);
        return state == null ? Blocks.air.getDefaultState() : state;
    }

    int getNonAirRow(int y, int z) {
        return this.nonAirRows == null ? 0 : this.nonAirRows[y << 4 | z] & 0xFFFF;
    }

    TileEntity getTileEntity(int x, int y, int z) {
        return this.blockEntities.get(packLocal(x, y, z));
    }

    int getLight(EnumSkyBlock type, int x, int y, int z) {
        if (this.hasLightData) {
            byte[] light = type == EnumSkyBlock.SKY ? this.skyLight : this.blockLight;
            if (light == null) {
                return 0;
            }
            int index = y << 8 | z << 4 | x;
            return light[index >> 1] >> ((index & 1) << 2) & 15;
        }

        if (type != EnumSkyBlock.SKY || !this.hasSky) {
            return 0;
        }
        if (this.position.y() < 0 || this.position.y() >= 16) {
            return EnumSkyBlock.SKY.defaultLightValue;
        }
        if (this.emptySectionSkyLight == null) {
            return 0;
        }
        return y >= this.emptySectionSkyLight[z << 4 | x] ? EnumSkyBlock.SKY.defaultLightValue : 0;
    }

    BiomeGenBase getBiome(int x, int z) {
        return BiomeGenBase.getBiomeFromBiomeList(this.biomes[z << 4 | x] & 255, BiomeGenBase.plains);
    }

    SectionPos getPosition() {
        return this.position;
    }

    private static short packLocal(int x, int y, int z) {
        return (short)((x & 15) << 8 | (z & 15) << 4 | y & 15);
    }
}
