package myau.argentum.api.world.biome;

import net.minecraft.util.BlockPos;
import net.minecraft.world.biome.BiomeGenBase;

public interface BiomeColorSource {
    int resolve(BiomeGenBase biome, BlockPos pos);
}
