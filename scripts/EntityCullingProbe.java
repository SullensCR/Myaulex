package myau.argentum.render.terrain.compile.pipeline;

import myau.argentum.render.entity.EntityCullingOptions;
import myau.argentum.render.entity.EntityOcclusionCuller;
import myau.argentum.render.terrain.ArgentumWorldRenderer;
import myau.platform.GlfwProbeContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.resources.DefaultResourcePack;
import net.minecraft.client.resources.SimpleReloadableResourceManager;
import net.minecraft.client.resources.data.IMetadataSerializer;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.ResourceLocation;
import org.embeddedt.embeddium.impl.render.chunk.map.ChunkStatus;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Hidden-context qualification of the production entity occlusion path: real deferred queries, conservative
 * staleness, section visibility, option/capability gating, query lifetime and caller GL state. Never starts Minecraft.
 */
public final class EntityCullingProbe {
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
    static void freezeState(String why){
        check(GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),"depth mask "+why);
        var color=org.lwjgl.BufferUtils.createByteBuffer(4);GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK,color);
        check(color.get(0)!=0&&color.get(1)!=0&&color.get(2)!=0&&color.get(3)!=0,"color mask "+why);
        check(GL11.glIsEnabled(GL11.GL_ALPHA_TEST),"alpha test "+why);
        check(GL11.glIsEnabled(GL11.GL_CULL_FACE),"cull face "+why);
        check(GL11.glIsEnabled(GL11.GL_TEXTURE_2D),"texture 2d "+why);
        check(GL11.glGetError()==0,"GL error "+why);
    }

    static String arrays(){
        var s=new StringBuilder();
        for(int key:new int[]{GL11.GL_VERTEX_ARRAY_SIZE,GL11.GL_VERTEX_ARRAY_TYPE,GL11.GL_VERTEX_ARRAY_STRIDE,
                org.lwjgl.opengl.GL15.GL_VERTEX_ARRAY_BUFFER_BINDING,GL11.GL_COLOR_ARRAY_SIZE,GL11.GL_COLOR_ARRAY_TYPE,
                GL11.GL_COLOR_ARRAY_STRIDE,org.lwjgl.opengl.GL15.GL_COLOR_ARRAY_BUFFER_BINDING,
                GL11.GL_NORMAL_ARRAY_TYPE,GL11.GL_NORMAL_ARRAY_STRIDE,org.lwjgl.opengl.GL15.GL_NORMAL_ARRAY_BUFFER_BINDING,
                GL11.GL_INDEX_ARRAY_TYPE,GL11.GL_INDEX_ARRAY_STRIDE,org.lwjgl.opengl.GL15.GL_INDEX_ARRAY_BUFFER_BINDING,
                GL11.GL_EDGE_FLAG_ARRAY_STRIDE,org.lwjgl.opengl.GL15.GL_EDGE_FLAG_ARRAY_BUFFER_BINDING})
            s.append(GL11.glGetInteger(key)).append(':');
        for(int key:new int[]{GL11.GL_VERTEX_ARRAY_POINTER,GL11.GL_COLOR_ARRAY_POINTER,GL11.GL_NORMAL_ARRAY_POINTER,
                GL11.GL_INDEX_ARRAY_POINTER,GL11.GL_EDGE_FLAG_ARRAY_POINTER})
            s.append(GL11.glGetPointer(key)).append(':');
        for(int key:new int[]{GL11.GL_VERTEX_ARRAY,GL11.GL_COLOR_ARRAY,GL11.GL_NORMAL_ARRAY,GL11.GL_INDEX_ARRAY,GL11.GL_EDGE_FLAG_ARRAY})
            s.append(GL11.glIsEnabled(key)).append(':');
        int active=GL11.glGetInteger(org.lwjgl.opengl.GL13.GL_CLIENT_ACTIVE_TEXTURE);
        s.append(active).append(':');
        for(int unit=0;unit<GL11.glGetInteger(org.lwjgl.opengl.GL13.GL_MAX_TEXTURE_UNITS);unit++){
            org.lwjgl.opengl.GL13.glClientActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0+unit);
            for(int key:new int[]{GL11.GL_TEXTURE_COORD_ARRAY_SIZE,GL11.GL_TEXTURE_COORD_ARRAY_TYPE,
                    GL11.GL_TEXTURE_COORD_ARRAY_STRIDE,org.lwjgl.opengl.GL15.GL_TEXTURE_COORD_ARRAY_BUFFER_BINDING})
                s.append(GL11.glGetInteger(key)).append(':');
            s.append(GL11.glGetPointer(GL11.GL_TEXTURE_COORD_ARRAY_POINTER)).append(':')
                .append(GL11.glIsEnabled(GL11.GL_TEXTURE_COORD_ARRAY)).append(':');
        }
        org.lwjgl.opengl.GL13.glClientActiveTexture(active);
        return s.toString();
    }

    static void descriptorChecks(ArgentumWorldRenderer owner,List<net.minecraft.entity.Entity> entities,EntityArmorStand camera){
        int oldVao=GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING),oldBuffer=GL11.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING);
        int vao=GL30.glGenVertexArrays(),buffer=GL15C.glGenBuffers();
        var data=org.lwjgl.BufferUtils.createFloatBuffer(256);
        GL30.glBindVertexArray(0);GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT);
        try{
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER,0);
            GL11.glVertexPointer(2,GL11.GL_FLOAT,8,data);
            GL11.glColorPointer(4,GL11.GL_FLOAT,16,data);GL11.glEnableClientState(GL11.GL_COLOR_ARRAY);
            GL11.glNormalPointer(GL11.GL_FLOAT,12,data);GL11.glEnableClientState(GL11.GL_NORMAL_ARRAY);
            for(int unit=0;unit<2;unit++){
                org.lwjgl.opengl.GL13.glClientActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0+unit);
                GL11.glTexCoordPointer(2,GL11.GL_FLOAT,8,data);
                if(unit==0)GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
                else GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
            }
            for(int caller:new int[]{0,vao}) for(boolean enabled:new boolean[]{false,true}){
                GL30.glBindVertexArray(0);String defaultBefore=arrays();
                GL30.glBindVertexArray(caller);
                if(caller!=0){
                    GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER,buffer);
                    GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER,1024L,GL15C.GL_STATIC_DRAW);
                    GL11.glVertexPointer(3,GL11.GL_FLOAT,16,4L);
                }
                if(enabled)GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);else GL11.glDisableClientState(GL11.GL_VERTEX_ARRAY);
                String before=arrays();int binding=GL11.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING);
                owner.clearEntityCulling();
                owner.prepareEntityCulling(entities,camera,.5f,4.5,6,8);
                check(GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING)==caller,"descriptor caller VAO");
                check(GL11.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING)==binding,"descriptor caller buffer");
                check(before.equals(arrays()),"complete caller client-array descriptors");
                GL30.glBindVertexArray(0);
                if(caller!=0)check(defaultBefore.equals(arrays()),"nonzero caller must not alter default VAO descriptors");
                check(GL11.glGetError()==0,"descriptor check GL error");
            }
        }finally{
            owner.clearEntityCulling();GL30.glBindVertexArray(0);GL11.glPopClientAttrib();
            GL30.glDeleteVertexArrays(vao);GL15C.glDeleteBuffers(buffer);
            GL30.glBindVertexArray(oldVao);GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER,oldBuffer);
        }
        System.out.println("complete client-array descriptors preserved for default/nonzero VAOs and enabled/disabled arrays");
    }

    public static void main(String[] args)throws Exception {
        Bootstrap.register();
        try(var gl=new GlfwProbeContext(128,128)){run();}
        System.out.println("Entity occlusion culling checks passed");
    }

    static void run()throws Exception {
        var sprite=CpuMeshingTest.sprite(255);
        try(var fixture=new CpuMeshingTest.Fixture(Blocks.stone,sprite,CpuMeshingTest.model(sprite,false,false,0,16),false)) {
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
            mc.entityRenderer=new EntityRenderer(mc,resources);

            var camera=new EntityArmorStand(fixture.world);
            place(camera,4.5,6,8);
            set(mc,Minecraft.class,"renderViewEntity",camera);mc.theWorld=fixture.world;
            var draws=new ArrayList<EntityArmorStand>();
            @SuppressWarnings("unchecked") var entityRenderers=(Map<Class<?>,Render<?>>)get(renderManager,"entityRenderMap");
            entityRenderers.put(EntityArmorStand.class,new Render<EntityArmorStand>(renderManager){
                public void doRender(EntityArmorStand e,double x,double y,double z,float yaw,float ticks){draws.add(e);}
                protected ResourceLocation getEntityTexture(EntityArmorStand e){return null;}
            });
            var occluded=new EntityArmorStand(fixture.world);place(occluded,4.5,5,5.5);
            var distant=new EntityArmorStand(fixture.world);place(distant,1000,4,4);
            fixture.world.loadedEntityList.addAll(List.of(camera,occluded,distant));
            fixture.world.sodium$getTracker().setRequiredNeighborRadius(0);
            fixture.world.sodium$getTracker().onChunkStatusAdded(0,0,ChunkStatus.FLAG_ALL);
            var global=new RenderGlobal(mc);mc.renderGlobal=global;

            GL11.glDisable(GL11.GL_FOG);GL11.glDisable(GL11.GL_LIGHTING);GL11.glEnable(GL11.GL_DEPTH_TEST);
            GlStateManager.enableDepth();GlStateManager.enableAlpha();GlStateManager.enableCull();GlStateManager.depthMask(true);
            GlStateManager.enableTexture2D();GL11.glColorMask(true,true,true,true);
            GL11.glMatrixMode(GL11.GL_PROJECTION);GL11.glLoadIdentity();GL11.glOrtho(-2,2,-2,2,.1,100);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);GL11.glLoadIdentity();

            int sentinelProgram=TerrainDrawProbe.program();
            int sentinelVao=GL30.glGenVertexArrays();
            int sentinelBuffer=GL15C.glGenBuffers();
            GL20.glUseProgram(sentinelProgram);GL30.glBindVertexArray(sentinelVao);
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER,sentinelBuffer);
            try {
                var options=myau.config.Config.entityCulling();
                set(null,myau.config.Config.class,"entityCulling",new EntityCullingOptions(true,0));
                try {
                    global.setWorldAndLoadRenderers(fixture.world);
                    var owner=(ArgentumWorldRenderer)get(global,"argentumTerrain");
                    check(owner!=null,"owner activation");
                    int frame=0;
                    for(int i=0;i<80;i++){global.setupTerrain(camera,.5,null,frame++,false);Thread.sleep(2);}
                    check(owner.getVisibleChunkCount()>0,"visible terrain section");
                    set(global,RenderGlobal.class,"renderEntitiesStartupCounter",0);
                    var frustum=new net.minecraft.client.renderer.culling.ICamera(){
                        public void setPosition(double x,double y,double z){}
                        public boolean isBoundingBoxInFrustum(net.minecraft.util.AxisAlignedBB box){return true;}
                    };

                    // Caller state must survive a query pass in both directions.
                    draws.clear();occluder(false);
                    descriptorChecks(owner,fixture.world.loadedEntityList,camera);
                    String before=TerrainDrawProbe.state();
                    owner.prepareEntityCulling(fixture.world.loadedEntityList,camera,.5f,4.5,6,8);
                    check(TerrainDrawProbe.state().equals(before),"query pass caller state");
                    freezeState("after query pass");
                    check(queryCount(owner)==1,"query issued for the visible box");
                    GlStateManager.disableAlpha();GlStateManager.disableCull();GlStateManager.depthMask(false);
                    GlStateManager.colorMask(false,true,false,true);GL11.glDisable(GL11.GL_TEXTURE_2D);
                    owner.prepareEntityCulling(fixture.world.loadedEntityList,camera,.5f,4.5,6,8);
                    check(!GL11.glIsEnabled(GL11.GL_ALPHA_TEST),"restores disabled alpha test");
                    check(!GL11.glIsEnabled(GL11.GL_CULL_FACE),"restores disabled culling");
                    check(!GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),"restores disabled depth mask");
                    check(!GL11.glIsEnabled(GL11.GL_TEXTURE_2D),"restores disabled texturing");
                    var masked=org.lwjgl.BufferUtils.createByteBuffer(4);GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK,masked);
                    check(masked.get(0)==0&&masked.get(1)!=0&&masked.get(2)==0&&masked.get(3)!=0,"restores caller color mask");
                    check(GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING)==sentinelVao,"restores caller VAO");
                    check(GL11.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING)==sentinelBuffer,"restores caller array buffer");
                    check(GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)==sentinelProgram,"restores caller program");
                    GlStateManager.enableAlpha();GlStateManager.enableCull();GlStateManager.depthMask(true);
                    GlStateManager.colorMask(true,true,true,true);GlStateManager.enableTexture2D();

                    // A deferred result is only available on the next frame: frame 1 issues against a clear depth buffer,
                    // frame 2 consumes that passing result and issues against the occluder, frame 3 hides the entity.
                    draws.clear();occluder(false);global.renderEntities(camera,frustum,.5f);
                    check(draws.contains(occluded),"entity drawn before occlusion");
                    check(owner.isEntityVisible(occluded),"visible before an occluded result exists");
                    draws.clear();occluder(true);global.renderEntities(camera,frustum,.5f);
                    check(draws.contains(occluded),"passing result does not hide the entity");
                    draws.clear();occluder(true);global.renderEntities(camera,frustum,.5f);
                    check(!draws.contains(occluded),"occluded entity skipped");
                    check(!owner.isEntityVisible(occluded),"occluded entity reported hidden");
                    check(owner.isEntityVisible(camera),"camera entity never culled");
                    check(!owner.isEntityVisible(distant),"unrendered section is not visible");
                    System.out.println("occluded entity skipped after the deferred query result");

                    // A stale result must not hide a box it no longer contains.
                    place(occluded,5.5,5,5.5);
                    occluder(true);global.renderEntities(camera,frustum,.5f);
                    check(owner.isEntityVisible(occluded),"moved box escapes the stale result");
                    place(occluded,4.5,5,5.5);

                    // Disabled option: no queries, nothing hidden.
                    set(null,myau.config.Config.class,"entityCulling",new EntityCullingOptions(false,0));
                    occluder(true);global.renderEntities(camera,frustum,.5f);
                    occluder(true);global.renderEntities(camera,frustum,.5f);
                    check(owner.isEntityVisible(occluded),"disabled culling hides nothing");
                    check(queryCount(owner)==0,"disabled culling releases queries");
                    set(null,myau.config.Config.class,"entityCulling",new EntityCullingOptions(true,0));

                    // Query lifetime: clear() and owner retirement delete native queries.
                    occluder(true);global.renderEntities(camera,frustum,.5f);
                    occluder(true);global.renderEntities(camera,frustum,.5f);
                    check(!owner.isEntityVisible(occluded),"re-enabled culling hides again");
                    int[] ids=queryIds(owner);
                    check(ids.length==1,"one live query");
                    global.stopArgentumTerrain();
                    check(!GL15C.glIsQuery(ids[0]),"retirement deletes queries");
                    check(GL11.glGetError()==0,"retirement GL error");

                    // Stale sweep: a query for an entity that stops being prepared is eventually deleted.
                    global.loadRenderers();
                    var reloaded=(ArgentumWorldRenderer)get(global,"argentumTerrain");
                    check(reloaded!=null&&reloaded!=owner,"recreated owner");
                    for(int i=0;i<40;i++){global.setupTerrain(camera,.5,null,frame++,false);Thread.sleep(2);}
                    occluder(false);reloaded.prepareEntityCulling(fixture.world.loadedEntityList,camera,.5f,4.5,6,8);
                    int[] stale=queryIds(reloaded);
                    check(stale.length==1,"stale sweep starts from a live query");
                    for(int i=0;i<250;i++)reloaded.prepareEntityCulling(List.of(),camera,.5f,4.5,6,8);
                    check(queryCount(reloaded)==0,"stale queries removed");
                    check(!GL15C.glIsQuery(stale[0]),"stale query deleted");
                    check(GL11.glGetError()==0,"stale sweep GL error");

                    // Aggregate stats for the report.
                    System.out.println("entity culling probe: query ids="+ids.length+", stale ids="+stale.length);
                } finally {
                    set(null,myau.config.Config.class,"entityCulling",options);
                }
            } finally {
                global.stopArgentumTerrain();
                GL20.glUseProgram(0);GL20.glDeleteProgram(sentinelProgram);
                GL30.glBindVertexArray(0);GL30.glDeleteVertexArrays(sentinelVao);
                GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER,0);GL15C.glDeleteBuffers(sentinelBuffer);
                ((net.minecraft.client.renderer.texture.DynamicTexture)get(mc.entityRenderer,"lightmapTexture")).deleteGlTexture();
                fixture.atlas.deleteGlTexture();
            }
        }
    }

    /** Position without a stale previous tick, so the culler's motion margin stays the intended 0.1. */
    static void place(net.minecraft.entity.Entity entity,double x,double y,double z){
        entity.setPosition(x,y,z);
        entity.prevPosX=entity.lastTickPosX=x;entity.prevPosY=entity.lastTickPosY=y;entity.prevPosZ=entity.lastTickPosZ=z;
    }

    /** Full-frame depth occluder in front of every prepared query box. The flush marks the previous frame boundary. */
    static void occluder(boolean enabled){
        GL11.glFinish();
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT);
        if(!enabled)return;
        int program=GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);GL20.glUseProgram(0);
        GL11.glColorMask(true,true,true,true);GL11.glEnable(GL11.GL_DEPTH_TEST);GL11.glDepthMask(true);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex3f(-2,-2,-1);GL11.glVertex3f(2,-2,-1);GL11.glVertex3f(2,2,-1);GL11.glVertex3f(-2,2,-1);
        GL11.glEnd();
        GL20.glUseProgram(program);
    }

    static Map<?,?> queries(ArgentumWorldRenderer owner)throws Exception {
        var culler=(EntityOcclusionCuller)get(owner,"entityCulling");
        return (Map<?,?>)get(culler,"queries");
    }
    static int queryCount(ArgentumWorldRenderer owner)throws Exception{return queries(owner).size();}
    static int[] queryIds(ArgentumWorldRenderer owner)throws Exception{
        var ids=new ArrayList<Integer>();
        for(var query:queries(owner).values())ids.add((Integer)get(query,"id"));
        return ids.stream().mapToInt(Integer::intValue).toArray();
    }
}
