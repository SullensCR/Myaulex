package myau.argentum.render.terrain.compile.pipeline;

import myau.argentum.render.entity.EntityCullingOptions;
import myau.argentum.render.terrain.ArgentumWorldRenderer;
import myau.config.Config;
import myau.platform.GlfwProbeContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.*;
import net.minecraft.client.resources.data.IMetadataSerializer;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.entity.passive.EntityCow;
import net.minecraft.init.*;
import net.minecraft.util.*;
import org.embeddedt.embeddium.impl.common.util.NativeBuffer;
import org.embeddedt.embeddium.impl.render.chunk.map.ChunkStatus;
import org.lwjgl.opengl.*;
import java.util.*;
import static myau.argentum.render.terrain.compile.pipeline.TerrainOwnerProbe.*;

/** Real cow renderer and model through RenderGlobal; generated resources, no game loop. */
public final class LivingEntityProbe {
    static final ICamera FRUSTUM=new ICamera(){
        public void setPosition(double x,double y,double z){}
        public boolean isBoundingBoxInFrustum(AxisAlignedBB box){return true;}
    };
    static final class CowRenderer extends RenderCow {
        int names,unknownLayers;
        boolean failNames;
        ArgentumWorldRenderer owner;
        CowRenderer(RenderManager manager,ArgentumWorldRenderer owner){super(manager,new net.minecraft.client.model.ModelCow(),.7f);this.owner=owner;}
        @Override protected boolean canRenderName(EntityCow cow){
            try {
                check(get(owner.getEntityInstancing(),"activeCapture")==null,"names after capture release");
                check(!owner.getModelInstancer().isBatchActive(),"names after instance flush");
            } catch(Exception failure){throw new AssertionError(failure);}
            names++;
            if(failNames)throw new IllegalStateException("deliberate deferred name failure");
            return false; // Observe real deferred dispatch without requiring a font fixture.
        }
        void addUnknownLayer(){
            addLayer(new net.minecraft.client.renderer.entity.layers.LayerRenderer<EntityCow>(){
                public boolean shouldCombineTextures(){return false;}
                public void doRenderLayer(EntityCow cow,float a,float b,float ticks,float d,float e,float f,float scale){
                    try {
                        Object capture=get(owner.getEntityInstancing(),"activeCapture");
                        check(capture==null||!(boolean)get(capture,"modelActive"),"unknown layer immediate fallback");
                    } catch(Exception failure){throw new AssertionError(failure);}
                    unknownLayers++;
                    GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
                    try {
                        GL11.glDisable(GL11.GL_TEXTURE_2D);GL11.glDisable(GL11.GL_LIGHTING);
                        GL11.glDisable(GL11.GL_CULL_FACE);GL11.glDisable(GL11.GL_DEPTH_TEST);
                        GL11.glColor3f(0,0,1);GL11.glBegin(GL11.GL_QUADS);
                        GL11.glVertex3f(11*scale,4*scale,-12*scale);GL11.glVertex3f(13*scale,4*scale,-12*scale);
                        GL11.glVertex3f(13*scale,6*scale,-12*scale);GL11.glVertex3f(11*scale,6*scale,-12*scale);GL11.glEnd();
                    } finally {GL11.glPopAttrib();}
                }
            });
        }
    }
    static void place(net.minecraft.entity.Entity entity,double x,double y,double z){
        entity.setPosition(x,y,z);entity.lastTickPosX=entity.prevPosX=x;
        entity.lastTickPosY=entity.prevPosY=y;entity.lastTickPosZ=entity.prevPosZ=z;
    }
    static int compiled(CowRenderer renderer)throws Exception {
        int count=0;for(ModelRenderer part:renderer.getMainModel().boxList)if((boolean)get(part,"compiled"))count++;
        return count;
    }
    static long[] frame(RenderGlobal global,EntityArmorStand camera,CowRenderer renderer,boolean enabled)throws Exception {
        set(null,Config.class,"entityInstancing",enabled);renderer.names=0;renderer.unknownLayers=0;
        prepareFrame();
        global.renderEntities(camera,FRUSTUM,.5f);
        check(renderer.names==2,"exactly two name dispatches after flush: "+renderer.names);
        check(GL11.glGetError()==0,"entity frame GL error");
        var pixels=org.lwjgl.BufferUtils.createByteBuffer(128*128*4);
        GL11.glReadPixels(0,0,128,128,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
        int left=0,right=0,gap=0,blue=0;long redSum=0,greenSum=0;
        for(int y=0;y<128;y++)for(int x=0;x<128;x++){
            int p=(y*128+x)*4;
            if((pixels.get(p)&255)+(pixels.get(p+1)&255)+(pixels.get(p+2)&255)<24)continue;
            int r=pixels.get(p)&255,g=pixels.get(p+1)&255,b=pixels.get(p+2)&255;
            redSum+=r;greenSum+=g;if(b>r+40&&b>g+40)blue++;
            if(x<59)left++;else if(x>68)right++;else gap++;
        }
        check(left>50&&right>50&&gap==0,"separate cow pixels: "+left+"/"+right+" gap="+gap);
        var instancing=renderer.owner.getEntityInstancing();
        int entities=(int)get(instancing,"entityCount"),parts=(int)get(instancing,"instanceCount"),draws=(int)get(instancing,"drawCount");
        if(enabled)check(entities==2&&parts>2&&draws>0&&draws<parts,"real batching: "+instancing.getDebugString());
        else check(entities==0&&parts==0&&draws==0,"disabled vanilla fallback: "+instancing.getDebugString());
        check(get(instancing,"activeCapture")==null&&!renderer.owner.getModelInstancer().isBatchActive(),"terminal capture/batch cleanup");
        cacheChecks();
        System.out.println("enabled="+enabled+" pixels="+left+"/"+right+" gap="+gap+" names="+renderer.names+" blue="+blue+" red/green="+redSum+"/"+greenSum+" "+instancing.getDebugString());
        return new long[]{redSum,greenSum,blue};
    }
    static void prepareFrame(){
        GL20.glUseProgram(0);GL30.glBindVertexArray(0);
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.color(1,1,1,1);GlStateManager.enableTexture2D();GlStateManager.enableAlpha();
        GlStateManager.enableDepth();GlStateManager.depthFunc(GL11.GL_LEQUAL);GlStateManager.depthMask(true);
        GlStateManager.disableLighting();GlStateManager.disableBlend();GlStateManager.disableFog();
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);GlStateManager.loadIdentity();
        GL11.glClearColor(0,0,0,1);GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT);
    }
    static void cacheChecks(){
        check(GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)==0&&GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING)==0,"common program/VAO restoration");
        int active=GlStateManager.getActiveTextureUnit();
        check(GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)==active,"active texture cache coherence");
        for(int unit:new int[]{OpenGlHelper.defaultTexUnit,OpenGlHelper.lightmapTexUnit}){
            GL13.glActiveTexture(unit);
            check(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)==GlStateManager.getBoundTexture(unit),"texture binding cache coherence on "+unit);
        }
        GL13.glActiveTexture(active);
        var cachedColor=new org.joml.Vector4f();GlStateManager.getCachedColor(cachedColor);
        var actualColor=org.lwjgl.BufferUtils.createFloatBuffer(4);GL11.glGetFloatv(GL11.GL_CURRENT_COLOR,actualColor);
        check(cachedColor.equals(new org.joml.Vector4f(actualColor)),"current color cache coherence");
    }
    static boolean[] arrowFrame(RenderGlobal global,EntityArmorStand camera,ArgentumWorldRenderer owner,boolean enabled)throws Exception {
        set(null,Config.class,"entityInstancing",enabled);prepareFrame();global.renderEntities(camera,FRUSTUM,.5f);
        var data=org.lwjgl.BufferUtils.createByteBuffer(128*128*4);
        GL11.glReadPixels(0,0,128,128,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,data);
        var mask=new boolean[128*128];int left=0,right=0,gap=0;
        for(int i=0;i<mask.length;i++)if((data.get(i*4)&255)+(data.get(i*4+1)&255)+(data.get(i*4+2)&255)>24){
            mask[i]=true;if(i%128<59)left++;else if(i%128>68)right++;else gap++;
        }
        check(left>8&&right>8&&gap==0,"separate arrow silhouettes "+left+"/"+right+" gap="+gap);
        var instancing=owner.getEntityInstancing();
        check((int)get(instancing,"entityCount")== (enabled?2:0),"captured arrow count");
        check((int)get(instancing,"instanceCount")== (enabled?2:0),"arrow instance count");
        check((int)get(instancing,"drawCount")== (enabled?1:0),"arrows batch into one draw");
        check(get(instancing,"activeCapture")==null&&!owner.getModelInstancer().isBatchActive(),"arrows terminal cleanup");
        cacheChecks();check(GL11.glGetError()==0,"arrow GL error");
        System.out.println("arrows enabled="+enabled+" pixels="+left+"/"+right+" gap="+gap+" "+instancing.getDebugString());
        return mask;
    }
    static final class SpawnerLogic extends net.minecraft.tileentity.MobSpawnerBaseLogic {
        final net.minecraft.world.World world;final ArgentumWorldRenderer owner;final int depth;
        SpawnerLogic nested;boolean fail;
        SpawnerLogic(net.minecraft.world.World world,ArgentumWorldRenderer owner,int depth){this.world=world;this.owner=owner;this.depth=depth;}
        public void func_98267_a(int event){}
        public net.minecraft.world.World getSpawnerWorld(){return world;}
        public BlockPos getSpawnerPosition(){return new BlockPos(0,0,0);}
        @Override public net.minecraft.entity.Entity func_180612_a(net.minecraft.world.World world){
            try {check((int)get(owner.getEntityInstancing(),"displayEntityDepth")==depth,"direct spawner nesting depth "+depth);}
            catch(Exception e){throw new AssertionError(e);}
            check(!owner.getEntityInstancing().isBatchActive(),"display entities bypass active world batch");
            if(nested!=null)net.minecraft.client.renderer.tileentity.TileEntityMobSpawnerRenderer.renderMob(nested,0,0,0,.5f);
            if(fail)throw new IllegalStateException("deliberate spawner lookup failure");
            return null;
        }
    }
    public static void main(String[] args)throws Exception {
        Bootstrap.register();
        try(var gl=new GlfwProbeContext(128,128)){scene();}
        System.out.println("Real living entity production drawing checks passed");
    }
    @SuppressWarnings("unchecked") static void scene()throws Exception {
        var previous=Minecraft.getMinecraft();var oldCulling=Config.entityCulling();boolean oldInstancing=Config.entityInstancing();
        var sprite=CpuMeshingTest.sprite(255);
        try(var fixture=new CpuMeshingTest.Fixture(Blocks.stone,sprite,CpuMeshingTest.model(sprite,false,false,0,16),false)){
            long baseline=NativeBuffer.getTotalAllocated();
            var mc=(Minecraft)unsafe().allocateInstance(Minecraft.class);set(null,Minecraft.class,"theMinecraft",mc);
            mc.thePlayer=(net.minecraft.client.entity.EntityPlayerSP)unsafe().allocateInstance(net.minecraft.client.entity.EntityPlayerSP.class);
            mc.gameSettings=new GameSettings();mc.gameSettings.renderDistanceChunks=4;
            set(mc,Minecraft.class,"mcThread",Thread.currentThread());set(mc,Minecraft.class,"mcProfiler",new net.minecraft.profiler.Profiler());
            var resources=new SimpleReloadableResourceManager(new IMetadataSerializer());resources.reloadResourcePack(new DefaultResourcePack(Map.of()));
            var textures=new TextureManager(resources);set(mc,Minecraft.class,"renderEngine",textures);
            set(mc,Minecraft.class,"textureMapBlocks",fixture.atlas);set(mc,Minecraft.class,"blockRenderDispatcher",fixture.context.dispatcher);
            var manager=new RenderManager(textures,null);manager.setRenderShadow(false);set(mc,Minecraft.class,"renderManager",manager);
            mc.entityRenderer=new EntityRenderer(mc,resources);mc.theWorld=fixture.world;
            var camera=new EntityArmorStand(fixture.world);place(camera,4.5,4.6,8);set(mc,Minecraft.class,"renderViewEntity",camera);
            var a=new EntityCow(fixture.world);place(a,3,4,4);var b=new EntityCow(fixture.world);place(b,6,4,4);
            fixture.world.loadedEntityList.addAll(List.of(a,b));
            fixture.world.sodium$getTracker().setRequiredNeighborRadius(0);fixture.world.sodium$getTracker().onChunkStatusAdded(0,0,ChunkStatus.FLAG_ALL);
            set(null,Config.class,"entityCulling",new EntityCullingOptions(false,50));
            var cowTexture=new DynamicTexture(16,16);Arrays.fill(cowTexture.getTextureData(),0xffffffff);cowTexture.updateDynamicTexture();
            textures.loadTexture(new ResourceLocation("textures/entity/cow/cow.png"),cowTexture);
            var light=(DynamicTexture)get(mc.entityRenderer,"lightmapTexture");Arrays.fill(light.getTextureData(),0xffffffff);light.updateDynamicTexture();
            var global=new RenderGlobal(mc);mc.renderGlobal=global;
            GlStateManager.matrixMode(GL11.GL_PROJECTION);GlStateManager.loadIdentity();GL11.glOrtho(-4,4,-4,4,.1,100);
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);GlStateManager.loadIdentity();
            try {
                global.setWorldAndLoadRenderers(fixture.world);
                var owner=global.getArgentumTerrain();check(owner!=null,"real owner");
                var renderer=new CowRenderer(manager,owner);
                ((Map<Class<?>,Render<?>>)get(manager,"entityRenderMap")).put(EntityCow.class,renderer);
                for(int i=0;i<80;i++){global.setupTerrain(camera,.5,null,i,false);Thread.sleep(2);}
                set(global,RenderGlobal.class,"renderEntitiesStartupCounter",0);
                frame(global,camera,renderer,true);check(compiled(renderer)==0,"captured body does not compile/draw immediate display lists");
                frame(global,camera,renderer,false);check(compiled(renderer)>0,"disabled body uses real vanilla display lists");
                frame(global,camera,renderer,true);
                var arrowTexture=new DynamicTexture(32,32);Arrays.fill(arrowTexture.getTextureData(),0xffffffff);arrowTexture.updateDynamicTexture();
                textures.loadTexture(new ResourceLocation("textures/entity/arrow.png"),arrowTexture);
                try {
                    fixture.world.loadedEntityList.clear();
                    var arrowA=new net.minecraft.entity.projectile.EntityArrow(fixture.world);place(arrowA,3,4.8,4);
                    arrowA.prevRotationYaw=75;arrowA.rotationYaw=105;arrowA.arrowShake=3;
                    var arrowB=new net.minecraft.entity.projectile.EntityArrow(fixture.world);place(arrowB,6,4.8,4);
                    arrowB.prevRotationYaw=90;arrowB.rotationYaw=150;arrowB.prevRotationPitch=-20;arrowB.rotationPitch=20;
                    fixture.world.loadedEntityList.addAll(List.of(arrowA,arrowB));
                    var captured=arrowFrame(global,camera,owner,true);var vanilla=arrowFrame(global,camera,owner,false);
                    int different=0,total=0;for(int i=0;i<captured.length;i++){if(captured[i]!=vanilla[i])different++;if(captured[i]||vanilla[i])total++;}
                    check(different<=Math.max(4,total/20),"arrow capture/vanilla silhouette difference "+different+"/"+total);
                    arrowFrame(global,camera,owner,true);
                    check(owner.beginEntityBatch(true),"spawner scope uses real active backend");
                    var outer=new SpawnerLogic(fixture.world,owner,1);outer.nested=new SpawnerLogic(fixture.world,owner,2);
                    net.minecraft.client.renderer.tileentity.TileEntityMobSpawnerRenderer.renderMob(outer,0,0,0,.5f);
                    check(owner.getEntityInstancing().isBatchActive(),"nested success restores world batch");
                    outer.nested.fail=true;
                    try {net.minecraft.client.renderer.tileentity.TileEntityMobSpawnerRenderer.renderMob(outer,0,0,0,.5f);throw new AssertionError("spawner failure missing");}
                    catch(IllegalStateException expected){check(expected.getMessage().contains("deliberate spawner"),"expected spawner failure");}
                    check((int)get(owner.getEntityInstancing(),"displayEntityDepth")==0&&owner.getEntityInstancing().isBatchActive(),"nested failure restores world batch");
                    owner.discardEntityBatch();System.out.println("Direct spawner nesting and nested exception cleanup passed; arrow silhouette difference="+different+"/"+total);
                } finally {
                    owner.discardEntityBatch();arrowTexture.deleteGlTexture();
                    fixture.world.loadedEntityList.clear();fixture.world.loadedEntityList.addAll(List.of(a,b));
                }
                a.hurtTime=b.hurtTime=5;
                var hurt=frame(global,camera,renderer,true);check(hurt[0]>hurt[1]*1.1,"captured hurt overlay is visibly red");
                a.hurtTime=b.hurtTime=0;
                renderer.addUnknownLayer();
                var layered=frame(global,camera,renderer,true);
                check(renderer.unknownLayers==2&&layered[2]>0,"unknown layer drawn immediately twice");
                renderer.failNames=true;
                try {frame(global,camera,renderer,true);throw new AssertionError("name failure did not propagate");}
                catch(IllegalStateException expected){check(expected.getMessage().contains("deliberate deferred name"),"expected name failure");}
                var tags=get(owner.getEntityInstancing(),"nameTags");
                check((int)get(tags,"count")==0,"failed deferred names clear count");
                for(String field:new String[]{"entities","renderers"})for(Object value:(Object[])get(tags,field))check(value==null,"failed names release "+field);
                check(get(owner.getEntityInstancing(),"activeCapture")==null&&!owner.getModelInstancer().isBatchActive(),"failure discards capture/batch");
                renderer.failNames=false;frame(global,camera,renderer,true);
                var programs=(Map<?,?>)get(owner.getModelInstancer(),"programs");
                int[] ids=programs.values().stream().mapToInt(p->((org.embeddedt.embeddium.impl.gl.GlObject)p).handle()).toArray();
                global.loadRenderers();
                for(int id:ids)check(!GL20.glIsProgram(id),"populated generation shader deletion");
                check(owner.getRenderSectionManager()==null,"old terrain manager retired");
                owner=global.getArgentumTerrain();renderer.owner=owner;
                for(int i=0;i<60;i++){global.setupTerrain(camera,.5,null,100+i,false);Thread.sleep(2);}
                set(global,RenderGlobal.class,"renderEntitiesStartupCounter",0);
                frame(global,camera,renderer,true);
                programs=(Map<?,?>)get(owner.getModelInstancer(),"programs");
                owner=ShadowEntityChecks.run(fixture,mc,global,camera,owner,manager,textures,renderer);
                owner=NameTagCaptureChecks.run(mc,global,camera,owner,textures,renderer);
                TextBatcherChecks.run(mc,textures,owner);
                FontRendererChecks.run(mc,owner);
                owner=NamedEntityChecks.run(fixture,mc,global,camera,owner,manager,textures,renderer);
                ItemEntityChecks.run(fixture,mc,global,camera,owner,manager,textures);
                owner=TileEntityChecks.run(fixture,mc,global,camera,textures,renderer);
                owner=PreparationChecks.run(fixture,mc,global,camera,textures,renderer);
                programs=(Map<?,?>)get(owner.getModelInstancer(),"programs");
                ids=programs.values().stream().mapToInt(p->((org.embeddedt.embeddium.impl.gl.GlObject)p).handle()).toArray();
                var shadowPrograms=(Map<?,?>)get(owner.getEntityShadowBatch(),"programs");
                int[] shadowIds=shadowPrograms.values().stream().mapToInt(p->((org.embeddedt.embeddium.impl.gl.GlObject)p).handle()).toArray();
                global.stopArgentumTerrain();
                for(int id:ids)check(!GL20.glIsProgram(id),"real-draw shader deletion");
                for(int id:shadowIds)check(!GL20.glIsProgram(id),"shadow shader deletion at shutdown");
                check(get(owner.getEntityInstancing(),"activeCapture")==null,"retired capture references");
                check(NativeBuffer.getTotalAllocated()==baseline,"native output balance after real draw");
            } finally {
                global.stopArgentumTerrain();cowTexture.deleteGlTexture();light.deleteGlTexture();fixture.atlas.deleteGlTexture();
            }
        } finally {
            set(null,Config.class,"entityCulling",oldCulling);set(null,Config.class,"entityInstancing",oldInstancing);set(null,Minecraft.class,"theMinecraft",previous);
        }
    }
}
