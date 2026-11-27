package myau.argentum.render.terrain.compile.pipeline;

import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.Field;
import java.util.*;
import javax.imageio.ImageIO;
import myau.argentum.render.blockentity.*;
import myau.argentum.render.terrain.*;
import myau.argentum.render.terrain.compile.PrimitiveBuiltRenderSectionData;
import myau.config.Config;
import myau.platform.GlfwProbeContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.renderer.tileentity.*;
import net.minecraft.client.resources.*;
import net.minecraft.client.resources.data.IMetadataSection;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.init.*;
import net.minecraft.tileentity.TileEntitySkull;
import net.minecraft.util.*;
import org.embeddedt.embeddium.impl.common.util.NativeBuffer;
import org.embeddedt.embeddium.impl.render.chunk.map.ChunkStatus;
import org.lwjgl.opengl.*;

/** Generated atlas/world through retained terrain sections; no Minecraft game loop. */
public final class SkullTerrainProbe {
    static Field field(Class<?> type,String name)throws Exception {
        for(;type!=null;type=type.getSuperclass())try{var f=type.getDeclaredField(name);f.setAccessible(true);return f;}catch(NoSuchFieldException ignored){}
        throw new NoSuchFieldException(name);
    }
    static void set(Object object,Class<?> type,String name,Object value)throws Exception {field(type,name).set(object,value);}
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    static BufferedImage pattern(int w,int h){var image=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);for(int y=0;y<h;y++)for(int x=0;x<w;x++)image.setRGB(x,y,((x/4+y/4)&1)==0?0xffe8a070:0xff70b8e0);return image;}
    static final class Resources implements IReloadableResourceManager {
        final Map<ResourceLocation,byte[]> images=new HashMap<>();
        void put(ResourceLocation name,BufferedImage image)throws Exception {var out=new ByteArrayOutputStream();ImageIO.write(image,"png",out);images.put(name,out.toByteArray());}
        public Set<String> getResourceDomains(){return Set.of("minecraft");}
        public IResource getResource(ResourceLocation name)throws IOException {
            byte[] bytes=images.get(name);if(bytes==null)throw new FileNotFoundException(name.toString());
            return new IResource(){public ResourceLocation getResourceLocation(){return name;}public InputStream getInputStream(){return new ByteArrayInputStream(bytes);}public boolean hasMetadata(){return false;}public <T extends IMetadataSection>T getMetadata(String ignored){return null;}public String getResourcePackName(){return "generated";}};
        }
        public List<IResource> getAllResources(ResourceLocation name)throws IOException{return List.of(getResource(name));}
        public void reloadResources(List<IResourcePack> packs){}public void registerReloadListener(IResourceManagerReloadListener listener){}
    }
    static void reset(boolean nativeLighting){
        GL20.glUseProgram(0);GL30.glBindVertexArray(0);GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,0);
        GlStateManager.matrixMode(GL11.GL_PROJECTION);GlStateManager.loadIdentity();GL11.glOrtho(-1,1,-1,1,.1,100);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);GlStateManager.loadIdentity();
        GlStateManager.setActiveTexture(GL13.GL_TEXTURE1);GlStateManager.disableTexture2D();GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);GlStateManager.enableTexture2D();
        GlStateManager.disableFog();GlStateManager.disableBlend();GlStateManager.disableCull();GlStateManager.enableDepth();GlStateManager.depthMask(true);GlStateManager.depthFunc(GL11.GL_LEQUAL);GlStateManager.enableAlpha();GlStateManager.alphaFunc(GL11.GL_GREATER,.1f);GlStateManager.color(1,1,1,1);
        if(nativeLighting)RenderHelper.enableStandardItemLighting();else RenderHelper.disableStandardItemLighting();
        GL11.glClearColor(0,0,0,0);GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT);
    }
    static byte[] pixels(){var b=org.lwjgl.BufferUtils.createByteBuffer(128*128*4);GL11.glReadPixels(0,0,128,128,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,b);byte[] p=new byte[b.remaining()];b.get(p);return p;}
    static void compare(byte[] expected,byte[] actual,String label){int silhouette=0,different=0,lit=0,max=0;for(int i=0;i<128*128;i++){
        boolean e=(expected[i*4]&255)>5,a=(actual[i*4]&255)>5;if(e!=a)silhouette++;if(a)lit++;
        if(e&&a)for(int c=0;c<3;c++){int d=Math.abs((expected[i*4+c]&255)-(actual[i*4+c]&255));max=Math.max(max,d);if(d>2)different++;}
    }System.out.println(label+" lit="+lit+" silhouette="+silhouette+" differing="+different+" maxRGB="+max);check(lit>100&&silhouette==0&&different==0,"retained terrain pixels "+label);}
    static byte[] checkedTerrain(RenderGlobal global,EntityArmorStand camera){
        reset(false);int program=TerrainDrawProbe.program(),vao=GL30.glGenVertexArrays(),buffer=GL15.glGenBuffers();
        GL20.glUseProgram(program);GL30.glBindVertexArray(vao);GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,buffer);GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER,buffer);GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER,buffer);GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER,buffer);
        try{String before=TerrainDrawProbe.state();for(var layer:EnumWorldBlockLayer.values())global.renderBlockLayer(layer,.5,0,camera);check(before.equals(TerrainDrawProbe.state()),"nonzero caller program/VAO/buffer state restored");return pixels();}
        finally{GL20.glUseProgram(0);GL30.glBindVertexArray(0);GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,0);GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER,0);GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER,0);GL15.glDeleteBuffers(buffer);GL30.glDeleteVertexArrays(vao);GL20.glDeleteProgram(program);}
    }
    static int references(SlotSheet.Entry entry)throws Exception{return field(entry.getClass(),"references").getInt(entry);}
    static int settle(RenderGlobal global,EntityArmorStand camera,int frame)throws Exception {
        reset(false);for(int i=0;i<100;i++){global.setupTerrain(camera,.5,null,frame++,false);Thread.sleep(2);}return frame;
    }
    static PrimitiveBuiltRenderSectionData data(ArgentumWorldRenderer owner){
        return (PrimitiveBuiltRenderSectionData)owner.getRenderSectionManager().getAllRenderSections().stream().filter(s->s.getChunkX()==0&&s.getChunkY()==0&&s.getChunkZ()==0).findFirst().orElseThrow().getBuiltContext();
    }
    @SuppressWarnings("unchecked") static Map<Class<?>,TileEntitySpecialRenderer<?>> renderers(){
        try{return (Map<Class<?>,TileEntitySpecialRenderer<?>>)field(TileEntityRendererDispatcher.class,"mapSpecialRenderers").get(TileEntityRendererDispatcher.instance);}catch(Exception e){throw new AssertionError(e);}
    }
    static void entities(RenderGlobal global,EntityArmorStand camera)throws Exception {
        set(global,RenderGlobal.class,"renderEntitiesStartupCounter",0);global.renderEntities(camera,new net.minecraft.client.renderer.culling.ICamera(){public void setPosition(double x,double y,double z){}public boolean isBoundingBoxInFrustum(AxisAlignedBB box){return true;}},.5f);
    }
    static byte[] terrain(RenderGlobal global,EntityArmorStand camera){
        reset(false);for(var layer:EnumWorldBlockLayer.values())global.renderBlockLayer(layer,.5,0,camera);return pixels();
    }
    static final class CustomRenderer extends TileEntitySkullRenderer {
        int calls;
        @Override public void renderTileEntityAt(TileEntitySkull tile,double x,double y,double z,float ticks,int stage){calls++;super.renderTileEntityAt(tile,x,y,z,ticks,stage);}
    }
    @SuppressWarnings("unchecked") public static void main(String[] args)throws Exception {
        Bootstrap.register();Minecraft previous=Minecraft.getMinecraft();boolean oldBaking=Config.blockEntityBaking(),oldInstancing=Config.entityInstancing();
        try(var gl=new GlfwProbeContext(128,128)){
            var u=(sun.misc.Unsafe)field(sun.misc.Unsafe.class,"theUnsafe").get(null);var mc=(Minecraft)u.allocateInstance(Minecraft.class);set(null,Minecraft.class,"theMinecraft",mc);
            set(null,Config.class,"blockEntityBaking",true);set(null,Config.class,"entityInstancing",false);
            mc.gameSettings=new GameSettings();mc.gameSettings.renderDistanceChunks=4;mc.gameSettings.ambientOcclusion=0;
            set(mc,Minecraft.class,"mcThread",Thread.currentThread());set(mc,Minecraft.class,"mcProfiler",new net.minecraft.profiler.Profiler());
            mc.thePlayer=(net.minecraft.client.entity.EntityPlayerSP)u.allocateInstance(net.minecraft.client.entity.EntityPlayerSP.class);
            var resources=new Resources();set(mc,Minecraft.class,"mcResourceManager",resources);
            var names=new HashMap<String,TextureAtlasSprite>();BakedBlockEntities.registerSprites(names,"minecraft:font/ascii");names.put("test",null);names.put("item",null);
            for(String name:names.keySet()){var id=new ResourceLocation(name);int w=name.contains("double")?128:64,h=name.contains("sign")?32:64;if(name.contains("font/")){w=128;h=128;}resources.put(new ResourceLocation(id.getResourceDomain(),"textures/"+id.getResourcePath()+".png"),pattern(w,h));}
            BannerTerrainChecks.resources(resources);
            ItemFrameTerrainChecks.resources(resources);
            resources.images.put(new ResourceLocation("font/glyph_sizes.bin"),new byte[65536]);
            var textures=new TextureManager(resources);set(mc,Minecraft.class,"renderEngine",textures);
            mc.fontRendererObj=new FontRenderer(mc.gameSettings,new ResourceLocation("textures/font/ascii.png"),textures,false);mc.fontRendererObj.onResourceManagerReload(resources);
            var atlas=new TextureMap("textures");set(mc,Minecraft.class,"textureMapBlocks",atlas);atlas.setMipmapLevels(0);atlas.loadSprites(resources,m->{m.registerSprite(new ResourceLocation("test"));m.registerSprite(new ResourceLocation("item"));});((Map<ResourceLocation,ITextureObject>)field(TextureManager.class,"mapTextureObjects").get(textures)).put(TextureMap.locationBlocksTexture,atlas);
            var skin=new ThreadDownloadImageData(null,null,null,null);skin.setBufferedImage(pattern(64,64));((Map<ResourceLocation,ITextureObject>)field(TextureManager.class,"mapTextureObjects").get(textures)).put(DefaultPlayerSkin.getDefaultSkinLegacy(),skin);
            var sprite=CpuMeshingTest.sprite(255);
            try(var fixture=new CpuMeshingTest.Fixture(Blocks.skull,sprite,CpuMeshingTest.model(sprite,false,true,0,16),false)){
                long baseline=NativeBuffer.getTotalAllocated();mc.theWorld=fixture.world;set(mc,Minecraft.class,"blockRenderDispatcher",fixture.dispatcher);
                var manager=new RenderManager(textures,null);manager.setRenderShadow(false);set(mc,Minecraft.class,"renderManager",manager);
                mc.entityRenderer=new EntityRenderer(mc,resources);int light=mc.entityRenderer.terrainLightmapTexture();GL11.glBindTexture(GL11.GL_TEXTURE_2D,light);var white=org.lwjgl.BufferUtils.createByteBuffer(16*16*4);while(white.hasRemaining())white.put((byte)255);white.flip();GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL11.GL_RGBA8,16,16,0,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,white);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_NEAREST);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_NEAREST);GlStateManager.bindTexture(0);
                var camera=new EntityArmorStand(fixture.world);camera.posX=camera.prevPosX=camera.lastTickPosX=4.5;camera.posY=camera.prevPosY=camera.lastTickPosY=4.25;camera.posZ=camera.prevPosZ=camera.lastTickPosZ=8;set(mc,Minecraft.class,"renderViewEntity",camera);
                fixture.world.sodium$getTracker().setRequiredNeighborRadius(0);fixture.world.sodium$getTracker().onChunkStatusAdded(0,0,ChunkStatus.FLAG_ALL);
                var pos=new BlockPos(4,4,4);var tile=new TileEntitySkull();fixture.world.getChunkFromChunkCoords(0,0).addTileEntity(pos,tile);
                var global=new RenderGlobal(mc);mc.renderGlobal=global;int frame=0;
                try{
                    for(int type:new int[]{0,1,2,4,3})for(var facing:List.of(EnumFacing.UP,EnumFacing.NORTH,EnumFacing.SOUTH,EnumFacing.WEST,EnumFacing.EAST)){
                        fixture.storage.set(4,4,4,Blocks.skull.getDefaultState().withProperty(net.minecraft.block.BlockSkull.FACING,facing));tile.updateContainingBlockInfo();tile.setType(type);tile.setSkullRotation(7);reset(false);global.setWorldAndLoadRenderers(fixture.world);var owner=global.getArgentumTerrain();check(owner!=null,"production terrain owner");BakedBlockEntities.prepare(List.of(tile));
                        SlotSheet.Entry head=tile.argentum$getBakedHead();if(type==3)check(head!=null,"prepared player head");
                        frame=settle(global,camera,frame);
                        var section=owner.getRenderSectionManager().getAllRenderSections().stream().filter(s->s.getChunkX()==0&&s.getChunkY()==0&&s.getChunkZ()==0).findFirst().orElseThrow();
                        var data=(PrimitiveBuiltRenderSectionData)section.getBuiltContext();check(data!=null&&!data.culledBlockEntities.contains(tile),"successful skull suppression "+type);check(((TerrainBuildOwnership)field(ArgentumRenderSectionManager.class,"ownership").get(owner.getRenderSectionManager())).pendingCount()==0,"uploaded outputs deleted");
                        if(head!=null)check(references(head)==1,"installed mesh keeps one head pin after output deletion");
                        reset(false);String before=TerrainDrawProbe.state();for(var layer:EnumWorldBlockLayer.values())global.renderBlockLayer(layer,.5,0,camera);check(before.equals(TerrainDrawProbe.state()),"draw restores driver state");byte[] actual=pixels();if(type==0&&facing==EnumFacing.UP)check(Arrays.equals(actual,checkedTerrain(global,camera)),"nonzero caller state keeps terrain pixels");
                        entities(global,camera);check(Arrays.equals(actual,pixels()),"ordinary tile pass adds no duplicate skull pixels");
                        reset(true);TileEntityRendererDispatcher.instance.cacheActiveRenderInfo(fixture.world,textures,mc.fontRendererObj,camera,0);var renderer=TileEntityRendererDispatcher.instance.getSpecialRenderer(tile);renderer.renderTileEntityAt(tile,-.5,-.25,-4,0,-1);byte[] expected=pixels();compare(expected,actual,"skull "+type+" "+facing);
                        if(type==3&&facing==EnumFacing.UP){
                            tile.setSkullRotation(9);frame=settle(global,camera,frame);check(data(owner)!=data&&references(head)==1,"replacement balances old and new snapshot pins");
                            actual=terrain(global,camera);reset(true);renderer.renderTileEntityAt(tile,-.5,-.25,-4,0,-1);compare(pixels(),actual,"rotated head replacement");
                            global.loadRenderers();check(references(head)==0&&!head.use(),"reload releases old mesh before slot eviction");owner=global.getArgentumTerrain();BakedBlockEntities.prepare(List.of(tile));head=tile.argentum$getBakedHead();frame=settle(global,camera,frame);check(head!=null&&references(head)==1,"reload installs fresh pinned head");
                            fixture.storage.set(4,4,4,Blocks.air.getDefaultState());fixture.world.getChunkFromChunkCoords(0,0).removeTileEntity(pos);global.markBlockRangeForRenderUpdate(4,4,4,4,4,4);frame=settle(global,camera,frame);check(references(head)==0,"empty section replacement releases head pin");check(Arrays.equals(terrain(global,camera),new byte[128*128*4]),"removed head has no terrain pixels");
                            fixture.storage.set(4,4,4,Blocks.skull.getDefaultState());fixture.world.getChunkFromChunkCoords(0,0).addTileEntity(pos,tile);
                        }
                        global.setWorldAndLoadRenderers(null);if(head!=null)check(references(head)==0&&!head.use(),"world retirement releases head pin before slot eviction");check(NativeBuffer.getTotalAllocated()==baseline,"native output balance");check(GL11.glGetError()==0,"GL errors");
                    }
                    var renderers=renderers();
                    var nativeRenderer=(TileEntitySkullRenderer)renderers.get(TileEntitySkull.class);
                    var uploaded=(Map<String,TextureAtlasSprite>)field(TextureMap.class,"mapUploadedSprites").get(atlas);
                    for(int mode=0;mode<4;mode++){
                        tile.setType(mode==2?3:1);tile.setSkullRotation(0);fixture.storage.set(4,4,4,Blocks.skull.getDefaultState());tile.updateContainingBlockInfo();
                        set(null,Config.class,"blockEntityBaking",mode!=0);TextureAtlasSprite removed=mode==1?uploaded.remove(BakedBlockEntities.WITHER_SKULL):null;
                        var custom=new CustomRenderer();custom.setRendererDispatcher(TileEntityRendererDispatcher.instance);renderers.put(TileEntitySkull.class,mode==3?custom:nativeRenderer);
                        try{
                            reset(false);global.setWorldAndLoadRenderers(fixture.world);var owner=global.getArgentumTerrain();frame=settle(global,camera,frame);
                            check(data(owner).culledBlockEntities.contains(tile),"native membership fallback "+mode);check(Arrays.equals(terrain(global,camera),new byte[128*128*4]),"fallback has no terrain geometry "+mode);
                            reset(true);entities(global,camera);byte[] actual=pixels();if(mode==3)check(custom.calls==1,"custom renderer invoked exactly once by production tile pass");
                            reset(true);nativeRenderer.renderTileEntityAt(tile,-.5,-.25,-4,0,-1);compare(pixels(),actual,"native fallback "+mode);
                            if(mode==2){var head=tile.argentum$getBakedHead();check(head!=null,"visible fallback prepares pending head");frame=settle(global,camera,frame);check(!data(owner).culledBlockEntities.contains(tile)&&references(head)==1,"pending to ready rebuild installs head mesh");actual=terrain(global,camera);reset(true);nativeRenderer.renderTileEntityAt(tile,-.5,-.25,-4,0,-1);compare(pixels(),actual,"pending to ready retained head");}
                        }finally{global.setWorldAndLoadRenderers(null);if(removed!=null)uploaded.put(BakedBlockEntities.WITHER_SKULL,removed);renderers.put(TileEntitySkull.class,nativeRenderer);nativeRenderer.setRendererDispatcher(TileEntityRendererDispatcher.instance);}
                        check(NativeBuffer.getTotalAllocated()==baseline,"fallback native output balance");check(GL11.glGetError()==0,"fallback GL errors");
                    }
                    EnderTerrainChecks.run(fixture,mc,global,camera,baseline);
                    // Banners: only one fixture tile exists and the skull loop left this entity free.
                    fixture.storage.set(4,4,4,Blocks.air.getDefaultState());fixture.world.getChunkFromChunkCoords(0,0).removeTileEntity(pos);set(null,Config.class,"blockEntityBaking",false);reset(false);global.setWorldAndLoadRenderers(fixture.world);frame=settle(global,camera,frame);check(NativeBuffer.getTotalAllocated()==baseline,"banners begin from a balanced empty fixture");
                    set(null,Config.class,"blockEntityBaking",true);
                    for(boolean instancing:new boolean[]{false,true}){set(null,Config.class,"entityInstancing",instancing);BannerTerrainChecks.run(fixture,mc,global,camera,baseline);global.setWorldAndLoadRenderers(null);}
                    for(boolean instancing:new boolean[]{false,true}){set(null,Config.class,"entityInstancing",instancing);ItemFrameTerrainChecks.run(fixture,mc,global,camera,baseline);global.setWorldAndLoadRenderers(null);}
                }finally{global.setWorldAndLoadRenderers(null);GL11.glDeleteTextures(light);}
            }finally{mc.fontRendererObj.argentum$shutdownTextRenderer();atlas.deleteGlTexture();for(var texture:new HashSet<>(((Map<ResourceLocation,ITextureObject>)field(TextureManager.class,"mapTextureObjects").get(textures)).values()))if(texture instanceof AbstractTexture owned)owned.deleteGlTexture();TextureUtil.missingTexture.deleteGlTexture();}
        }finally{set(null,Minecraft.class,"theMinecraft",previous);set(null,Config.class,"blockEntityBaking",oldBaking);set(null,Config.class,"entityInstancing",oldInstancing);}
        System.out.println("Production retained skull, Ender Chest and banner terrain GPU checks passed");
    }
}
