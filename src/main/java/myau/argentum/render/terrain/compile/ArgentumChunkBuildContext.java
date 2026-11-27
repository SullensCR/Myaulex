package myau.argentum.render.terrain.compile;

import org.embeddedt.embeddium.impl.model.light.DiffuseProvider;
import org.embeddedt.embeddium.impl.model.light.LightPipelineProvider;
import org.embeddedt.embeddium.impl.model.quad.properties.ModelQuadFacing;
import org.embeddedt.embeddium.impl.render.chunk.RenderPassConfiguration;
import org.embeddedt.embeddium.impl.render.chunk.compile.ChunkBuildBuffers;
import org.embeddedt.embeddium.impl.render.chunk.compile.ChunkBuildContext;
import org.embeddedt.embeddium.impl.render.chunk.terrain.material.Material;
import org.embeddedt.embeddium.impl.render.chunk.sprite.SpriteTransparencyLevel;
import org.embeddedt.embeddium.impl.render.chunk.vertex.format.ChunkVertexEncoder;
import org.embeddedt.embeddium.impl.util.QuadUtil;
import org.lwjgl.opengl.GL11C;

import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumWorldBlockLayer;
import net.minecraft.util.BlockPos;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;

import java.nio.IntBuffer;
import java.util.Set;
import myau.argentum.render.terrain.compile.light.LightDataCache;
import myau.argentum.render.terrain.compile.light.SmoothFluidLighter;
import myau.argentum.render.terrain.compile.pipeline.FastBlockRenderer;
import myau.argentum.world.biome.BiomeColorCache;
import myau.argentum.world.cloned.ChunkRenderContext;
import myau.argentum.render.blockentity.BakedTextureRegion;
import myau.argentum.render.blockentity.BakedBlockEntitySnapshot;
import myau.argentum.render.blockentity.BlockEntityBaker;

public class ArgentumChunkBuildContext extends ChunkBuildContext {
    private static final EnumWorldBlockLayer[] LAYERS = EnumWorldBlockLayer.values();

    private final WorldRenderer[] layerBuffers = new WorldRenderer[LAYERS.length];
    private final boolean[] usedLayerBuffers = new boolean[LAYERS.length];
    private final TextureMap.SpriteLookup spriteLookup;
    private final RenderPassConfiguration<?> renderPassConfiguration;
    private final LightDataCache lightCache = new LightDataCache();
    private final short[] renderLightCache = new short[20 * 20 * 20];
    private final BiomeColorCache biomeColorCache;
    public final boolean renderPassOptimization;
    public final int biomeBlendRadius;
    public final boolean ambientOcclusion;
    public final boolean anaglyph;
    public final net.minecraft.client.renderer.BlockRendererDispatcher dispatcher;
    private final LightPipelineProvider lighters = new LightPipelineProvider(this.lightCache, DiffuseProvider.NONE, true);
    private final FastBlockRenderer blockRenderer;
    private final BlockEntityBaker blockEntityBaker;
    private final SmoothFluidLighter fluidLighter = new SmoothFluidLighter(this.lighters);
    private final Set<net.minecraft.client.resources.model.IBakedModel> preparedModels = new ReferenceOpenHashSet<>();
    private final Set<Block> failedBlocks = new ReferenceOpenHashSet<>();
    private int originX;
    private int originY;
    private int originZ;

    public ArgentumChunkBuildContext(RenderPassConfiguration<?> renderPassConfiguration, TextureMap atlas, net.minecraft.client.renderer.BlockRendererDispatcher dispatcher, boolean ambientOcclusion, boolean anaglyph, int biomeBlendRadius, boolean renderPassOptimization) {
        this(renderPassConfiguration,java.util.Objects.requireNonNull(atlas).argentum$snapshotLookup(),
            java.util.Objects.requireNonNull(dispatcher).argentum$snapshot(atlas),ambientOcclusion,anaglyph,biomeBlendRadius,renderPassOptimization,java.util.Map.of());
    }

    public ArgentumChunkBuildContext(RenderPassConfiguration<?> renderPassConfiguration, TextureMap atlas,
            net.minecraft.client.renderer.BlockRendererDispatcher dispatcher, boolean ambientOcclusion, boolean anaglyph,
            int biomeBlendRadius, boolean renderPassOptimization, java.util.Map<String, BakedTextureRegion> blockEntityRegions) {
        this(renderPassConfiguration,java.util.Objects.requireNonNull(atlas).argentum$snapshotLookup(),
                java.util.Objects.requireNonNull(dispatcher).argentum$snapshot(atlas),ambientOcclusion,anaglyph,
                biomeBlendRadius,renderPassOptimization,blockEntityRegions);
    }

    public ArgentumChunkBuildContext(RenderPassConfiguration<?> renderPassConfiguration, TextureMap.SpriteLookup sprites,
            net.minecraft.client.renderer.BlockRendererDispatcher capturedDispatcher, boolean ambientOcclusion, boolean anaglyph, int biomeBlendRadius, boolean renderPassOptimization) {
        this(renderPassConfiguration,sprites,capturedDispatcher,ambientOcclusion,anaglyph,biomeBlendRadius,renderPassOptimization,java.util.Map.of());
    }

    public ArgentumChunkBuildContext(RenderPassConfiguration<?> renderPassConfiguration, TextureMap.SpriteLookup sprites,
            net.minecraft.client.renderer.BlockRendererDispatcher capturedDispatcher, boolean ambientOcclusion, boolean anaglyph, int biomeBlendRadius, boolean renderPassOptimization,
            java.util.Map<String, BakedTextureRegion> blockEntityRegions) {
        super(renderPassConfiguration);
        this.renderPassConfiguration = renderPassConfiguration;
        this.spriteLookup = java.util.Objects.requireNonNull(sprites);
        this.dispatcher = java.util.Objects.requireNonNull(capturedDispatcher);
        this.ambientOcclusion = ambientOcclusion;
        this.anaglyph = anaglyph;
        this.biomeBlendRadius = Math.clamp(biomeBlendRadius, 0, 14);
        this.renderPassOptimization = renderPassOptimization;
        this.biomeColorCache = new BiomeColorCache(this.biomeBlendRadius);
        this.blockRenderer = new FastBlockRenderer(this, this.lighters);
        this.blockEntityBaker = new BlockEntityBaker(blockEntityRegions, myau.argentum.render.blockentity.BakedBlockEntities.christmas());
    }

    public BlockEntityBaker.BakeOutcome bakeBlockEntity(BakedBlockEntitySnapshot snapshot, ChunkRenderContext world, ChunkBuildBuffers buffers,
                                   java.util.Map<BakedBlockEntitySnapshot.Position, BakedBlockEntitySnapshot.Value> neighbors) {
        return this.blockEntityBaker.bake(snapshot, world, neighbors, buffers);
    }

    public boolean bakeFrame(BakedBlockEntitySnapshot snapshot, ChunkRenderContext world, ChunkBuildBuffers buffers,
                             PrimitiveBuiltRenderSectionData data, int originX, int originY, int originZ) {
        return this.blockEntityBaker.bakeFrame(snapshot, world, buffers, data, originX, originY, originZ);
    }

    public void beginSection(ChunkRenderContext world, int x, int y, int z) {
        this.resetLayerBuffers();
        this.originX = x;
        this.originY = y;
        this.originZ = z;
        this.biomeColorCache.update(world);
        world.resetCaches(this.renderLightCache, this.biomeColorCache);
        this.lightCache.reset(world, x, y, z);
        this.lighters.reset();
        this.blockRenderer.beginSection();
        this.fluidLighter.beginSection(this.ambientOcclusion);
    }

    public FastBlockRenderer getBlockRenderer() {
        return this.blockRenderer;
    }


    public void warnBlockFailure(IBlockState state, BlockPos pos, RuntimeException exception) {
        if (this.failedBlocks.add(state.getBlock())) {
            org.apache.logging.log4j.LogManager.getLogger("Argentum").warn("Skipping {} at {} while building chunk meshes", state, pos, exception);
        }
    }

    public void renderFluid(IBlockState state, BlockPos pos, ChunkRenderContext world, EnumWorldBlockLayer layer) {
        WorldRenderer buffer = this.getBuffer(layer);
        int firstVertex = buffer.getVertexCount();
        this.dispatcher.renderBlock(state, pos, world, buffer);
        this.fluidLighter.relight(buffer, firstVertex, state, pos, this.originX, this.originY, this.originZ);
    }

    public WorldRenderer getBuffer(EnumWorldBlockLayer layer) {
        int index = layer.ordinal();
        WorldRenderer buffer = this.layerBuffers[index];
        if (buffer == null) {
            buffer = new WorldRenderer(getInitialBufferSize(layer) * 1024 / Integer.BYTES);
            this.layerBuffers[index] = buffer;
        }
        if (!this.usedLayerBuffers[index]) {
            buffer.begin(GL11C.GL_QUADS, DefaultVertexFormats.BLOCK);
            buffer.setTranslation(-this.originX, -this.originY, -this.originZ);
            this.usedLayerBuffers[index] = true;
        }
        return buffer;
    }

    public void finishSection(ChunkBuildBuffers buffers) {
        for (EnumWorldBlockLayer layer : LAYERS) {
            this.finishLayer(layer, buffers);
        }
    }

    public void finishLayer(EnumWorldBlockLayer layer, ChunkBuildBuffers buffers) {
        int index = layer.ordinal();
        if (!this.usedLayerBuffers[index]) {
            return;
        }

        WorldRenderer buffer = this.layerBuffers[index];
        buffer.finishDrawing();
        this.usedLayerBuffers[index] = false;
        try {
            this.copyRawBuffer(buffer.getByteBuffer().asIntBuffer(), buffer.getVertexCount(), buffers,
                    buffers.getRenderPassConfiguration().getMaterialForRenderType(layer)
            );
        } finally {
            buffer.reset();
            buffer.setTranslation(0, 0, 0);
        }
    }

    // what size should the buffer for this layer be? in kib
    private static int getInitialBufferSize(EnumWorldBlockLayer layer) {
		return switch(layer) {
		    case SOLID, CUTOUT_MIPPED -> 512;
		    case TRANSLUCENT -> 128;
		    default -> 32;
	    };
    }

    private final ChunkVertexEncoder.Vertex[] vertices = ChunkVertexEncoder.Vertex.uninitializedQuad();

    public void copyRawBuffer(IntBuffer rawBuffer, int vertexCount, ChunkBuildBuffers buffers, Material material) {
        if (vertexCount == 0) {
            return;
        }

        // Require
        if ((vertexCount & 0x3) != 0) {
            throw new IllegalStateException();
        }

		outputQuads(rawBuffer, this.vertices, vertexCount / 4, buffers, material);
    }

    private void outputQuads(IntBuffer rawBuffer, ChunkVertexEncoder.Vertex[] vertices, int numQuads, ChunkBuildBuffers buffers, Material material) {
        int ptr = 0;
        for (int quadIdx = 0; quadIdx < numQuads; quadIdx++) {
            float uSum = 0, vSum = 0;
            for (int vIdx = 0; vIdx < 4; vIdx++) {
                var vertex = vertices[vIdx];
                vertex.x = Float.intBitsToFloat(rawBuffer.get(ptr++));
                vertex.y = Float.intBitsToFloat(rawBuffer.get(ptr++));
                vertex.z = Float.intBitsToFloat(rawBuffer.get(ptr++));

                vertex.color = rawBuffer.get(ptr++);

                float u = Float.intBitsToFloat(rawBuffer.get(ptr++));
                float v = Float.intBitsToFloat(rawBuffer.get(ptr++));
                vertex.u = u;
                uSum += u;
                vertex.v = v;
                vSum += v;
                vertex.light = rawBuffer.get(ptr++);
            }
            int trueNormal = QuadUtil.calculateNormal(vertices);
            for (int vIdx = 0; vIdx < 4; vIdx++) {
                vertices[vIdx].trueNormal = trueNormal;
            }
            ModelQuadFacing facing = QuadUtil.findNormalFace(trueNormal);
            TextureAtlasSprite sprite = this.spriteLookup.find(uSum * 0.25F, vSum * 0.25F);
            if (sprite != null && sprite.hasAnimationMetadata()
                    && buffers.getSectionContextBundle() instanceof PrimitiveBuiltRenderSectionData renderData) {
                renderData.animatedSprites.add(sprite);
            }
            Material selectedMaterial = this.selectMaterial(material, sprite);
            buffers.get(selectedMaterial).getVertexBuffer(facing).push(vertices, selectedMaterial);
        }
    }

    public net.minecraft.client.resources.model.IBakedModel prepareModel(net.minecraft.client.resources.model.IBakedModel model) {
        if (this.preparedModels.add(model)) {
            for (var face : net.minecraft.util.EnumFacing.values()) this.prepareQuads(model.getFaceQuads(face));
            this.prepareQuads(model.getGeneralQuads());
        }
        return model;
    }

    private void prepareQuads(java.util.List<net.minecraft.client.renderer.block.model.BakedQuad> quads) {
        for (var quad : quads) if (quad.celeritas$getSprite() == null) {
            float u = 0, v = 0;
            for (int i = 0; i < 4; i++) { u += quad.getTexU(i); v += quad.getTexV(i); }
            quad.argentum$setSprite(this.spriteLookup.find(u * 0.25f, v * 0.25f));
        }
    }

    public Material selectMaterial(Material material, TextureAtlasSprite sprite) {
        if (!this.renderPassOptimization || sprite == null || sprite.getClass() != TextureAtlasSprite.class || sprite.hasAnimationMetadata()) {
            return material;
        }

        SpriteTransparencyLevel transparency = sprite.embeddium$getTransparencyLevel();
        if (material == this.renderPassConfiguration.defaultTranslucentMaterial()
                && transparency != SpriteTransparencyLevel.TRANSLUCENT) {
            return this.renderPassConfiguration.defaultCutoutMippedMaterial();
        }
        if (transparency == SpriteTransparencyLevel.OPAQUE
                && material != this.renderPassConfiguration.defaultSolidMaterial()) {
            return this.renderPassConfiguration.defaultSolidMaterial();
        }
        return material;
    }

    public void resetLayerBuffers() {
        for (int i = 0; i < this.layerBuffers.length; i++) {
            if (this.usedLayerBuffers[i]) {
                WorldRenderer buffer = this.layerBuffers[i];
                try {
                    buffer.finishDrawing();
                } finally {
                    buffer.reset();
                    buffer.setTranslation(0, 0, 0);
                    this.usedLayerBuffers[i] = false;
                }
            }
        }
    }

    @Override
    public void cleanup() {
        this.resetLayerBuffers();
        super.cleanup();
    }
}
