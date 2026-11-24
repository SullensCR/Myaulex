package myau.argentum.render.terrain.compile.light;

import org.embeddedt.embeddium.impl.model.light.data.LightDataAccess;
import myau.argentum.world.cloned.ChunkRenderContext;

public final class LightDataCache extends LightDataAccess {
    private ChunkRenderContext world;

    public void reset(ChunkRenderContext world, int x, int y, int z) {
        this.world = world;
        super.reset(x, y, z);
    }

    @Override
    protected int compute(int x, int y, int z) {
        var block = this.world.getBlockState(x, y, z).getBlock();
        int luminance = block.getLightValue();
        boolean opaque = block.isVisuallyOpaque() && block.getLightOpacity() != 0;
        boolean fullOpaque = block.isOpaqueCube();
        boolean fullCube = block.isFullCube();

        int packedLight = fullOpaque && luminance == 0 ? 0 : this.world.getCombinedLight(x, y, z, luminance);
        int blockLight = packedLight >> 4 & 15;
        int skyLight = packedLight >> 20 & 15;
        float ao = luminance == 0 ? block.getAmbientOcclusionLightValue() : 1.0F;

        return packFC(fullCube) | packFO(fullOpaque) | packOP(opaque) | packAO(ao)
                | packLU(luminance) | packSL(skyLight) | packBL(blockLight);
    }
}
