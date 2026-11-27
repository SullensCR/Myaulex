package myau.argentum.render.terrain;

import myau.argentum.render.terrain.compile.ArgentumChunkBuildContext;
import myau.argentum.render.terrain.fog.ArgentumFogService;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.culling.ClippingHelperImpl;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumWorldBlockLayer;
import org.embeddedt.embeddium.impl.gl.device.CommandList;
import org.embeddedt.embeddium.impl.render.chunk.*;
import org.embeddedt.embeddium.impl.render.chunk.map.ChunkTrackerHolder;
import org.embeddedt.embeddium.impl.render.chunk.vertex.format.ChunkMeshFormats;
import org.embeddedt.embeddium.impl.render.terrain.SimpleWorldRenderer;
import org.embeddedt.embeddium.impl.render.viewport.Viewport;
import org.joml.*;
import org.lwjgl.opengl.GL11;
import java.util.List;
import java.util.ArrayList;

/** Owns Argentum terrain and entity rendering resources for a world. */
public final class ArgentumWorldRenderer extends SimpleWorldRenderer<WorldClient,ArgentumRenderSectionManager,EnumWorldBlockLayer,TileEntity,Float> {
    private final Minecraft client;
    private final myau.argentum.render.entity.instancing.ModelInstancer modelInstancer = new myau.argentum.render.entity.instancing.ModelInstancer();
    private final myau.argentum.render.entity.instancing.EntityInstancing entityInstancing = new myau.argentum.render.entity.instancing.EntityInstancing(modelInstancer);
    private final myau.argentum.render.entity.EntityShadowBatch entityShadowBatch = new myau.argentum.render.entity.EntityShadowBatch();
    private final myau.argentum.render.entity.NameTagBatch nameTagBatch = new myau.argentum.render.entity.NameTagBatch();
    public myau.argentum.render.entity.NameTagBatch getNameTagBatch() { return nameTagBatch; }
    public myau.argentum.render.entity.EntityShadowBatch getEntityShadowBatch() { return entityShadowBatch; }
    public myau.argentum.render.entity.instancing.ModelInstancer getModelInstancer() { return modelInstancer; }
    public myau.argentum.render.entity.instancing.EntityInstancing getEntityInstancing() { return entityInstancing; }
    private final myau.argentum.render.entity.EntityOcclusionCuller entityCulling=
        new myau.argentum.render.entity.EntityOcclusionCuller(this::isEntitySectionVisible);
    private final Matrix4f entityBaseModelView = new Matrix4f();
    private ChunkRenderMatrices matrices;
    private boolean lastSpectator;
    private final List<TileEntity> bakeCandidates = new ArrayList<>();
    public ArgentumWorldRenderer(Minecraft client){this.client=client;}
    public void setWorld(WorldClient world){
        boolean changed = this.world != world;
        bakeCandidates.clear();
        if(world==null && this.world==null){
            entityCulling.clear();
            try { retireEntityResources(); }
            finally { myau.argentum.render.blockentity.BakedBlockEntities.clearSlotSheets(); }
            return;
        }
        if(changed) myau.argentum.render.blockentity.BakedItemFrames.forget(this.world);
        super.setWorld(world);
        if(changed)myau.argentum.render.blockentity.BakedBlockEntities.clearSlotSheets();
    }
    public boolean beginEntityBatch(boolean enabled){
        discardEntityBatch();
        if(renderSectionManager==null){
            entityInstancing.beginBatch(false,null);
            return false;
        }
        try {
            try(var stack=org.lwjgl.system.MemoryStack.stackPush()){
                var values=stack.mallocFloat(16);
                GL11.glGetFloatv(GL11.GL_MODELVIEW_MATRIX,values);
                entityBaseModelView.set(values);
            }
            nameTagBatch.begin(entityBaseModelView,myau.config.Config.fontBatching());
            ArgentumFogService.INSTANCE.capture();
            try(var scope=new TerrainGlScope()){
                if(client.gameSettings.entityShadows)entityShadowBatch.beginFrame();
                return entityInstancing.beginBatch(enabled,null);
            }
        } catch(RuntimeException | Error failure){
            try { discardEntityBatch(); }
            catch(RuntimeException | Error cleanup){ if(failure!=cleanup)failure.addSuppressed(cleanup); }
            throw failure;
        }
    }
    public void flushEntityBatch(){
        Throwable failure=null;
        try {
            boolean modelsActive=modelInstancer.isBatchActive();
            boolean shadowsActive=entityShadowBatch.isActive();
            if(modelsActive || shadowsActive){
                try(var scope=new TerrainGlScope();
                    var commands=org.embeddedt.embeddium.impl.gl.device.RenderDevice.INSTANCE.createCommandList()){
                    if(shadowsActive)entityShadowBatch.flush(commands);
                    if(modelsActive)entityInstancing.flush(commands,entityBaseModelView);
                }
            }
            if(modelsActive)entityInstancing.renderNameTags();
            nameTagBatch.end();
        } catch(RuntimeException | Error exception){ failure=exception; }
        failure=cleanup(failure,this::discardEntityBatch);
        throwFailure(failure);
    }
    public void discardEntityBatch(){
        Throwable failure=null;
        failure=cleanup(failure,entityInstancing::discardBatch);
        failure=cleanup(failure,entityShadowBatch::discard);
        failure=cleanup(failure,nameTagBatch::discard);
        throwFailure(failure);
    }
    private static Throwable cleanup(Throwable failure,Runnable action){
        try { action.run(); }
        catch(RuntimeException | Error exception){
            if(failure==null)return exception;
            if(failure!=exception)failure.addSuppressed(exception);
        }
        return failure;
    }
    private static void throwFailure(Throwable failure){
        if(failure instanceof RuntimeException exception)throw exception;
        if(failure instanceof Error error)throw error;
    }
    private void retireEntityResources(){
        discardEntityBatch();
        if(!modelInstancer.isInitialized() && !entityShadowBatch.isInitialized() && !nameTagBatch.isInitialized()){
            closeEntityResources(null);
            return;
        }
        // World unload and renderer initialization already require the caller's managed GL scope.
        try(var commands=org.embeddedt.embeddium.impl.gl.device.RenderDevice.INSTANCE.createCommandList()){
            closeEntityResources(commands);
        }
    }
    private void closeEntityResources(CommandList commands){
        Throwable failure=null;
        try { modelInstancer.close(commands); }
        catch(RuntimeException | Error exception){ failure=exception; }
        try { entityShadowBatch.close(commands); }
        catch(RuntimeException | Error exception){
            if(failure==null)failure=exception;else failure.addSuppressed(exception);
        }
        try { nameTagBatch.close(commands); }
        catch(RuntimeException | Error exception){
            if(failure==null)failure=exception;else failure.addSuppressed(exception);
        }
        if(failure instanceof RuntimeException exception)throw exception;
        if(failure instanceof Error error)throw error;
    }
    @Override protected void unloadWorld(){
        myau.argentum.render.blockentity.BakedItemFrames.forget(this.world);
        bakeCandidates.clear();
        try { retireEntityResources(); }
        catch(RuntimeException | Error failure){
            try { super.unloadWorld(); }
            catch(RuntimeException | Error cleanup){ failure.addSuppressed(cleanup); }
            finally { entityCulling.clear(); bakeCandidates.clear(); myau.argentum.render.blockentity.BakedBlockEntities.clearSlotSheets(); }
            throw failure;
        }
        try { super.unloadWorld(); }
        finally { entityCulling.clear(); bakeCandidates.clear(); myau.argentum.render.blockentity.BakedBlockEntities.clearSlotSheets(); }
    }
    @Override protected void initRenderer(CommandList commands){
        bakeCandidates.clear();
        try { retireEntityResources(); }
        catch(RuntimeException | Error failure){
            try {
                if(renderSectionManager!=null){
                    var old=renderSectionManager;
                    renderSectionManager=null;
                    old.destroy();
                }
            } catch(RuntimeException | Error cleanup){ failure.addSuppressed(cleanup); }
            finally { entityCulling.clear(); bakeCandidates.clear(); myau.argentum.render.blockentity.BakedBlockEntities.clearSlotSheets(); }
            throw failure;
        }
        entityCulling.clear();
        try { super.initRenderer(commands); }
        finally { myau.argentum.render.blockentity.BakedBlockEntities.clearSlotSheets(); }
    }
    public int getEffectiveRenderDistance(){return client.gameSettings.renderDistanceChunks;}
    public int getMinimumBuildHeight(){return 0;}
    public int getMaximumBuildHeight(){return 256;}
    protected ChunkRenderMatrices createChunkRenderMatrices(){return matrices;}
    protected ArgentumRenderSectionManager createRenderSectionManager(CommandList commands){
        var settings=myau.config.Config.terrain();
        ChunkTrackerHolder.get(world).setRequiredNeighborRadius(settings.safeEdges()?1:0);
        var passes=RenderPassConfigurationBuilder.build(settings.compact()?ChunkMeshFormats.COMPACT:ChunkMeshFormats.VANILLA_LIKE,settings.sorting(),settings.fade(),true);
        var atlas=client.getTextureMapBlocks();
        var dispatcher=client.getBlockRendererDispatcher().argentum$snapshot(atlas);
        var sprites=atlas.argentum$snapshotLookup();
        boolean ao=client.gameSettings.ambientOcclusion!=0, anaglyph=client.gameSettings.anaglyph;
        boolean bakeBlockEntities=myau.argentum.render.blockentity.BakedBlockEntities.enabled();
        var blockEntityRegions=bakeBlockEntities?captureBlockEntityRegions(atlas):java.util.Map.<String,myau.argentum.render.blockentity.BakedTextureRegion>of();
        Thread owner=Thread.currentThread();
        return new ArgentumRenderSectionManager(passes,world,renderDistance,commands,settings.threads(),()->{
            if(Thread.currentThread()!=owner)throw new IllegalStateException("Resource capture off client thread");
            return new ArgentumChunkBuildContext(passes,sprites,dispatcher,ao,anaglyph,settings.blendRadius(),settings.optimizePasses(),blockEntityRegions);
        },client,bakeBlockEntities,blockEntityRegions);
    }

    private static java.util.Map<String,myau.argentum.render.blockentity.BakedTextureRegion> captureBlockEntityRegions(
            net.minecraft.client.renderer.texture.TextureMap atlas) {
        var found=myau.argentum.render.blockentity.BakedBlockEntities.findRegions(atlas);
        var regions=new java.util.LinkedHashMap<String,myau.argentum.render.blockentity.BakedTextureRegion>();
        for(String name:java.util.List.of(myau.argentum.render.blockentity.BakedBlockEntities.ENDER_CHEST,
                myau.argentum.render.blockentity.BakedBlockEntities.SKELETON_SKULL,
                myau.argentum.render.blockentity.BakedBlockEntities.WITHER_SKULL,
                myau.argentum.render.blockentity.BakedBlockEntities.ZOMBIE_SKULL,
                myau.argentum.render.blockentity.BakedBlockEntities.CREEPER_SKULL,
                myau.argentum.render.blockentity.BakedBlockEntities.CHEST,
                myau.argentum.render.blockentity.BakedBlockEntities.TRAPPED_CHEST,
                myau.argentum.render.blockentity.BakedBlockEntities.DOUBLE_CHEST,
                myau.argentum.render.blockentity.BakedBlockEntities.TRAPPED_DOUBLE_CHEST,
                myau.argentum.render.blockentity.BakedBlockEntities.CHRISTMAS_CHEST,
                myau.argentum.render.blockentity.BakedBlockEntities.CHRISTMAS_DOUBLE_CHEST,
                myau.argentum.render.blockentity.BakedBlockEntities.SIGN,
                myau.argentum.render.blockentity.BakedBlockEntities.BANNER)) {
            var region=found.get(name);
            if(region!=null) regions.put(name,new myau.argentum.render.blockentity.BakedTextureRegion(region.u(),region.v(),
                    region.width(),region.height(),region.texels()==null?null:region.texels().clone(),region.texelWidth(),region.texelHeight()));
        }
        return java.util.Map.copyOf(regions);
    }
    public void setup(net.minecraft.entity.Entity entity,double ticks,int frame,boolean spectator){
        double x=entity.lastTickPosX+(entity.posX-entity.lastTickPosX)*ticks;
        double y=entity.lastTickPosY+(entity.posY-entity.lastTickPosY)*ticks;
        double z=entity.lastTickPosZ+(entity.posZ-entity.lastTickPosZ)*ticks;
        var clip=ClippingHelperImpl.getInstance();
        matrices=new ChunkRenderMatrices(new Matrix4f().set(clip.projectionMatrix),new Matrix4f().set(clip.modelviewMatrix));
        ArgentumFogService.INSTANCE.capture();
        var viewport=createViewport(clip,x,y,z);
        if(spectator!=lastSpectator){scheduleTerrainUpdate();lastSpectator=spectator;}
        try(var scope=new TerrainGlScope()){
            renderSectionManager.finishAllGraphUpdates();
            world.sodium$getTracker().drainDataChanges(renderSectionManager::invalidateColumn);
            setupTerrain(viewport,
                new CameraState(x,y+entity.getEyeHeight(),z,entity.rotationPitch,entity.rotationYaw,ArgentumFogService.INSTANCE.getFogCutoff()),frame,spectator,false);
        }
    }
    public static Viewport createViewport(net.minecraft.client.renderer.culling.ClippingHelper clip,double x,double y,double z){
        var model=new Matrix4f().set(clip.modelviewMatrix);
        var offset=new Matrix4f(model).invert().transformPosition(new Vector3f());
        float[] planes=new float[24];
        for(int i=0;i<6;i++){
            System.arraycopy(clip.frustum[i],0,planes,i*4,4);
            planes[i*4+3]+=planes[i*4]*offset.x+planes[i*4+1]*offset.y+planes[i*4+2]*offset.z;
        }
        return new Viewport(new PlaneFrustum(planes),new Vector3d(x+offset.x,y+offset.y,z+offset.z),
            new Matrix4f().set(clip.projectionMatrix).mul(model.setTranslation(0,0,0)));
    }
    public int draw(EnumWorldBlockLayer layer,double ticks,net.minecraft.entity.Entity entity){
        if(renderSectionManager==null||getLastViewport()==null)return 0;
        double x=entity.lastTickPosX+(entity.posX-entity.lastTickPosX)*ticks;
        double y=entity.lastTickPosY+(entity.posY-entity.lastTickPosY)*ticks;
        double z=entity.lastTickPosZ+(entity.posZ-entity.lastTickPosZ)*ticks;
        try(var scope=new TerrainGlScope()){
            var changed=myau.argentum.render.blockentity.BannerBaking.updateInstalledRenderers(world);
            if(!changed.isEmpty()){
                for(var pos:changed)renderSectionManager.scheduleRebuild(pos.getX()>>4,pos.getY()>>4,pos.getZ()>>4,true);
                renderSectionManager.updateChunks(true);
                renderSectionManager.uploadChunks();
                renderSectionManager.finishAllGraphUpdates();
            }
            org.lwjgl.opengl.GL13.glActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE1);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D,client.entityRenderer.terrainLightmapTexture());
            int min=GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER);
            int mag=GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_LINEAR);
            org.lwjgl.opengl.GL13.glActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0);
            int atlas=client.getTextureMapBlocks().getGlTextureId();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D,atlas);
            int atlasMin=GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER);
            int atlasMag=GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER);
            try {
                drawChunkLayer(layer,x,y,z);
            } finally {
                org.lwjgl.opengl.GL13.glActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D,atlas);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,atlasMin);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,atlasMag);
                org.lwjgl.opengl.GL13.glActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE1);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,min);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,mag);
            }
        }
        return getVisibleChunkCount();
    }
    public static boolean isOrdinaryEntityEligible(WorldClient world,net.minecraft.entity.Entity entity,
            net.minecraft.entity.Entity camera,int perspective,boolean sleeping){
        return (entity!=camera||perspective!=0||sleeping)
            && (entity.posY<0||entity.posY>=256||world.isBlockLoaded(new net.minecraft.util.BlockPos(entity)));
    }
    /** Issues this frame's occlusion queries; must run before the entity loop that consults {@link #isEntityVisible}. */
    public void prepareEntityCulling(List<net.minecraft.entity.Entity> entities,net.minecraft.entity.Entity camera,float ticks,
            double cameraX,double cameraY,double cameraZ){
        var options=myau.config.Config.entityCulling();
        if(renderSectionManager==null||matrices==null||!options.enabled()){entityCulling.clear();return;}
        entityCulling.prepare(entities,camera,ticks,matrices,cameraX,cameraY,cameraZ,options);
    }
    /** Section visibility first (no renderable section means no query), then the deferred query result. */
    public boolean isEntityVisible(net.minecraft.entity.Entity entity){
        if(renderSectionManager==null||!myau.config.Config.entityCulling().enabled())return true;
        var box=entity.getEntityBoundingBox();
        if(!myau.argentum.render.entity.EntityOcclusionCuller.isFinite(box))return true;
        return isEntitySectionVisible(box)&&entityCulling.isVisible(entity);
    }
    public boolean isEntitySectionVisible(net.minecraft.util.AxisAlignedBB box){
        return isBoxVisible(box.minX,box.minY,box.minZ,box.maxX,box.maxY,box.maxZ);
    }
    public void clearEntityCulling(){entityCulling.clear();}
    /**
     * Tick-time pre-filter: a box over the previous and current position plus the drawn quad's extent. Interpolation
     * for the next frame stays inside that segment, so a hidden particle can never be drawn.
     */
    public boolean isParticleVisible(net.minecraft.client.particle.EntityFX particle){
        if(!myau.config.Config.particleCulling().enabled()||getLastViewport()==null)return true;
        double half=myau.argentum.render.particle.ParticleCulling.halfExtent(particle);
        double minX=java.lang.Math.min(particle.posX,particle.prevPosX)-half,maxX=java.lang.Math.max(particle.posX,particle.prevPosX)+half;
        double minY=java.lang.Math.min(particle.posY,particle.prevPosY)-half,maxY=java.lang.Math.max(particle.posY,particle.prevPosY)+half;
        double minZ=java.lang.Math.min(particle.posZ,particle.prevPosZ)-half,maxZ=java.lang.Math.max(particle.posZ,particle.prevPosZ)+half;
        return isBoxVisible(minX,minY,minZ,maxX,maxY,maxZ);
    }
    /** Frame-time test at the interpolated position the particle quad is drawn at. */
    public boolean isParticleInFrustum(net.minecraft.client.particle.EntityFX particle,float partialTicks){
        var viewport=getLastViewport();
        if(!myau.config.Config.particleCulling().enabled()||viewport==null||!(viewport.getFrustum() instanceof PlaneFrustum frustum))return true;
        double x=particle.prevPosX+(particle.posX-particle.prevPosX)*partialTicks;
        double y=particle.prevPosY+(particle.posY-particle.prevPosY)*partialTicks;
        double z=particle.prevPosZ+(particle.posZ-particle.prevPosZ)*partialTicks;
        return myau.argentum.render.particle.ParticleCulling.inFrustum(frustum,viewport.getTransform(),x,y,z,
            myau.argentum.render.particle.ParticleCulling.halfExtent(particle));
    }
    @Override public int renderBlockEntities(Float ticks){
        bakeCandidates.clear();
        discardEntityBatch();
        if(renderSectionManager==null)return 0;
        Throwable failure=null;
        try {
            boolean enabled=myau.config.Config.entityInstancing();
            if(enabled){
                try(var stack=org.lwjgl.system.MemoryStack.stackPush()){
                    var values=stack.mallocFloat(16);
                    GL11.glGetFloatv(GL11.GL_MODELVIEW_MATRIX,values);
                    entityBaseModelView.set(values);
                }
                ArgentumFogService.INSTANCE.capture();
                try(var scope=new TerrainGlScope()){
                    entityInstancing.resumeBatch(true,null);
                }
            }
            int count=super.renderBlockEntities(ticks);
            flushEntityBatch();
            myau.argentum.render.blockentity.BakedBlockEntities.prepare(bakeCandidates);
            return count;
        } catch(RuntimeException | Error exception) {
            failure=exception;
            throw exception;
        } finally {
            bakeCandidates.clear();
            if(failure==null)discardEntityBatch();
            else cleanup(failure,this::discardEntityBatch);
        }
    }
    protected void renderBlockEntityList(List<TileEntity> list,Float ticks){
        for(var tile:list){
            if(tile instanceof net.minecraft.tileentity.TileEntitySign || tile instanceof net.minecraft.tileentity.TileEntitySkull)bakeCandidates.add(tile);
            if(tile instanceof net.minecraft.tileentity.TileEntityBanner){
                var renderer=net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher.instance.getSpecialRenderer(tile);
                if(myau.argentum.render.blockentity.BannerBaking.updateRenderer(tile,renderer))
                    myau.argentum.render.blockentity.BakedBlockEntities.rebuild(tile.getWorld(),tile.getPos());
            }
            var previous=myau.argentum.render.blockentity.BannerBaking.enterWorldRender(tile);
            try {
                net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher.instance.renderTileEntity(tile,ticks,-1);
            } finally {
                myau.argentum.render.blockentity.BannerBaking.leaveWorldRender(previous);
            }
        }
    }
}
