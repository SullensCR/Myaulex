package myau.argentum.render.terrain;

import org.embeddedt.embeddium.impl.gl.device.CommandList;
import org.embeddedt.embeddium.impl.gl.device.RenderDevice;
import org.embeddedt.embeddium.impl.render.chunk.DefaultChunkRenderer;
import org.embeddedt.embeddium.impl.render.chunk.RenderPassConfiguration;
import org.embeddedt.embeddium.impl.render.chunk.RenderSection;
import org.embeddedt.embeddium.impl.render.chunk.RenderSectionManager;
import org.embeddedt.embeddium.impl.render.chunk.compile.ChunkBuildOutput;
import org.embeddedt.embeddium.impl.render.chunk.data.BuiltRenderSectionData;
import org.embeddedt.embeddium.impl.render.chunk.fog.FogService;
import org.embeddedt.embeddium.impl.render.chunk.compile.tasks.ChunkBuilderTask;
import org.embeddedt.embeddium.impl.render.chunk.occlusion.AsyncOcclusionMode;
import org.embeddedt.embeddium.impl.render.chunk.lists.SectionTicker;
import org.embeddedt.embeddium.impl.render.chunk.sprite.GenericSectionSpriteTicker;
import org.embeddedt.embeddium.impl.render.chunk.shader.ChunkFogMode;
import org.embeddedt.embeddium.impl.render.chunk.shader.ChunkShaderInterface;
import org.embeddedt.embeddium.impl.render.chunk.shader.ChunkShaderOptions;
import org.embeddedt.embeddium.impl.render.chunk.shader.ChunkShaderTextureSlot;
import org.embeddedt.embeddium.impl.render.chunk.vertex.format.ChunkVertexType;
import org.embeddedt.embeddium.impl.render.viewport.Viewport;
import org.embeddedt.embeddium.impl.util.position.SectionPos;
import myau.argentum.render.terrain.compile.ArgentumChunkBuildContext;
import myau.argentum.render.terrain.compile.PrimitiveBuiltRenderSectionData;
import myau.argentum.render.terrain.compile.task.ChunkBuilderMeshingTask;
import myau.argentum.render.terrain.fog.ArgentumFogService;
import myau.argentum.world.cloned.ChunkRenderContext;
import myau.argentum.world.cloned.ClonedChunkSectionCache;
import myau.argentum.render.blockentity.BakedTextureRegion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.BlockPos;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import java.util.List;

public class ArgentumRenderSectionManager extends RenderSectionManager {
    private final World world;
    private final ClonedChunkSectionCache sectionCache;
    private boolean deferringRebuild;
    private final TerrainBuildOwnership ownership=new TerrainBuildOwnership();
    private final boolean bakeBlockEntities;
    private final java.util.Map<String, BakedTextureRegion> blockEntityRegions;
    private final Minecraft client;
    @Override public void destroy(){
        ownership.retire();
        Throwable failure=null;
        try{super.destroy();}catch(RuntimeException|Error exception){failure=exception;}
        try{ownership.discard();}catch(RuntimeException|Error exception){failure=appendFailure(failure,exception);}
        for(var section:this.getAllRenderSections())if(section.getBuiltContext() instanceof PrimitiveBuiltRenderSectionData data)
            try{data.close();}catch(RuntimeException|Error exception){failure=appendFailure(failure,exception);}
        if(failure instanceof RuntimeException exception)throw exception;
        if(failure instanceof Error error)throw error;
    }
    private static Throwable appendFailure(Throwable failure,Throwable next){
        if(failure==null)return next;
        if(failure!=next)failure.addSuppressed(next);
        return failure;
    }
    @Override public void updateChunks(boolean immediate){
        super.updateChunks(immediate);
        myau.benchmark.BenchmarkRecorder.getInstance().recordQueueDepth(getBuilder().getScheduledJobCount(),ownership.pendingCount());
    }
    @Override public void uploadChunks(){
        var recorder=myau.benchmark.BenchmarkRecorder.getInstance();
        long start=recorder.isRecording()?System.nanoTime():0;
        try{super.uploadChunks();}finally{if(start!=0)recorder.recordUpload(System.nanoTime()-start);}
    }
    @Override public void update(Viewport viewport,int frame,boolean spectator){
        var recorder=myau.benchmark.BenchmarkRecorder.getInstance();
        long start=recorder.isRecording()?System.nanoTime():0;
        super.update(viewport,frame,spectator);
        if(start!=0)recorder.recordTraversal(System.nanoTime()-start,0,0);
    }

    public void invalidateColumn(int x,int z) {
        for(int y=0;y<16;y++)this.sectionCache.invalidate(x,y,z);
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++)for(int y=0;y<16;y++)
            this.scheduleRebuild(x+dx,y,z+dz,false);
    }


    public ArgentumRenderSectionManager(RenderPassConfiguration<?> configuration, World world, int distance,
            CommandList commands, int threads, java.util.function.Supplier<org.embeddedt.embeddium.impl.render.chunk.compile.ChunkBuildContext> contexts) {
        this(configuration,world,distance,commands,threads,contexts,null,false,java.util.Map.of());
    }

    public ArgentumRenderSectionManager(RenderPassConfiguration<?> configuration, World world, int distance,
            CommandList commands, int threads, java.util.function.Supplier<org.embeddedt.embeddium.impl.render.chunk.compile.ChunkBuildContext> contexts,
            Minecraft client, boolean bakeBlockEntities, java.util.Map<String, BakedTextureRegion> blockEntityRegions) {
        super(configuration, contexts, ChunkRenderer::new, distance, commands, 0, 16, threads, false);
        this.world=world;
        this.sectionCache=new ClonedChunkSectionCache(world);
        this.client=client;
        this.bakeBlockEntities=bakeBlockEntities;
        this.blockEntityRegions=java.util.Map.copyOf(blockEntityRegions);
    }

    @Override
    protected boolean updateSectionInfo(RenderSection render, BuiltRenderSectionData info) {
        BuiltRenderSectionData previous = render.getBuiltContext();
        boolean changed = false;
        Throwable failure = null;
        try {
            changed = super.updateSectionInfo(render, info);
        } catch (RuntimeException | Error exception) {
            failure = exception;
        }
        try {
            BuiltRenderSectionData installed = render.getBuiltContext();
            if (previous != installed) {
                if (installed instanceof PrimitiveBuiltRenderSectionData data) {
                    data.adopt();
                }
                if (previous instanceof PrimitiveBuiltRenderSectionData data) {
                    data.close();
                }
            }
            if (info instanceof PrimitiveBuiltRenderSectionData data && data.consumeBlockEntityRetry())
                this.scheduleRebuild(render.getChunkX(), render.getChunkY(), render.getChunkZ(), false);
        } catch (RuntimeException | Error cleanup) {
            if (failure == null) failure = cleanup;
            else if (failure != cleanup) failure.addSuppressed(cleanup);
        }
        if (failure instanceof RuntimeException exception) throw exception;
        if (failure instanceof Error error) throw error;
        return changed;
    }

    @Override
    protected AsyncOcclusionMode getAsyncOcclusionMode() {
        return myau.config.Config.terrain().asyncOcclusion();
    }

    @Override
    protected SectionTicker createSectionTicker() {
        return new GenericSectionSpriteTicker<>(TextureAtlasSprite::argentum$markActive);
    }

	@Override
    protected boolean useFogOcclusion() {
        return myau.config.Config.terrain().fogCulling() && ArgentumFogService.INSTANCE.getFogMode() != ChunkFogMode.NONE && ArgentumFogService.INSTANCE.getFogEnd() >= 16.0F;
    }

    @Override
    protected boolean useRasterOcclusionCulling() {
        return myau.config.Config.terrain().rasterCulling();
    }

    @Override
    public FogService getFogService() {
        return ArgentumFogService.INSTANCE;
    }

    @Override
    protected boolean shouldUseOcclusionCulling(Viewport positionedViewport, boolean spectator) {
        var camBlockPos = positionedViewport.getBlockCoord();

        var block = this.world.getBlockState(new BlockPos(camBlockPos.x(), camBlockPos.y(), camBlockPos.z())).getBlock();

		return !spectator || !block.isOpaqueCube();
    }

    @Override
    protected boolean isSectionVisuallyEmpty(int x, int y, int z) {
        return ChunkRenderContext.isSectionEmpty(this.world, x, y, z);
    }

    @Override
    protected ChunkBuilderTask<ChunkBuildOutput> createRebuildTask(RenderSection render, int frame) {
        ChunkRenderContext context = ChunkRenderContext.prepare(this.world,
                new SectionPos(render.getChunkX(), render.getChunkY(), render.getChunkZ()), this.sectionCache
        );
        if (context == null) {
            return null;
        }

        var rendererClasses=new java.util.IdentityHashMap<TileEntity,Class<?>>();
        var task=new ChunkBuilderMeshingTask(render,context,frame,this.cameraPosition,this.useRasterOcclusionCulling(),tile->{
            var renderer=net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher.instance.getSpecialRenderer(tile);
            rendererClasses.put(tile,renderer==null?null:renderer.getClass());
            return renderer!=null&&renderer.forceTileEntityRender();
        },rendererClasses::get,this.client,this.bakeBlockEntities,this.blockEntityRegions);
        var recorder=myau.benchmark.BenchmarkRecorder.getInstance();
        var enqueued=recorder.chunkQueueStart();
        return new ChunkBuilderTask<ChunkBuildOutput>() {
            @Override public ChunkBuildOutput execute(org.embeddedt.embeddium.impl.render.chunk.compile.ChunkBuildContext worker,org.embeddedt.embeddium.impl.util.task.CancellationToken token){
                if(ownership.retired()||token.isCancelled())return null;
                recorder.chunkQueueEnd(enqueued);var timing=recorder.chunkBuildStart(enqueued);
                try{
                    var output=task.execute(worker,token);
                    if(output!=null && token.isCancelled()){output.delete();return null;}
                    return ownership.own(output);
                }finally{recorder.chunkBuildEnd(timing);}
            }
        };
    }

    @Override
    protected void scheduleSectionForRebuild(int x, int y, int z, boolean important) {
        this.sectionCache.invalidate(x, y, z);
        super.scheduleSectionForRebuild(x, y, z, important);
    }

    @Override
    protected void invalidateCachedSectionData(RenderSection section) {
        this.sectionCache.invalidate(section.getChunkX(), section.getChunkY(), section.getChunkZ());
    }

    public void scheduleDeferredRebuild(int x, int y, int z) {
        this.deferringRebuild = true;
        try {
            this.scheduleRebuild(x, y, z, false);
        } finally {
            this.deferringRebuild = false;
        }
    }

    @Override
    protected boolean allowImportantRebuilds() {
        return !myau.config.Config.terrain().deferUpdates() && !this.deferringRebuild;
    }

    @Override
    protected boolean isDebugInfoShown() {
        return false;
    }

    @Override public org.embeddedt.embeddium.impl.render.chunk.compile.tasks.ChunkBuilderSortTask createSortTask(RenderSection render,int frame){
        var camera=new org.joml.Vector3d(this.cameraPosition);
        var recorder=myau.benchmark.BenchmarkRecorder.getInstance();
        var enqueued=recorder.chunkQueueStart();
        return new org.embeddedt.embeddium.impl.render.chunk.compile.tasks.ChunkBuilderSortTask(render,camera.x,camera.y,camera.z,frame,render.getTranslucencySortStates(),getRenderPassConfiguration()){
            @Override public org.embeddedt.embeddium.impl.render.chunk.compile.ChunkSortOutput execute(org.embeddedt.embeddium.impl.render.chunk.compile.ChunkBuildContext context,org.embeddedt.embeddium.impl.util.task.CancellationToken token){
                if(ownership.retired()||token.isCancelled())return null;
                recorder.chunkQueueEnd(enqueued);var timing=recorder.chunkBuildStart(enqueued);
                try {
                    var output=super.execute(context,token);
                    if(token.isCancelled()){output.delete();return null;}
                    return ownership.own(output);
                } finally {recorder.chunkSortEnd(timing);}
            }
        };
    }

    private static class ChunkRenderer extends DefaultChunkRenderer {

        public ChunkRenderer(RenderDevice device, RenderPassConfiguration<?> renderPassConfiguration) {
            super(device, renderPassConfiguration, ArgentumFogService.INSTANCE);
            renderPassConfiguration.getAllKnownRenderPasses().forEach(pass -> {
                for (ChunkFogMode fogMode : ChunkFogMode.values()) {
                    if (this.compileProgram(new ChunkShaderOptions(List.of(fogMode), pass)) == null) {
                        this.delete(device.createCommandList());
                        throw new IllegalStateException("Terrain shader compilation failed: " + pass.name() + "/" + fogMode);
                    }
                }
            });
        }

        @Override
        protected boolean useBlockFaceCulling() {
            return myau.config.Config.terrain().blockFaceCulling();
        }

        @Override
        protected void configureShaderInterface(ChunkShaderInterface shader) {
            shader.setTextureSlot(ChunkShaderTextureSlot.BLOCK, 0);
            shader.setTextureSlot(ChunkShaderTextureSlot.LIGHT, 1);
        }
    }
}
