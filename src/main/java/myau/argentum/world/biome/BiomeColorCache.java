package myau.argentum.world.biome;

import net.minecraft.util.BlockPos;
import net.minecraft.world.biome.BiomeGenBase;
import myau.argentum.api.world.biome.BiomeColorSource;
import myau.argentum.world.cloned.ChunkRenderContext;

public final class BiomeColorCache extends org.embeddedt.embeddium.impl.biome.BiomeColorCache<BiomeGenBase, BiomeColorSource> {
    private final Source source;
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    public BiomeColorCache(int blendRadius) {
        this(new Source(), blendRadius);
    }

    private BiomeColorCache(Source source, int blendRadius) {
        super(source::getBiome, blendRadius);
        this.source = source;
    }

    public void update(ChunkRenderContext context) {
        this.source.context = context;
        super.update(context.origin());
    }

    @Override
    protected int resolveColor(BiomeColorSource resolver, BiomeGenBase biome, int x, int y, int z) {
        this.cursor.set(x, y, z);
        return resolver.resolve(biome, this.cursor);
    }

    public enum ColorType implements BiomeColorSource {
        GRASS {
            @Override
            public int resolve(BiomeGenBase biome, BlockPos pos) {
                return biome.getGrassColorAtPos(pos);
            }
        },
        FOLIAGE {
            @Override
            public int resolve(BiomeGenBase biome, BlockPos pos) {
                return biome.getFoliageColorAtPos(pos);
            }
        },
        WATER {
            @Override
            public int resolve(BiomeGenBase biome, BlockPos pos) {
                return biome.waterColorMultiplier;
            }
        }
    }

    private static final class Source {
        private ChunkRenderContext context;

        private BiomeGenBase getBiome(int x, int y, int z) {
            return this.context.getBiome(x, z);
        }
    }
}
