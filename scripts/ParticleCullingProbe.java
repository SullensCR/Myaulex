package myau.argentum.render.terrain.compile.pipeline;

import myau.argentum.render.particle.ParticleCulling;
import myau.argentum.render.particle.ParticleCullingOptions;
import myau.argentum.render.terrain.ArgentumWorldRenderer;
import myau.platform.GlfwProbeContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.EffectRenderer;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.resources.DefaultResourcePack;
import net.minecraft.client.resources.SimpleReloadableResourceManager;
import net.minecraft.client.resources.data.IMetadataSerializer;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;

import java.util.Map;

/**
 * Hidden-context qualification of particle culling through the production EffectRenderer: per-tick visibility flags,
 * per-frame frustum gating, option and owner lifetime, and untouched GL state. Never starts Minecraft.
 */
public final class ParticleCullingProbe {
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

    /** Counts renders instead of drawing; ticks without touching the world. */
    static final class ProbeParticle extends EntityFX {
        int draws;
        ProbeParticle(World world,double x,double y,double z){super(world,x,y,z);}
        protected void entityInit(){}
        @Override public void onUpdate(){this.prevPosX=this.posX;this.prevPosY=this.posY;this.prevPosZ=this.posZ;}
        @Override public int getFXLayer(){return 3;}
        @Override public void renderParticle(WorldRenderer renderer,Entity camera,float ticks,float x,float y,float z,float a,float b){++this.draws;}
    }

    public static void main(String[] args)throws Exception {
        Bootstrap.register();
        try(var gl=new GlfwProbeContext(128,128)){run();}
        System.out.println("Particle culling checks passed");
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
            mc.entityRenderer=new EntityRenderer(mc,resources);
            var renderManager=new net.minecraft.client.renderer.entity.RenderManager(textures,null);
            set(mc,Minecraft.class,"renderManager",renderManager);

            var camera=new EntityArmorStand(fixture.world);
            place(camera,4.5,6,8);
            set(mc,Minecraft.class,"renderViewEntity",camera);mc.theWorld=fixture.world;
            fixture.world.loadedEntityList.add(camera);
            fixture.world.sodium$getTracker().setRequiredNeighborRadius(0);
            fixture.world.sodium$getTracker().onChunkStatusAdded(0,0,org.embeddedt.embeddium.impl.render.chunk.map.ChunkStatus.FLAG_ALL);
            var global=new RenderGlobal(mc);mc.renderGlobal=global;

            var effects=new EffectRenderer(fixture.world,textures);mc.effectRenderer=effects;
            var front=new ProbeParticle(fixture.world,4.5,6,5.5);
            var behind=new ProbeParticle(fixture.world,4.5,6,20);
            effects.addEffect(front);effects.addEffect(behind);

            GL11.glDisable(GL11.GL_FOG);GL11.glDisable(GL11.GL_LIGHTING);GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glMatrixMode(GL11.GL_PROJECTION);GL11.glLoadIdentity();GL11.glOrtho(-2,2,-2,2,.1,100);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);GL11.glLoadIdentity();

            try {
                var options=myau.config.Config.particleCulling();
                set(null,myau.config.Config.class,"particleCulling",new ParticleCullingOptions(true));
                try {
                    global.setWorldAndLoadRenderers(fixture.world);
                    var owner=global.getArgentumTerrain();
                    check(owner!=null,"owner activation");
                    int frame=0;
                    for(int i=0;i<80;i++){global.setupTerrain(camera,.5,null,frame++,false);Thread.sleep(2);}
                    check(owner.getVisibleChunkCount()>0,"visible terrain section");

                    var viewport=owner.getLastViewport();
                    var explosion=new net.minecraft.client.particle.EntityLargeExplodeFX.Factory()
                        .getEntityFX(2,fixture.world,7.2,6,5.5,0,0,0);
                    double explosionHalf=2.0*(Float)get(explosion,"field_70582_as");
                    check(!owner.isParticleInFrustum(explosion,.5f),"generic explosion bound is outside the frustum");
                    check(ParticleCulling.inFrustum(viewport.getFrustum(),viewport.getTransform(),7.2,6,5.5,explosionHalf),
                        "actual explosion quad straddles the frustum edge");
                    explosion.argentum$setVisible(false);
                    check(ParticleCulling.shouldRender(owner,explosion,.5f),"visible explosion is exempt from ordinary bounds");

                    var source=new EntityArmorStand(fixture.world);place(source,9.5,6,5.5);
                    var target=new EntityArmorStand(fixture.world);place(target,4.5,6,5.5);
                    var pickup=new net.minecraft.client.particle.EntityPickupFX(fixture.world,source,target,0);
                    set(pickup,net.minecraft.client.particle.EntityPickupFX.class,"age",2);
                    for(double targetX:new double[]{4.5,3.5}){
                        place(target,targetX,6,5.5);
                        double progress=2.5/3.0;progress*=progress;
                        double drawnX=source.posX+(target.posX-source.posX)*progress;
                        check(!owner.isParticleInFrustum(pickup,.5f),"pickup particle position is outside the frustum");
                        check(ParticleCulling.inFrustum(viewport.getFrustum(),viewport.getTransform(),drawnX,6,5.5,.1),
                            "pickup entity moves into view along its independent target path");
                        pickup.argentum$setVisible(false);
                        check(ParticleCulling.shouldRender(owner,pickup,.5f),"moving pickup is exempt from ordinary bounds");
                    }

                    var hiddenSection=new ProbeParticle(fixture.world,4.5,6,-40);
                    check(owner.isParticleInFrustum(hiddenSection,.5f),"ordinary particle is inside the frustum");
                    check(!owner.isParticleVisible(hiddenSection),"ordinary particle is in an unrendered section");
                    check(!ParticleCulling.shouldRender(owner,hiddenSection,.5f),"current-frame section culling is retained");
                    System.out.println("special-particle frustum edges, moving pickup and ordinary section culling passed");

                    // The owner resolves through the render global, and the frustum excludes what is behind the camera.
                    check(ParticleCulling.owner()==owner,"owner resolves through the render global");
                    check(owner.isParticleInFrustum(front,.5f),"on-screen particle is in the frustum");
                    check(!owner.isParticleInFrustum(behind,.5f),"particle behind the camera is culled");
                    check(owner.isParticleVisible(front),"tick visibility accepts an on-screen particle");
                    check(!owner.isParticleVisible(behind),"tick visibility rejects a particle behind the camera");
                    check(front.argentum$isVisible()&&behind.argentum$isVisible(),"flags start visible");

                    // Tick metadata remains available; render decisions recompute current visibility.
                    String state=TerrainDrawProbe.state();
                    effects.updateEffects();
                    check(TerrainDrawProbe.state().equals(state),"updateEffects keeps caller GL state");
                    check(front.argentum$isVisible(),"on-screen particle stays visible after a tick");
                    check(!behind.argentum$isVisible(),"hidden particle is flagged after a tick");

                    // Lit particles render through the production gate without touching GL state.
                    front.draws=0;behind.draws=0;
                    effects.renderLitParticles(camera,.5f);
                    check(TerrainDrawProbe.state().equals(state),"renderLitParticles keeps caller GL state");
                    check(front.draws==1,"visible particle rendered once");
                    check(behind.draws==0,"hidden particle not rendered");

                    // A stale visible flag is still gated by the per-frame frustum test.
                    front.draws=0;behind.draws=0;
                    place(behind,4.5,6,20);
                    effects.renderLitParticles(camera,.5f);
                    check(behind.draws==0,"frame test hides a moved particle without waiting for a tick");

                    // A stale hidden tick flag must not delay current-frame visibility.
                    place(behind,4.5,6,5.5);
                    behind.draws=0;
                    check(!behind.argentum$isVisible(),"tick flag remains stale");
                    effects.renderLitParticles(camera,.5f);
                    check(behind.draws==1,"moved particle renders again");

                    // The tick pre-filter covers the whole tick segment, so interpolation cannot expose a hidden move.
                    place(behind,4.5,6,20);
                    behind.prevPosZ=5.5;
                    check(owner.isParticleVisible(behind),"segment from the previous position stays conservative");

                    // Disabled option: no culling and no hidden particles.
                    set(null,myau.config.Config.class,"particleCulling",new ParticleCullingOptions(false));
                    place(behind,4.5,6,20);
                    check(owner.isParticleInFrustum(behind,.5f),"disabled culling accepts every particle");
                    check(owner.isParticleVisible(behind),"disabled culling keeps tick visibility");
                    behind.argentum$setVisible(false);
                    front.draws=0;behind.draws=0;
                    effects.renderLitParticles(camera,.5f);
                    check(front.draws==1&&behind.draws==1,"disabled culling renders everything");
                    set(null,myau.config.Config.class,"particleCulling",new ParticleCullingOptions(true));

                    // Owner retirement: the gate falls back to drawing everything.
                    place(behind,4.5,6,20);
                    global.stopArgentumTerrain();
                    check(ParticleCulling.owner()==null,"retired owner is not resolved");
                    behind.argentum$setVisible(false);
                    front.draws=0;behind.draws=0;
                    effects.renderLitParticles(camera,.5f);
                    check(front.draws==1&&behind.draws==1,"retired owner draws everything");
                    check(GL11.glGetError()==0,"no GL error from the particle path");
                    System.out.println("particle culling probe: front="+front.draws+" behind="+behind.draws);
                } finally {
                    set(null,myau.config.Config.class,"particleCulling",options);
                }
            } finally {
                global.stopArgentumTerrain();
                ((net.minecraft.client.renderer.texture.DynamicTexture)get(mc.entityRenderer,"lightmapTexture")).deleteGlTexture();
                fixture.atlas.deleteGlTexture();
            }
        }
    }

    /** Position without a stale previous tick. */
    static void place(Entity entity,double x,double y,double z){
        entity.setPosition(x,y,z);
        entity.prevPosX=entity.lastTickPosX=x;entity.prevPosY=entity.lastTickPosY=y;entity.prevPosZ=entity.lastTickPosZ=z;
    }
}
