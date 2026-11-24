package myau.argentum.render.terrain.compile.pipeline;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.block.BlockDoublePlant;
import net.minecraft.block.BlockOldLeaf;
import net.minecraft.block.BlockPlanks;
import net.minecraft.block.BlockStairs;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumWorldBlockLayer;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import org.embeddedt.embeddium.api.util.ColorARGB;
import org.embeddedt.embeddium.api.util.ColorMixer;
import org.embeddedt.embeddium.impl.model.light.LightMode;
import org.embeddedt.embeddium.impl.model.light.LightPipeline;
import org.embeddedt.embeddium.impl.model.light.LightPipelineProvider;
import org.embeddedt.embeddium.impl.model.light.data.QuadLightData;
import org.embeddedt.embeddium.impl.model.quad.BakedQuadView;
import org.embeddedt.embeddium.impl.model.quad.properties.ModelQuadFacing;
import org.embeddedt.embeddium.impl.model.quad.properties.ModelQuadFlags;
import org.embeddedt.embeddium.impl.model.quad.properties.ModelQuadOrientation;
import org.embeddedt.embeddium.impl.render.chunk.ChunkColorWriter;
import org.embeddedt.embeddium.impl.render.chunk.compile.ChunkBuildBuffers;
import org.embeddedt.embeddium.impl.render.chunk.compile.pipeline.BakedQuadGroupAnalyzer;
import org.embeddedt.embeddium.impl.render.chunk.terrain.material.Material;
import org.embeddedt.embeddium.impl.render.chunk.vertex.format.ChunkVertexEncoder;
import org.embeddedt.embeddium.impl.util.ModelQuadUtil;
import myau.argentum.api.world.biome.BiomeColorSource;
import myau.argentum.render.terrain.compile.ArgentumChunkBuildContext;
import myau.argentum.render.terrain.compile.PrimitiveBuiltRenderSectionData;
import myau.argentum.world.biome.BiomeColorCache;
import myau.argentum.world.cloned.ChunkRenderContext;

import java.util.Arrays;
import java.util.List;

public final class FastBlockRenderer {
    private static final EnumFacing[] DIRECTIONS = EnumFacing.values();

    private final ArgentumChunkBuildContext context;
    private final LightPipelineProvider lighters;
    private final QuadLightData quadLight = new QuadLightData();
    private final int[] colors = new int[4];
    private final ChunkVertexEncoder.Vertex[] vertices = ChunkVertexEncoder.Vertex.uninitializedQuad();
    private final ModelQuadOrientation[] orientations = new ModelQuadOrientation[DIRECTIONS.length];
    private final BakedQuadGroupAnalyzer analyzer = new BakedQuadGroupAnalyzer();
    private final FaceCoverage faceCoverage = new FaceCoverage();
    private final int defaultRenderingFlags;
    private final BlockPos.MutableBlockPos neighborPos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos colorPos = new BlockPos.MutableBlockPos();
    private BlockRendererDispatcher blockRenderDispatcher;
    private boolean ambientOcclusion;
    private float offsetX;
    private float offsetY;
    private float offsetZ;

    public FastBlockRenderer(ArgentumChunkBuildContext context, LightPipelineProvider lighters) {
        this.context = context;
        this.lighters = lighters;
        int flags = BakedQuadGroupAnalyzer.USE_ALL_THINGS;
        if (!context.renderPassOptimization) {
            flags &= ~BakedQuadGroupAnalyzer.USE_RENDER_PASS_OPTIMIZATION;
        }
        this.defaultRenderingFlags = flags;
        this.analyzer.setDefaultRenderingFlags(flags);
    }

    public void beginSection() {
        this.blockRenderDispatcher = this.context.dispatcher;
        this.ambientOcclusion = this.context.ambientOcclusion;
    }

    public void render(IBlockState state, BlockPos pos, ChunkRenderContext world, EnumWorldBlockLayer layer,
                       ChunkBuildBuffers buffers, PrimitiveBuiltRenderSectionData renderData) {
        Arrays.fill(this.orientations, null);
        this.analyzer.setDefaultRenderingFlags(this.defaultRenderingFlags);

        Block block = state.getBlock();
        IBakedModel model = this.context.prepareModel(this.blockRenderDispatcher.getModelFromBlockState(state, world, pos));
        Material material = buffers.getRenderPassConfiguration().getMaterialForRenderType(layer);
        boolean smooth = this.ambientOcclusion && block.getLightValue() == 0 && model.isAmbientOcclusion();
        LightPipeline lighter = this.lighters.getLighter(smooth ? LightMode.SMOOTH : LightMode.FLAT);
        BiomeColorSource colorType = getBiomeColorType(state, world, pos);
        this.setOffset(state, pos, smooth);

        for (EnumFacing direction : DIRECTIONS) {
            List<BakedQuad> quads = model.getFaceQuads(direction);
            if (quads.isEmpty()) continue;

            this.neighborPos.set(pos.getX() + direction.getFrontOffsetX(), pos.getY() + direction.getFrontOffsetY(), pos.getZ() + direction.getFrontOffsetZ());
            if (!block.shouldSideBeRendered(world, this.neighborPos, direction)) continue;
            if (this.isHiddenByNeighbor(model, pos, world, direction)) continue;

            int flags = this.analyzer.getFlagsForRendering(direction.celeritas$toFacing(), BakedQuadView.ofList(quads));
            this.renderQuads(quads, pos, state, world, lighter, direction, flags, colorType, material, buffers, renderData);
        }

        List<BakedQuad> quads = model.getGeneralQuads();
        if (!quads.isEmpty()) {
            int flags = this.analyzer.getFlagsForRendering(ModelQuadFacing.UNASSIGNED, BakedQuadView.ofList(quads));
            this.renderQuads(quads, pos, state, world, lighter, null, flags, colorType, material, buffers, renderData);
        }
    }

    private boolean isHiddenByNeighbor(IBakedModel model, BlockPos pos, ChunkRenderContext world, EnumFacing direction) {
        IBlockState neighbor = world.getBlockState(this.neighborPos);
        Block block = neighbor.getBlock();
        if (block == Blocks.air || block.getRenderType() != 3 || block.getBlockLayer() == EnumWorldBlockLayer.TRANSLUCENT
                || block.getOffsetType() != Block.EnumOffsetType.NONE) {
            return false;
        }
        // a stair's shape follows blocks two away from us, which only rebuild its own section
        if (block instanceof BlockStairs && ((pos.getX() ^ this.neighborPos.getX() | pos.getY() ^ this.neighborPos.getY()
                | pos.getZ() ^ this.neighborPos.getZ()) >> 4) != 0) {
            return false;
        }
        return this.faceCoverage.isHidden(model, this.context.prepareModel(this.blockRenderDispatcher.getModelFromBlockState(neighbor, world, this.neighborPos)), direction);
    }

    private void renderQuads(List<BakedQuad> quads, BlockPos pos, IBlockState colorState, ChunkRenderContext world,
                             LightPipeline lighter, EnumFacing cullFace, int flags, BiomeColorSource colorType,
                             Material material,
                             ChunkBuildBuffers buffers, PrimitiveBuiltRenderSectionData renderData) {
        ModelQuadFacing cull = cullFace == null ? ModelQuadFacing.UNASSIGNED : cullFace.celeritas$toFacing();
        for (int i = 0; i < quads.size(); i++) {
            BakedQuad quad = quads.get(i);
            BakedQuadView view = BakedQuadView.of(quad);
            TextureAtlasSprite sprite = (TextureAtlasSprite)view.celeritas$getSprite();

            lighter.calculate(view, pos.getX(), pos.getY(), pos.getZ(), this.quadLight, cull, view.getLightFace(), true, false);

            if (quad.hasTintIndex()) {
                if (colorType != null && this.context.biomeBlendRadius > 0) {
                    this.getVertexColors(world, pos, view, colorType);
                } else {
                    Block colorBlock = colorState.getBlock();
                    int color;
                    if (colorBlock == world.getBlockState(pos).getBlock()) {
                        color = colorBlock.colorMultiplier(world, pos, quad.getTintIndex());
                    } else if (colorType != null) {
                        color = world.getBiomeColor(pos, colorType);
                    } else {
                        color = colorBlock.getRenderColor(colorState);
                    }
                    if (this.context.anaglyph) color = TextureUtil.anaglyphColor(color);
                    Arrays.fill(this.colors, 0xFF000000 | ColorARGB.toABGR(color));
                }
            } else {
                Arrays.fill(this.colors, -1);
            }

            ModelQuadOrientation orientation = ModelQuadOrientation.NORMAL;
            if ((flags & BakedQuadGroupAnalyzer.USE_REORIENTING) != 0) {
                int index = cullFace == null ? -1 : cullFace.ordinal();
                orientation = index < 0 ? ModelQuadOrientation.NORMAL : this.orientations[index];
                if (orientation == null) {
                    this.orientations[index] = orientation = ModelQuadOrientation.orientByBrightness(this.quadLight.br, this.quadLight.lm);
                }
            }

            // only repass a quad when its whole group agrees; a stack that goes translucent-then-opaque
            // would otherwise get its layers split across passes and drawn in the wrong order
            Material selected = (flags & BakedQuadGroupAnalyzer.USE_RENDER_PASS_OPTIMIZATION) != 0
                    && (view.getFlags() & ModelQuadFlags.IS_PASS_OPTIMIZABLE) != 0
                    ? this.context.selectMaterial(material, sprite) : material;
            if (sprite != null && sprite.hasAnimationMetadata()) renderData.animatedSprites.add(sprite);
            this.writeQuad(view, pos, selected, orientation, buffers);
        }
    }

    private static BiomeColorCache.ColorType getBiomeColorType(IBlockState state, ChunkRenderContext world, BlockPos pos) {
        Block block = state.getBlock();
        if (block == Blocks.grass || block == Blocks.tallgrass || block == Blocks.reeds) {
            return BiomeColorCache.ColorType.GRASS;
        }
        if (block == Blocks.double_plant) {
            BlockDoublePlant.EnumPlantType variant = Blocks.double_plant.getVariant(world, pos);
            return variant == BlockDoublePlant.EnumPlantType.GRASS || variant == BlockDoublePlant.EnumPlantType.FERN
                    ? BiomeColorCache.ColorType.GRASS : null;
        }
        if (block == Blocks.leaves) {
            BlockPlanks.EnumType variant = state.getValue(BlockOldLeaf.VARIANT);
            return variant == BlockPlanks.EnumType.SPRUCE || variant == BlockPlanks.EnumType.BIRCH
                    ? null : BiomeColorCache.ColorType.FOLIAGE;
        }
        if (block == Blocks.leaves2 || block == Blocks.vine) {
            return BiomeColorCache.ColorType.FOLIAGE;
        }
        return null;
    }

    private void getVertexColors(ChunkRenderContext world, BlockPos pos, BakedQuadView quad, BiomeColorSource colorType) {
        for (int vertex = 0; vertex < 4; vertex++) {
            float x = quad.getX(vertex) - 0.5F;
            float z = quad.getZ(vertex) - 0.5F;
            int minX = MathHelper.floor_float(x);
            int minY = MathHelper.floor_float(quad.getY(vertex) - 0.5F);
            int minZ = MathHelper.floor_float(z);
            int worldX = pos.getX() + minX;
            int worldY = pos.getY() + minY;
            int worldZ = pos.getZ() + minZ;

            int c00 = world.getBiomeColor(this.colorPos.set(worldX, worldY, worldZ), colorType);
            int c01 = world.getBiomeColor(this.colorPos.set(worldX, worldY, worldZ + 1), colorType);
            int c10 = world.getBiomeColor(this.colorPos.set(worldX + 1, worldY, worldZ), colorType);
            int c11 = world.getBiomeColor(this.colorPos.set(worldX + 1, worldY, worldZ + 1), colorType);
            int z0 = c00 == c01 ? c00 : ColorMixer.mix(c01, c00, z - minZ);
            int z1 = c10 == c11 ? c10 : ColorMixer.mix(c11, c10, z - minZ);
            int color = z0 == z1 ? z0 : ColorMixer.mix(z1, z0, x - minX);

            if (this.context.anaglyph) color = TextureUtil.anaglyphColor(color);
            this.colors[vertex] = 0xFF000000 | ColorARGB.toABGR(color);
        }
    }

    private void writeQuad(BakedQuadView quad, BlockPos pos, Material material, ModelQuadOrientation orientation, ChunkBuildBuffers buffers) {
        int localX = pos.getX() & 15;
        int localY = pos.getY() & 15;
        int localZ = pos.getZ() & 15;
        int normal = quad.getComputedFaceNormal();
        // the light face, not the normal face: a cross-model quad's normal face is UNASSIGNED, which packs to zero
        int vanillaNormal = quad.getLightFace().getPackedNormal();

        for (int destination = 0; destination < 4; destination++) {
            int source = orientation.getVertexIndex(destination);
            ChunkVertexEncoder.Vertex vertex = this.vertices[destination];
            vertex.x = localX + quad.getX(source) + this.offsetX;
            vertex.y = localY + quad.getY(source) + this.offsetY;
            vertex.z = localZ + quad.getZ(source) + this.offsetZ;
            vertex.color = ChunkColorWriter.EMBEDDIUM.writeColor(ModelQuadUtil.mixARGBColors(this.colors[source], quad.getColor(source)), this.quadLight.br[source]);
            vertex.u = quad.getTexU(source);
            vertex.v = quad.getTexV(source);
            vertex.light = this.quadLight.lm[source];
            vertex.vanillaNormal = vanillaNormal;
            vertex.trueNormal = normal;
        }

        buffers.get(material).getVertexBuffer(quad.getNormalFace()).push(this.vertices, material);
    }

    public static BlockPos offsetPos(IBlockState state, BlockPos pos) {
        return state.getBlock() instanceof BlockDoublePlant && state.getValue(BlockDoublePlant.HALF) == BlockDoublePlant.EnumBlockHalf.UPPER ? pos.down() : pos;
    }

    private void setOffset(IBlockState state, BlockPos pos, boolean smooth) {
        Block block = state.getBlock();
        this.offsetX = this.offsetY = this.offsetZ = 0.0F;
        if (block.getOffsetType() == Block.EnumOffsetType.NONE) return;

        long seed = smooth ? MathHelper.getPositionRandom(offsetPos(state, pos)) : MathHelper.getCoordinateRandom(pos.getX(), 0, pos.getZ());
        this.offsetX = (((seed >> 16) & 15L) / 15.0F - 0.5F) * 0.5F;
        this.offsetZ = (((seed >> 24) & 15L) / 15.0F - 0.5F) * 0.5F;
        if (block.getOffsetType() == Block.EnumOffsetType.XYZ) {
            this.offsetY = (((seed >> 20) & 15L) / 15.0F - 1.0F) * 0.2F;
        }
    }
}
