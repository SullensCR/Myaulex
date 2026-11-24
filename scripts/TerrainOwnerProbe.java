package myau.argentum.render.terrain.compile.pipeline;

import myau.argentum.render.terrain.*;
import myau.platform.GlfwProbeContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.resources.*;
import net.minecraft.client.resources.data.IMetadataSerializer;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.init.*;
import net.minecraft.util.*;
import org.embeddedt.embeddium.impl.common.util.NativeBuffer;
import org.embeddedt.embeddium.impl.render.chunk.map.ChunkStatus;
import org.lwjgl.opengl.*;
import java.util.*;
import net.minecraft.tileentity.*;
import net.minecraft.client.renderer.tileentity.*;
import net.minecraft.client.renderer.entity.Render;

/** Generated world/resources, real outer hooks; never starts Minecraft. */
public final class TerrainOwnerProbe {
    static Object get(Object object,String name)throws Exception {
        for(Class<?> type=object.getClass();type!=null;type=type.getSuperclass())try{
            var f=type.getDeclaredField(name);f.setAccessible(true);return f.get(object);
        }catch(NoSuchFieldException ignored){}throw new NoSuchFieldException(name);
    }
    static void set(Object object,Class<?> type,String name,Object value)throws Exception {
        var f=type.getDeclaredField(name);f.setAccessible(true);f.set(object,value);
    }
    static sun.misc.Unsafe unsafe()throws Exception {
        var f=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");f.setAccessible(true);return (sun.misc.Unsafe)f.get(null);
    }
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception {
        Bootstrap.register();
        try(var gl=new GlfwProbeContext(128,128)) {
            for(int material=0;material<3;material++)scene(material);
        }
        System.out.println("Actual RenderGlobal/ArgentumWorldRenderer owner checks passed");
    }
    public static final class GlobalTile extends TileEntityChest {}
    static final List<TileEntity> tilesDrawn=new ArrayList<>();
    static <T extends TileEntity> TileEntitySpecialRenderer<T> tileRenderer(boolean global) {
        return new TileEntitySpecialRenderer<>() {
            public boolean forceTileEntityRender(){return global;}
            public void renderTileEntityAt(T tile,double x,double y,double z,float ticks,int stage){tilesDrawn.add(tile);}
        };
    }
    static void scene(int material)throws Exception {
        var sprite=CpuMeshingTest.sprite(material==1?0:material==2?128:255);
        var block=material==0?Blocks.stone:material==1?Blocks.tallgrass:Blocks.stained_glass;
        try(var fixture=new CpuMeshingTest.Fixture(block,sprite,CpuMeshingTest.model(sprite,false,false,0,16),false)) {
            long baseline=NativeBuffer.getTotalAllocated();
            Minecraft mc=(Minecraft)unsafe().allocateInstance(Minecraft.class);
            set(null,Minecraft.class,"theMinecraft",mc);
            mc.thePlayer=(net.minecraft.client.entity.EntityPlayerSP)unsafe().allocateInstance(net.minecraft.client.entity.EntityPlayerSP.class);
            mc.gameSettings=new GameSettings();mc.gameSettings.renderDistanceChunks=4;mc.gameSettings.ambientOcclusion=0;
            set(mc,Minecraft.class,"mcThread",Thread.currentThread());
            set(mc,Minecraft.class,"mcProfiler",new net.minecraft.profiler.Profiler());
            var resources=new SimpleReloadableResourceManager(new IMetadataSerializer());
            resources.reloadResourcePack(new DefaultResourcePack(Map.of()));
            var textures=new TextureManager(resources);set(mc,Minecraft.class,"renderEngine",textures);
            set(mc,Minecraft.class,"textureMapBlocks",fixture.atlas);
            set(mc,Minecraft.class,"blockRenderDispatcher",fixture.context.dispatcher);
            var renderManager=new RenderManager(textures,null);set(mc,Minecraft.class,"renderManager",renderManager);
            @SuppressWarnings("unchecked") var tileRenderers=(Map<Class<?>,TileEntitySpecialRenderer<?>>)get(TileEntityRendererDispatcher.instance,"mapSpecialRenderers");
            tileRenderers.put(TileEntityChest.class,tileRenderer(false));tileRenderers.put(GlobalTile.class,tileRenderer(true));
            var ordinaryTile=new TileEntityChest();var globalTile=new GlobalTile();
            var chunk=fixture.world.getChunkFromChunkCoords(0,0);
            for(int x:new int[]{12,14})fixture.storage.set(x,4,4,Blocks.chest.getDefaultState());
            chunk.addTileEntity(new BlockPos(12,4,4),ordinaryTile);chunk.addTileEntity(new BlockPos(14,4,4),globalTile);
            mc.entityRenderer=new EntityRenderer(mc,resources);
            var camera=new EntityArmorStand(fixture.world);camera.posX=camera.lastTickPosX=4.5;camera.posY=camera.lastTickPosY=4.5;camera.posZ=camera.lastTickPosZ=8;
            set(mc,Minecraft.class,"renderViewEntity",camera);mc.theWorld=fixture.world;
            var entityDraws=new ArrayList<EntityArmorStand>();
            @SuppressWarnings("unchecked") var entityRenderers=(Map<Class<?>,Render<?>>)get(renderManager,"entityRenderMap");
            entityRenderers.put(EntityArmorStand.class,new Render<EntityArmorStand>(renderManager){
                public void doRender(EntityArmorStand e,double x,double y,double z,float yaw,float ticks){entityDraws.add(e);}
                protected ResourceLocation getEntityTexture(EntityArmorStand e){return null;}
            });
            var other=new EntityArmorStand(fixture.world);other.setPosition(5,4,4);
            var distant=new EntityArmorStand(fixture.world);distant.setPosition(1000,4,4);
            fixture.world.loadedEntityList.addAll(List.of(camera,other,distant));
            fixture.world.sodium$getTracker().setRequiredNeighborRadius(0);
            fixture.world.sodium$getTracker().onChunkStatusAdded(0,0,ChunkStatus.FLAG_ALL);
            int atlas=fixture.atlas.getGlTextureId(),light=mc.entityRenderer.terrainLightmapTexture();
            texture(atlas,material,0);texture(light,material,1);
            var global=new RenderGlobal(mc);mc.renderGlobal=global;
            GlStateManager.disableBlend();GlStateManager.depthMask(true);
            GL11.glDisable(GL11.GL_FOG);GL11.glDisable(GL11.GL_LIGHTING);GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glMatrixMode(GL11.GL_PROJECTION);GL11.glLoadIdentity();GL11.glOrtho(-2,2,-2,2,.1,100);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);GL11.glLoadIdentity();
            int sentinel=GL11.glGenTextures();texture(sentinel,0,0);
            GL13.glActiveTexture(GL13.GL_TEXTURE1);GL11.glBindTexture(GL11.GL_TEXTURE_2D,sentinel);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);GL11.glBindTexture(GL11.GL_TEXTURE_2D,sentinel);
            GlStateManager.enableAlpha();
            int callerProgram=TerrainDrawProbe.program();GL20.glUseProgram(callerProgram);
            int vao=GL30.glGenVertexArrays();GL30.glBindVertexArray(vao);
            int buffer=GL15.glGenBuffers();GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,buffer);GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER,buffer);
            GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER,buffer);GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER,buffer);
            String state=TerrainDrawProbe.state();
            try {
                global.setWorldAndLoadRenderers(fixture.world);
                var owner=(ArgentumWorldRenderer)get(global,"argentumTerrain");check(owner!=null,"owner activation");
                check(get(global,"viewFrustum") instanceof NoopRenderChunkStorage,"single owner storage");
                var programs=(Map<?,?>)get(get(owner.getRenderSectionManager(),"chunkRenderer"),"programs");
                int[] programIds=programs.values().stream().mapToInt(p->((org.embeddedt.embeddium.impl.gl.GlObject)p).handle()).toArray();
                check(programIds.length>0,"actual owner programs");
                check(((java.util.List<?>)get(global,"renderInfos")).isEmpty(),"vanilla renderInfos");
                check(state.equals(TerrainDrawProbe.state()),"activation state");
                check(owner.beginEntityBatch(true),"entity backend initialization before reload");
                owner.discardEntityBatch();
                try(var scope=new myau.argentum.render.terrain.TerrainGlScope()){
                    try { owner.reload(); }
                    catch(RuntimeException | Error failure){failure.printStackTrace();throw failure;}
                    try(var commands=org.embeddedt.embeddium.impl.gl.device.RenderDevice.INSTANCE.createCommandList()){
                        check(commands!=null,"reload preserves caller managed device");
                    }
                }
                check(!owner.getModelInstancer().isInitialized(),"reload retires entity backend");
                check(owner.beginEntityBatch(true),"entity backend reinitialization after reload");
                owner.discardEntityBatch();
                var entityPrograms=(Map<?,?>)get(owner.getModelInstancer(),"programs");
                int[] entityProgramIds=entityPrograms.values().stream().mapToInt(p->((org.embeddedt.embeddium.impl.gl.GlObject)p).handle()).toArray();
                check(entityProgramIds.length>0,"initialized entity shader programs");
                int frame=0;
                for(int position=0;position<3;position++) {
                    camera.posX=position==1?5:4.5;camera.lastTickPosX=4.5;
                    mc.gameSettings.thirdPersonView=position==2?1:0;
                    GL11.glMatrixMode(GL11.GL_PROJECTION);GL11.glLoadIdentity();
                    double extent=position==2?4:2;GL11.glOrtho(-extent,extent,-extent,extent,.1,100);
                    GL11.glMatrixMode(GL11.GL_MODELVIEW);GL11.glLoadIdentity();if(position==2)GL11.glTranslated(0,0,-2);
                    state=TerrainDrawProbe.state();
                    for(int i=0;i<80;i++) {
                        global.setupTerrain(camera,.5,null,frame++,false);
                        Thread.sleep(2);
                    }
                    var viewport=owner.getLastViewport();
                    check(Math.abs(viewport.getTransform().x-(position==1?4.75:4.5))<.001,"interpolated camera X");
                    check(Math.abs(viewport.getTransform().z-(position==2?10:8))<.001,"third person viewport Z");
                    GL11.glClearColor(0,0,0,1);GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT);
                    for(var layer:EnumWorldBlockLayer.values())global.renderBlockLayer(layer,.5,0,camera);
                    var pixels=org.lwjgl.BufferUtils.createByteBuffer(128*128*4);
                    GL11.glReadPixels(0,0,128,128,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
                    int count=0;double sum=0;
                    for(int i=0;i<128*128;i++)if((pixels.get(i*4)&255)>10){count++;sum+=i%128;
                        double r=pixels.get(i*4)&255,g=pixels.get(i*4+1)&255,b=pixels.get(i*4+2)&255;
                        check(g/r>1.4&&g/r<1.8&&b/r>.24&&b/r<.36,"actual atlas/lightmap samples");}
                    check(count==((material==1?512:1024)/(position==2?4:1)),"material pixels "+material+" position "+position+": "+count);
                    double expected=63.5;if(position==1)expected-=8;
                    check(Math.abs(sum/count-expected)<1,"camera/material centroid "+sum/count+" expected "+expected);
                    check(state.equals(TerrainDrawProbe.state()),"setup/draw raw state");
                    filters(atlas);filters(light);
                    System.out.println("outer material="+material+" position="+position+" pixels="+count+" centroid="+sum/count);
                }
                var frustum=new net.minecraft.client.renderer.culling.ICamera(){
                    public void setPosition(double x,double y,double z){}
                    public boolean isBoundingBoxInFrustum(AxisAlignedBB box){return true;}
                };
                set(global,RenderGlobal.class,"renderEntitiesStartupCounter",0);
                for(int perspective=0;perspective<2;perspective++) {
                    mc.gameSettings.thirdPersonView=perspective;tilesDrawn.clear();entityDraws.clear();
                    global.renderEntities(camera,frustum,.5f);
                    check(tilesDrawn.size()==2&&Collections.frequency(tilesDrawn,ordinaryTile)==1&&Collections.frequency(tilesDrawn,globalTile)==1,"ordinary/global tiles exactly once: "+tilesDrawn);
                    check(entityDraws.size()==perspective+1&&Collections.frequency(entityDraws,other)==1&&Collections.frequency(entityDraws,camera)==perspective&&!entityDraws.contains(distant),"ordinary entity membership perspective="+perspective+" draws="+entityDraws+" camera="+camera+" other="+other);
                }
                System.out.println("ordinary/global tiles once; first/third-person entity membership passed");
                ((net.minecraft.client.multiplayer.ChunkProviderClient)fixture.world.getChunkProvider()).unloadChunk(0,0);
                for(int i=0;i<20;i++){global.setupTerrain(camera,.5,null,frame++,false);Thread.sleep(2);}
                check(owner.getVisibleChunkCount()==0,"unloaded sections gone");
                global.stopArgentumTerrain();check(get(global,"argentumTerrain")==null,"stop detaches");
                check(owner.getRenderSectionManager()==null,"stop destroys manager");
                check(!owner.getModelInstancer().isInitialized(),"stop retires entity backend");
                for(int program:entityProgramIds)check(!GL20.glIsProgram(program),"entity shader deletion");
                for(int program:programIds)check(!GL20.glIsProgram(program),"owner shader deletion");
                check(owner.draw(EnumWorldBlockLayer.SOLID,.5,camera)==0,"retired owner draw");
                var reloadedChunk=((net.minecraft.client.multiplayer.ChunkProviderClient)fixture.world.getChunkProvider()).loadChunk(0,0);
                reloadedChunk.getBlockStorageArray()[0]=fixture.storage;
                fixture.world.sodium$getTracker().onChunkStatusAdded(0,0,ChunkStatus.FLAG_ALL);
                global.loadRenderers();check(get(global,"argentumTerrain")!=owner,"reload generation");
                for(int i=0;i<60;i++){global.setupTerrain(camera,.5,null,frame++,false);Thread.sleep(2);}
                check(((ArgentumWorldRenderer)get(global,"argentumTerrain")).getVisibleChunkCount()>0,"reload has terrain before resource retirement");
                var generation=(ArgentumWorldRenderer)get(global,"argentumTerrain");
                set(mc,Minecraft.class,"defaultResourcePacks",List.of(new DefaultResourcePack(Map.of())));
                set(mc,Minecraft.class,"mcResourceManager",resources);
                var repository=(ResourcePackRepository)unsafe().allocateInstance(ResourcePackRepository.class);
                set(repository,ResourcePackRepository.class,"repositoryEntries",List.of());
                set(mc,Minecraft.class,"mcResourcePackRepository",repository);
                set(mc,Minecraft.class,"mcLanguageManager",new LanguageManager(new IMetadataSerializer(),"en_US"));
                boolean[] reloading={false};
                resources.registerReloadListener(manager->{if(reloading[0])try {
                    check(get(global,"argentumTerrain")==null&&generation.getRenderSectionManager()==null,"reload retires before resource listener");
                    check(NativeBuffer.getTotalAllocated()==baseline,"reload drains native outputs");
                    fixture.storage.set(4,4,4,Blocks.air.getDefaultState());
                    var replacement=CpuMeshingTest.sprite(255);
                    @SuppressWarnings("unchecked") var uploaded=(Map<String,TextureAtlasSprite>)get(fixture.atlas,"mapUploadedSprites");
                    uploaded.clear();uploaded.put("replacement",replacement);fixture.atlas.argentum$buildLookup();
                    set(mc,Minecraft.class,"blockRenderDispatcher",new BlockRendererDispatcher(Map.of(),CpuMeshingTest.model(replacement,false,true,0,16),fixture.atlas,false));
                }catch(Exception e){throw new RuntimeException(e);}});
                reloading[0]=true;mc.refreshResources();
                check(get(global,"argentumTerrain")!=generation,"resource generation replaced");
                for(int i=0;i<40;i++){global.setupTerrain(camera,.5,null,frame++,false);Thread.sleep(2);}
                GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT);
                for(var layer:EnumWorldBlockLayer.values())global.renderBlockLayer(layer,.5,0,camera);
                var empty=org.lwjgl.BufferUtils.createByteBuffer(128*128*4);GL11.glReadPixels(0,0,128,128,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,empty);
                for(int i=0;i<128*128;i++)check((empty.get(i*4)&255)==0,"resource replacement stale terrain");
                // Fail initial chunk discovery after the real manager, shaders and workers exist.
                reloadedChunk.getBlockStorageArray()[0]=new net.minecraft.world.chunk.storage.ExtendedBlockStorage(0,true){
                    @Override public boolean isEmpty(){throw new IllegalStateException("deliberate initial section failure");}
                };
                String beforeFailure=TerrainDrawProbe.state();global.loadRenderers();
                check(get(global,"argentumTerrain")==null&&!(get(global,"viewFrustum") instanceof NoopRenderChunkStorage),"partial init fallback");
                check(Thread.getAllStackTraces().keySet().stream().noneMatch(t->t.isAlive()&&t.getName().startsWith("Chunk Render Task Executor")),"partial init worker leak");
                check(NativeBuffer.getTotalAllocated()==baseline,"partial init native output balance");
                check(beforeFailure.equals(TerrainDrawProbe.state()),"partial init caller state");
                reloadedChunk.getBlockStorageArray()[0]=fixture.storage;global.loadRenderers();
                check(get(global,"argentumTerrain")!=null,"recover after partial init failure");
                var beforeWorldReplacement=(ArgentumWorldRenderer)get(global,"argentumTerrain");
                try(var replacementWorld=new CpuMeshingTest.Fixture(Blocks.air,sprite,CpuMeshingTest.model(sprite,false,true,0,16),false)) {
                    mc.theWorld=replacementWorld.world;camera.worldObj=replacementWorld.world;
                    global.setWorldAndLoadRenderers(replacementWorld.world);
                    check(beforeWorldReplacement.getRenderSectionManager()==null&&beforeWorldReplacement.draw(EnumWorldBlockLayer.SOLID,.5,camera)==0,"world replacement retires old owner");
                    global.setupTerrain(camera,.5,null,frame++,false);
                    check(((ArgentumWorldRenderer)get(global,"argentumTerrain")).getVisibleChunkCount()==0,"replacement empty world");
                }
                // Reject resource capture before manager allocation and verify old Noop storage becomes vanilla.
                set(mc,Minecraft.class,"blockRenderDispatcher",null);global.loadRenderers();
                check(get(global,"argentumTerrain")==null,"failed candidate detached");
                check(!(get(global,"viewFrustum") instanceof NoopRenderChunkStorage),"failure replaces Noop storage");
                ((ViewFrustum)get(global,"viewFrustum")).deleteGlResources();
                global.setWorldAndLoadRenderers(null);check(get(global,"argentumTerrain")==null,"world detach");
                check(NativeBuffer.getTotalAllocated()==baseline,"outer native output balance");
                GlStateManager.disableAlpha();check(!GL11.glIsEnabled(GL11.GL_ALPHA_TEST),"Minecraft alpha cache");
                check(GL11.glGetError()==0,"outer GL error");
            } finally {
                global.stopArgentumTerrain();GL11.glDeleteTextures(sentinel);fixture.atlas.deleteGlTexture();
                ((DynamicTexture)get(mc.entityRenderer,"lightmapTexture")).deleteGlTexture();
                GL20.glUseProgram(0);GL20.glDeleteProgram(callerProgram);GL30.glBindVertexArray(0);GL30.glDeleteVertexArrays(vao);GL15.glDeleteBuffers(buffer);
            }
        }
    }
    static void texture(int id,int material,int unit) {
        GL11.glBindTexture(GL11.GL_TEXTURE_2D,id);var pixels=org.lwjgl.BufferUtils.createByteBuffer(64);
        for(int i=0;i<16;i++)pixels.put((byte)(unit==0?200:128)).put((byte)(unit==0?160:255)).put((byte)(unit==0?120:64)).put((byte)(unit==0&&material==1&&i<8?0:255));
        pixels.flip();GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL11.GL_RGBA8,16,1,0,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_NEAREST);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_NEAREST);
    }
    static void filters(int id) {
        int bound=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);GL11.glBindTexture(GL11.GL_TEXTURE_2D,id);
        check(GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER)==GL11.GL_NEAREST,"owner min filter");
        check(GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER)==GL11.GL_NEAREST,"owner mag filter");GL11.glBindTexture(GL11.GL_TEXTURE_2D,bound);
    }
}
