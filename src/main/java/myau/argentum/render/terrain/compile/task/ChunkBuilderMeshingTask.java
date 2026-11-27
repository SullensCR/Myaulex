package myau.argentum.render.terrain.compile.task;

import it.unimi.dsi.fastutil.objects.Reference2ReferenceMap;
import org.embeddedt.embeddium.impl.render.chunk.RenderSection;
import org.embeddedt.embeddium.impl.render.chunk.compile.ChunkBuildBuffers;
import org.embeddedt.embeddium.impl.render.chunk.compile.ChunkBuildContext;
import org.embeddedt.embeddium.impl.render.chunk.compile.ChunkBuildOutput;
import org.embeddedt.embeddium.impl.render.chunk.compile.tasks.ChunkBuilderTask;
import org.embeddedt.embeddium.impl.render.chunk.data.BuiltSectionMeshParts;
import org.embeddedt.embeddium.impl.render.chunk.occlusion.SectionVisibilityBuilder;
import org.embeddedt.embeddium.impl.render.chunk.terrain.TerrainRenderPass;
import org.embeddedt.embeddium.impl.util.task.CancellationToken;
import org.joml.Vector3d;
import myau.argentum.render.terrain.compile.PrimitiveBuiltRenderSectionData;
import myau.argentum.render.terrain.compile.ArgentumChunkBuildContext;
import myau.argentum.world.cloned.ChunkRenderContext;
import myau.argentum.render.blockentity.BakedBlockEntitySnapshot;
import myau.argentum.render.blockentity.BakedItemFrames;
import myau.argentum.render.blockentity.BakedTextureRegion;
import myau.argentum.render.blockentity.BlockEntityBaker;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityEnderChest;
import net.minecraft.tileentity.TileEntitySkull;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntitySign;
import net.minecraft.tileentity.TileEntityBanner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.tileentity.TileEntitySkullRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityEnderChestRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityChestRenderer;
import net.minecraft.client.renderer.tileentity.TileEntitySignRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ReportedException;
import net.minecraft.crash.CrashReport;
import net.minecraft.crash.CrashReportCategory;

public class ChunkBuilderMeshingTask extends ChunkBuilderTask<ChunkBuildOutput> {
    private final RenderSection render;
    private final int buildTime;
    private final Vector3d camera;
    private final ChunkRenderContext renderContext;
    private final boolean rasterOcclusion;
    private final java.util.List<TileEntity> tileEntities;
    private final java.util.List<TileEntity> globalTileEntities;
    private final java.util.List<BlockEntityJob> blockEntityJobs;
    private final java.util.List<BakedBlockEntitySnapshot.Handoff> frameJobs;
    private record BlockEntityJob(TileEntity tile, BakedBlockEntitySnapshot.Handoff snapshot,
            java.util.Map<BakedBlockEntitySnapshot.Position, BakedBlockEntitySnapshot.Value> neighbors) { }

    public ChunkBuilderMeshingTask(RenderSection render, ChunkRenderContext context, int time, Vector3d camera, boolean rasterOcclusion) {
        this(render,context,time,camera,rasterOcclusion,tile->false);
    }

    public ChunkBuilderMeshingTask(RenderSection render,ChunkRenderContext context,int time,Vector3d camera,boolean rasterOcclusion,java.util.function.Predicate<TileEntity> globalTile) {
        this(render,context,time,camera,rasterOcclusion,globalTile,tile->null,null,false,java.util.Map.of());
    }

    public ChunkBuilderMeshingTask(RenderSection render,ChunkRenderContext context,int time,Vector3d camera,boolean rasterOcclusion,
            java.util.function.Predicate<TileEntity> globalTile, java.util.function.Function<TileEntity,Class<?>> rendererClasses,
            Minecraft minecraft, boolean bakeBlockEntities, java.util.Map<String, BakedTextureRegion> blockEntityRegions) {
        this.render = render;
        this.buildTime = time;
        this.camera = new Vector3d(camera);
        this.renderContext = context;
        this.rasterOcclusion = rasterOcclusion;
        // Capture membership on the client; workers never inspect live tile entity fields.
        var entities = new java.util.ArrayList<TileEntity>();
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
            for (int row = context.originNonAirRow(y, z); row != 0; row &= row - 1) {
                int x = Integer.numberOfTrailingZeros(row);
                var entity = context.getTileEntity(new BlockPos(render.getOriginX() + x, render.getOriginY() + y, render.getOriginZ() + z));
                if (entity != null) entities.add(entity);
            }
        }
        var global=new java.util.ArrayList<TileEntity>();
        entities.removeIf(tile->{
            if(globalTile.test(tile)){global.add(tile);return true;}
            return false;
        });
        this.tileEntities = java.util.List.copyOf(entities);
        this.globalTileEntities=java.util.List.copyOf(global);
        var jobs = new java.util.ArrayList<BlockEntityJob>();
        if (bakeBlockEntities && !blockEntityRegions.isEmpty()) for (TileEntity tile : this.tileEntities) {
            Class<?> expectedRenderer = tile.getClass() == TileEntitySkull.class ? TileEntitySkullRenderer.class
                    : tile.getClass() == TileEntityEnderChest.class ? TileEntityEnderChestRenderer.class
                    : tile.getClass() == TileEntityChest.class ? TileEntityChestRenderer.class
                    : tile.getClass() == TileEntitySign.class ? TileEntitySignRenderer.class
                    : tile.getClass() == TileEntityBanner.class ? TileEntityBannerRenderer.class : null;
            if (expectedRenderer == null) continue;
            Class<?> rendererClass = rendererClasses.apply(tile);
            if (rendererClass != expectedRenderer) continue;
            if (tile.getClass() == TileEntitySkull.class) {
                int type = ((TileEntitySkull)tile).getSkullType();
                if (type != 0 && type != 1 && type != 2 && type != 3 && type != 4) continue;
            }
            BlockPos pos = tile.getPos();
            int x = pos.getX() - render.getOriginX(), y = pos.getY() - render.getOriginY(), z = pos.getZ() - render.getOriginZ();
            var state = context.getOriginBlockState(x,y,z);
            var captured = BakedBlockEntitySnapshot.capture(minecraft, tile, rendererClass, state, pos);
            if (captured != null) jobs.add(new BlockEntityJob(tile, captured.handoff(), captureChestNeighbors(minecraft, context, tile)));
        }
        this.blockEntityJobs = java.util.List.copyOf(jobs);
        this.frameJobs = bakeBlockEntities && minecraft != null
                ? BakedItemFrames.collect(minecraft, context.world(), context.origin()) : java.util.List.of();
    }

    /** Client-thread neighbor captures so the baker can plan pair suppression at build time; values hold no pins. */
    private static java.util.Map<BakedBlockEntitySnapshot.Position, BakedBlockEntitySnapshot.Value> captureChestNeighbors(
            Minecraft minecraft, ChunkRenderContext context, TileEntity tile) {
        if (tile.getClass() != TileEntityChest.class) return java.util.Map.of();
        var neighbors = new java.util.LinkedHashMap<BakedBlockEntitySnapshot.Position, BakedBlockEntitySnapshot.Value>();
        for (EnumFacing direction : EnumFacing.Plane.HORIZONTAL) {
            BlockPos neighborPos = tile.getPos().offset(direction);
            TileEntity neighbor = context.getTileEntity(neighborPos);
            if (neighbor == null || neighbor.getClass() != TileEntityChest.class) continue;
            var snapshot = BakedBlockEntitySnapshot.capture(minecraft, neighbor, TileEntityChestRenderer.class, context.getBlockState(neighborPos), neighborPos);
            if (snapshot == null) continue;
            var value = snapshot.value();
            snapshot.handoff();
            neighbors.put(value.position(), value);
        }
        return java.util.Map.copyOf(neighbors);
    }

    @Override
    public ChunkBuildOutput execute(ChunkBuildContext context, CancellationToken cancellationToken) {
        ArgentumChunkBuildContext buildContext = (ArgentumChunkBuildContext)context;
        try {
            return this.build(buildContext, cancellationToken);
        } finally {
            buildContext.resetLayerBuffers();
            buildContext.buffers.init(new PrimitiveBuiltRenderSectionData(), this.render.getSectionIndex());
        }
    }

    private ChunkBuildOutput build(ArgentumChunkBuildContext buildContext, CancellationToken cancellationToken) {
        var renderData = new PrimitiveBuiltRenderSectionData();
        try {
            return this.build(buildContext, cancellationToken, renderData);
        } catch (RuntimeException | Error failure) {
            renderData.close();
            throw failure;
        }
    }

    private ChunkBuildOutput build(ArgentumChunkBuildContext buildContext, CancellationToken cancellationToken, PrimitiveBuiltRenderSectionData renderData) {
        renderData.culledBlockEntities.addAll(this.tileEntities);
        renderData.globalBlockEntities.addAll(this.globalTileEntities);

        ChunkBuildBuffers buffers = buildContext.buffers;
        buffers.init(renderData, this.render.getSectionIndex());

        int minX = this.render.getOriginX();
        int minY = this.render.getOriginY();
        int minZ = this.render.getOriginZ();

        // Initialise with minX/minY/minZ so initial getBlockState crash context is correct

        var blockPos = new BlockPos.MutableBlockPos(minX, minY, minZ);
        var renderBlocks = buildContext.dispatcher;

        buildContext.beginSection(this.renderContext, minX, minY, minZ);
        SectionVisibilityBuilder occluder = new SectionVisibilityBuilder();

        for (BlockEntityJob job : this.blockEntityJobs) {
            BakedBlockEntitySnapshot snapshot = job.snapshot().tryAcquire();
            if (snapshot == null) {
                renderData.requestBlockEntityRetry();
                continue;
            }
            BlockEntityBaker.BakeOutcome outcome;
            try {
                outcome = buildContext.bakeBlockEntity(snapshot, this.renderContext, buffers, job.neighbors());
            } catch (RuntimeException | Error failure) {
                snapshot.close();
                throw failure;
            }
            switch (outcome) {
                case SUPPRESSED -> {
                    renderData.retain(snapshot);
                    renderData.culledBlockEntities.removeIf(tile -> tile == job.tile());
                }
                case STATIC_ONLY -> {
                    renderData.retain(snapshot);
                    renderData.retainStaticBanner(job.tile());
                }
                case FAILED -> {
                    if (snapshot.hasUnavailablePlayerHead()) renderData.requestBlockEntityRetry();
                    snapshot.close();
                }
            }
        }

        for (BakedBlockEntitySnapshot.Handoff handoff : this.frameJobs) {
            BakedBlockEntitySnapshot snapshot = handoff.tryAcquire();
            if (snapshot == null) {
                renderData.requestBlockEntityRetry();
                continue;
            }
            boolean baked;
            try {
                baked = buildContext.bakeFrame(snapshot, this.renderContext, buffers, renderData, minX, minY, minZ);
            } catch (RuntimeException | Error failure) {
                snapshot.close();
                throw failure;
            }
            if (baked) renderData.retain(snapshot); else snapshot.close();
        }

        try {
            for (int y = 0; y < 16; y++) {
                if (cancellationToken.isCancelled()) {
                    renderData.close();
                    return null;
                }

                for (int z = 0; z < 16; z++) {
                    // Walking a per-row bitmask instead of every position skips the long runs of air that dominate
                    // sections in sky-island worlds
                    for (int row = this.renderContext.originNonAirRow(y, z); row != 0; row &= row - 1) {
                        int x = Integer.numberOfTrailingZeros(row);

                        blockPos.set(minX + x, minY + y, minZ + z);

                        var blockState = this.renderContext.getOriginBlockState(x, y, z);
                        var block = blockState.getBlock();

                        if (block == net.minecraft.init.Blocks.air) {
                            continue;
                        }

                        try {

                            if (this.rasterOcclusion) {
                                occluder.markRenderable(blockPos.getX(), blockPos.getY(), blockPos.getZ());
                            }

                            var pass = block.getBlockLayer();

                            int renderType = block.getRenderType();
                            if (renderType == 3) {
                                buildContext.getBlockRenderer().render(blockState, blockPos, this.renderContext, pass, buffers, renderData);
                            } else if (renderType == 1) {
                                buildContext.renderFluid(blockState, blockPos, this.renderContext, pass);
                            } else if (renderType != 2 && renderType != -1) {
                                renderBlocks.renderBlock(blockState, blockPos, this.renderContext, buildContext.getBuffer(pass));
                            }
                        } catch (RuntimeException exception) {
                            buildContext.warnBlockFailure(blockState, blockPos, exception);
                        }

						if (block.isOpaqueCube()) {
                            occluder.markOpaque(blockPos.getX(), blockPos.getY(), blockPos.getZ());
                        }
                    }
                }
            }
        } catch (Throwable exception) {
            throw this.addCrashContext(CrashReport.makeCrashReport(exception, "Encountered exception while building chunk meshes"), blockPos);
        }

        buildContext.finishSection(buffers);

        Reference2ReferenceMap<TerrainRenderPass, BuiltSectionMeshParts> meshes = BuiltSectionMeshParts.groupFromBuildBuffers(buffers,(float)camera.x - minX, (float)camera.y - minY, (float)camera.z - minZ);

        if (!meshes.isEmpty()) {
            renderData.hasBlockGeometry = true;
        }

        if (this.rasterOcclusion) {
            renderData.occluderBoxes = occluder.computeOccluderBoxes();
        }

        renderData.visibilityData = occluder.computeVisibilityEncoding();

        return new ChunkBuildOutput(this.render, renderData, meshes, this.buildTime) {
            private boolean deleted;
            @Override public synchronized void delete() {
                if (this.deleted) return;
                this.deleted = true;
                Throwable failure = null;
                try { super.delete(); } catch (RuntimeException | Error exception) { failure = exception; }
                try { renderData.releaseUnlessAdopted(); } catch (RuntimeException | Error exception) {
                    if (failure == null) failure = exception;
                    else if (failure != exception) failure.addSuppressed(exception);
                }
                if (failure instanceof RuntimeException exception) throw exception;
                if (failure instanceof Error error) throw error;
            }
        };
    }

    private ReportedException addCrashContext(CrashReport report, BlockPos pos) {
        CrashReportCategory category = report.makeCategory("Block being rendered");
        try {
            CrashReportCategory.addBlockInfo(category, pos, this.renderContext.getBlockState(pos).getBlock(), 0);
        } catch (Throwable ignored) {
            category.addCrashSection("Block location", pos.toString());
        }
        category.addCrashSection("Chunk section", this.render);
        return new ReportedException(report);
    }

}
