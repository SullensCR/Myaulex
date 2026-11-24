package myau.argentum.render.terrain.compile.pipeline;

import java.util.*;
import myau.argentum.render.entity.NameTagBatch;
import myau.argentum.render.terrain.ArgentumWorldRenderer;
import myau.config.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.entity.passive.EntityCow;
import net.minecraft.util.ResourceLocation;
import org.embeddedt.embeddium.impl.gl.GlObject;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;
import static myau.argentum.render.terrain.compile.pipeline.TerrainOwnerProbe.*;

/** Real named cows and native label methods through RenderGlobal; generated font resources. */
final class NamedEntityChecks {
    private static final class TaggedCow extends EntityCow {
        TaggedCow(net.minecraft.world.World world){super(world);}
        @Override public boolean getAlwaysRenderNameTagForRender(){return getAlwaysRenderNameTag();}
    }
    private static final class Player extends net.minecraft.client.entity.EntityPlayerSP {
        private Player(){super(null,null,null,null);}
        @Override public boolean isSpectator(){return false;}
    }
    private static final ResourceLocation FONT=new ResourceLocation("argentum:textures/font/names_probe.png");
    private static final RuntimeException FAILURE=new IllegalStateException("deliberate production name font failure");
    private static final class Font extends FontRenderer {
        final RenderGlobal global;
        int calls,captured,maxDepth,maxTags,failAt,flipAt;
        Font(GameSettings settings,TextureManager textures,RenderGlobal global) {super(settings,FONT,textures,false);this.global=global;}
        void reset(){calls=captured=maxDepth=maxTags=0;}
        @Override public int drawString(String text,float x,float y,int color,boolean shadow) {
            calls++;var owner=global.getArgentumTerrain();NameTagBatch names=NameTagBatch.capturing();
            check(!owner.getModelInstancer().isBatchActive(),"real label text runs after model flush or without model batching");
            try {if(names!=null){captured++;maxDepth=Math.max(maxDepth,(int)get(names,"depth"));}}
            catch(Exception failure){throw new AssertionError(failure);}
            int result=super.drawString(text,x,y,color,shadow);
            try {maxTags=Math.max(maxTags,(int)get(get(owner.getNameTagBatch(),"instancing"),"tagCount"));}
            catch(Exception failure){throw new AssertionError(failure);}
            if(calls==flipAt)try{set(null,Config.class,"fontBatching",false);}catch(Exception failure){throw new AssertionError(failure);}
            if(calls==failAt)throw FAILURE;
            return result;
        }
    }
    private static byte[] pixels() {
        var data=BufferUtils.createByteBuffer(128*128*4);GL11.glReadPixels(0,0,128,128,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,data);
        byte[] result=new byte[data.remaining()];data.get(result);return result;
    }
    private static void empty(ArgentumWorldRenderer owner)throws Exception {
        NameTagBatch names=owner.getNameTagBatch();
        check(NameTagBatch.active()==null&&NameTagBatch.capturing()==null&&(int)get(names,"depth")==0&&get(names,"camera")==null,"production name scope/camera released");
        check((int)get(names,"passCount")==0&&(int)get(get(names,"instancing"),"tagCount")==0,"production name queues released");
        check(get(owner.getEntityInstancing(),"activeCapture")==null&&!owner.getModelInstancer().isBatchActive(),"production model/name ownership released");
    }
    private static byte[] frame(RenderGlobal global,EntityArmorStand camera,Font font,boolean names,boolean models,boolean rotated)throws Exception {
        set(null,Config.class,"fontBatching",names);set(null,Config.class,"entityInstancing",models);
        font.reset();LivingEntityProbe.prepareFrame();
        if(rotated){GlStateManager.rotate(11,1,0,0);GlStateManager.rotate(-17,0,1,0);}
        int depth=GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH);
        global.renderEntities(camera,LivingEntityProbe.FRUSTUM,.5f);
        check(GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH)==depth,"production labels balance driver matrices");
        empty(global.getArgentumTerrain());LivingEntityProbe.cacheChecks();
        check(font.calls>0,"native cow renderers actually drew labels: rendered="+get(global,"countEntitiesRendered")+" gui="+Minecraft.isGuiEnabled()+" font="+Minecraft.getMinecraft().getRenderManager().getFontRenderer());
        if(names)check(font.captured==font.calls&&font.maxTags>0,"real label scopes feed instanced font tags");
        else check(font.captured==0&&font.maxTags==0,"font toggle disables production name capture");
        return pixels();
    }
    private static void compare(byte[] expected,byte[] actual,int fromY,String label) {
        int delta=0,visible=0;
        for(int p=fromY*128*4;p<expected.length;p++)delta=Math.max(delta,Math.abs((expected[p]&255)-(actual[p]&255)));
        for(int p=fromY*128*4;p<expected.length;p+=4)if((expected[p]|expected[p+1]|expected[p+2])!=0)visible++;
        check(delta<=1&&visible>5,label+" maxRGBA="+delta+" visible="+visible);
        System.out.println("production names "+label+" maxRGBA="+delta+" visible="+visible);
    }
    private static void foreground(byte[] data) {
        int red=0,green=0,background=0;
        for(int p=81*128*4;p<data.length;p+=4) {
            int r=data[p]&255,g=data[p+1]&255,b=data[p+2]&255,a=data[p+3]&255;
            if(r>200&&g<20&&b<20)red++;
            if(g>200&&r<20&&b<20)green++;
            if(r<5&&g<5&&b<5&&a>0&&a<250)background++;
        }
        check(red>2&&green>2&&background>0,"real labels have independent red/green glyphs and translucent backgrounds: "+red+"/"+green+"/"+background);
    }
    private static int[] resources(NameTagBatch names)throws Exception {
        Object backend=get(names,"instancing"),geometry=get(backend,"geometry");List<Integer> ids=new ArrayList<>();
        ids.add((int)get(backend,"quadTexture"));ids.add((int)get(backend,"tagTexture"));
        ids.add(((GlObject)get(geometry,"vertexBuffer")).handle());ids.add(((GlObject)get(geometry,"instanceBuffer")).handle());
        for(Object program:((Map<?,?>)get(backend,"programs")).values())ids.add(((GlObject)program).handle());
        return ids.stream().mapToInt(Integer::intValue).toArray();
    }
    private static void failure(RenderGlobal global,EntityArmorStand camera,Font font,EntityCow a,boolean sneak)throws Exception {
        a.setSneaking(sneak);set(null,Config.class,"fontBatching",true);set(null,Config.class,"entityInstancing",true);
        font.reset();font.failAt=1;LivingEntityProbe.prepareFrame();int depth=GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH);
        try {global.renderEntities(camera,LivingEntityProbe.FRUSTUM,.5f);throw new AssertionError("production name failure not raised");}
        catch(RuntimeException failure){check(failure==FAILURE,"original deferred font exception preserved");}
        finally{font.failAt=0;}
        check(GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH)==depth,"failed native label matrix restored sneak="+sneak);
        check(GlStateManager.isLightingEnabled()&&!GlStateManager.isBlendEnabled()&&GlStateManager.getDepthMask()&&GlStateManager.isTextureEnabled(GL13.GL_TEXTURE0),"failed native label restores normal final state");
        check(!GlStateManager.isTextureEnabled(GL13.GL_TEXTURE1),"failed entity pass retires lightmap state");
        empty(global.getArgentumTerrain());check(GL11.glGetError()==0,"failed label GL state clean");a.setSneaking(false);
    }
    @SuppressWarnings("unchecked") static ArgentumWorldRenderer run(CpuMeshingTest.Fixture fixture,Minecraft mc,RenderGlobal global,EntityArmorStand camera,
            ArgentumWorldRenderer owner,RenderManager manager,TextureManager textures,LivingEntityProbe.CowRenderer originalRenderer)throws Exception {
        Object oldResources=get(mc,"mcResourceManager");FontRenderer oldFont=mc.fontRendererObj;
        var oldPlayer=mc.thePlayer;mc.thePlayer=(Player)unsafe().allocateInstance(Player.class);
        boolean oldFonts=Config.fontBatching(),oldModels=Config.entityInstancing(),oldShadows=mc.gameSettings.entityShadows,oldGui=mc.gameSettings.hideGUI;
        float oldYaw=camera.rotationYaw,oldPreviousYaw=camera.prevRotationYaw;
        camera.rotationYaw=camera.prevRotationYaw=180;
        List<Entity> oldEntities=new ArrayList<>(fixture.world.loadedEntityList);
        var resources=new TextBatcherChecks.Resources();resources.png(FONT,128,128);
        set(mc,Minecraft.class,"mcResourceManager",resources);mc.gameSettings.entityShadows=false;
        DynamicTexture source=new DynamicTexture(128,128);Arrays.fill(source.getTextureData(),-1);source.updateDynamicTexture();textures.loadTexture(FONT,source);
        Font font=new Font(mc.gameSettings,textures,global);font.onResourceManagerReload(resources);mc.fontRendererObj=font;
        RenderCow renderer=new RenderCow(manager,new net.minecraft.client.model.ModelCow(),.7f);
        Map<Class<?>,Render<?>> renderers=(Map<Class<?>,Render<?>>)get(manager,"entityRenderMap");renderers.put(EntityCow.class,renderer);
        EntityCow a=new TaggedCow(fixture.world),b=new TaggedCow(fixture.world);
        LivingEntityProbe.place(a,3,4,4);LivingEntityProbe.place(b,6,4,4);
        a.setCustomNameTag("§#FF0000ABCD");b.setCustomNameTag("§#00FF00ABCD");a.setAlwaysRenderNameTag(true);b.setAlwaysRenderNameTag(true);
        fixture.world.loadedEntityList.clear();fixture.world.loadedEntityList.addAll(List.of(a,b));
        try {
            byte[] direct=frame(global,camera,font,false,true,false);
            byte[] batched=frame(global,camera,font,true,true,false);compare(direct,batched,0,"ordinary full frame");foreground(batched);
            check(font.calls==4&&font.maxDepth==2,"normal nested living/generic name scopes");
            compare(batched,frame(global,camera,font,true,true,false),0,"warm glyph/name cache");
            byte[] noModels=frame(global,camera,font,false,false,false);
            byte[] namesOnly=frame(global,camera,font,true,false,false);compare(noModels,namesOnly,0,"names without models or shadows");
            compare(batched,namesOnly,81,"name pixels independent of model toggle");
            compare(frame(global,camera,font,false,true,true),frame(global,camera,font,true,true,true),0,"rotated incoming camera");
            a.setSneaking(true);b.setSneaking(true);
            compare(frame(global,camera,font,false,true,false),frame(global,camera,font,true,true,false),0,"sneaking labels");
            check(font.calls==2&&font.maxDepth==1,"sneaking uses balanced direct living name scopes");a.setSneaking(false);b.setSneaking(false);

            set(null,Config.class,"fontBatching",true);set(null,Config.class,"entityInstancing",true);font.reset();font.flipAt=1;LivingEntityProbe.prepareFrame();
            try{global.renderEntities(camera,LivingEntityProbe.FRUSTUM,.5f);}finally{font.flipAt=0;}
            empty(global.getArgentumTerrain());compare(direct,pixels(),0,"font toggle during a captured label");

            failure(global,camera,font,a,false);compare(batched,frame(global,camera,font,true,true,false),0,"normal post-failure recovery");
            failure(global,camera,font,a,true);compare(batched,frame(global,camera,font,true,true,false),0,"sneaking post-failure recovery");

            mc.gameSettings.hideGUI=true;font.reset();LivingEntityProbe.prepareFrame();global.renderEntities(camera,LivingEntityProbe.FRUSTUM,.5f);
            check(font.calls==0,"GUI eligibility still suppresses labels");empty(global.getArgentumTerrain());mc.gameSettings.hideGUI=false;
            owner.discardEntityBatch();font.reset();LivingEntityProbe.prepareFrame();int depth=GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH);
            renderer.renderName(a,a.posX-camera.posX,a.posY-camera.posY,a.posZ-camera.posZ);
            check(font.calls==2&&font.captured==0&&GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH)==depth,"direct label outside owner batch keeps immediate fallback");

            frame(global,camera,font,true,true,false);int[] ids=resources(owner.getNameTagBatch());
            global.loadRenderers();for(int i=0;i<ids.length;i++)check(i<2?!GL11.glIsTexture(ids[i]):i<4?!GL15.glIsBuffer(ids[i]):!GL20.glIsProgram(ids[i]),"populated production name resource deleted "+i);
            empty(owner);owner=global.getArgentumTerrain();originalRenderer.owner=owner;
            for(int i=0;i<60;i++){global.setupTerrain(camera,.5,null,900+i,false);Thread.sleep(2);}set(global,RenderGlobal.class,"renderEntitiesStartupCounter",0);
            compare(batched,frame(global,camera,font,true,true,false),0,"owner reload reuploads old font tokens");
            System.out.println("Real production names: named cows, nested/sneaking/RGB/backgrounds, model-toggle independence, warm cache, rotated camera, mid-label toggle, failure state/recovery, eligibility/direct fallback and populated reload passed");
            return owner;
        } finally {
            global.getArgentumTerrain().discardEntityBatch();font.argentum$shutdownTextRenderer();
            ((Map<ResourceLocation,ITextureObject>)get(textures,"mapTextureObjects")).remove(FONT);source.deleteGlTexture();
            set(mc,Minecraft.class,"mcResourceManager",oldResources);mc.fontRendererObj=oldFont;
            mc.thePlayer=oldPlayer;
            camera.rotationYaw=oldYaw;camera.prevRotationYaw=oldPreviousYaw;
            set(null,Config.class,"fontBatching",oldFonts);set(null,Config.class,"entityInstancing",oldModels);mc.gameSettings.entityShadows=oldShadows;mc.gameSettings.hideGUI=oldGui;
            fixture.world.loadedEntityList.clear();fixture.world.loadedEntityList.addAll(oldEntities);renderers.put(EntityCow.class,originalRenderer);
            renderers.remove(TaggedCow.class);
            originalRenderer.owner=global.getArgentumTerrain();LivingEntityProbe.prepareFrame();
        }
    }
}
