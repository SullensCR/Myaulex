package myau.argentum.render.terrain.compile.pipeline;

import java.util.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import myau.argentum.render.blockentity.*;
import myau.argentum.render.terrain.ArgentumWorldRenderer;
import myau.config.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.renderer.tileentity.*;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.*;
import net.minecraft.util.*;
import org.lwjgl.opengl.GL11;
import static myau.argentum.render.terrain.compile.pipeline.TerrainOwnerProbe.*;

/** Real outer owner and world dirty dispatch with observed tile renderer callbacks. */
final class PreparationChecks {
    private static int signDraws,skullDraws;private static boolean fail;
    private static final RuntimeException FAILURE=new IllegalStateException("deliberate preparation tile failure");
    private static void settle(RenderGlobal global,EntityArmorStand camera)throws Exception{for(int i=0;i<60;i++){global.setupTerrain(camera,.5,null,1600+i,false);Thread.sleep(2);}set(global,RenderGlobal.class,"renderEntitiesStartupCounter",0);}
    private static void frame(RenderGlobal global,EntityArmorStand camera,ArgentumWorldRenderer owner)throws Exception {
        signDraws=skullDraws=0;LivingEntityProbe.prepareFrame();global.renderEntities(camera,LivingEntityProbe.FRUSTUM,.5f);
        check(signDraws==1&&skullDraws==1,"ordinary sign/skull dispatch preserved");
        check(((List<?>)get(owner,"bakeCandidates")).isEmpty(),"candidate references released");check(GL11.glGetError()==0,"preparation frame GL error");
    }
    @SuppressWarnings("unchecked") static ArgentumWorldRenderer run(CpuMeshingTest.Fixture fixture,Minecraft mc,RenderGlobal global,EntityArmorStand camera,
            TextureManager textures,LivingEntityProbe.CowRenderer cows)throws Exception {
        Object oldResources=get(mc,"mcResourceManager"),oldAtlas=get(mc,"textureMapBlocks");FontRenderer oldFont=mc.fontRendererObj;
        boolean oldModels=Config.entityInstancing();var resources=new TextBatcherChecks.Resources();resources.files.remove(new ResourceLocation("font/default.json"));
        var textureMap=(Map<ResourceLocation,ITextureObject>)get(textures,"mapTextureObjects");var ascii=new ResourceLocation("textures/font/ascii.png");ITextureObject oldAscii=textureMap.get(ascii);
        set(mc,Minecraft.class,"mcResourceManager",resources);
        var font=new FontRenderer(mc.gameSettings,new ResourceLocation("textures/font/ascii.png"),textures,false);font.onResourceManagerReload(resources);mc.fontRendererObj=font;
        var atlas=new TextureMap("textures");TextureUtil.allocateTextureImpl(atlas.getGlTextureId(),0,1024,1024);
        var constructor=EntityTextureSprite.class.getDeclaredConstructor(String.class);constructor.setAccessible(true);var sprite=constructor.newInstance(BakedBlockEntities.PLAYER_HEADS);
        sprite.setIconWidth(512);sprite.setIconHeight(256);sprite.initSprite(1024,1024,0,0,false);
        ((Map<String,TextureAtlasSprite>)get(atlas,"mapUploadedSprites")).put(BakedBlockEntities.PLAYER_HEADS,sprite);
        set(atlas,TextureMap.class,"argentum$playerHeads",BakedBlockEntities.playerHeads(atlas,0));
        set(atlas,TextureMap.class,"argentum$entityTextureRegions",Map.of("minecraft:font/ascii",new BakedTextureRegion(.5f,0,.125f,.125f,new int[128*128],128,128)));
        set(mc,Minecraft.class,"textureMapBlocks",atlas);
        var sign=new TileEntitySign();sign.signText[0]=new ChatComponentText("A");var skull=new TileEntitySkull();skull.setType(3);
        BlockPos sp=new BlockPos(3,4,4),hp=new BlockPos(5,4,4);var chunk=fixture.world.getChunkFromChunkCoords(0,0);
        var oldSignState=fixture.world.getBlockState(sp);var oldHeadState=fixture.world.getBlockState(hp);
        fixture.storage.set(3,4,4,Blocks.standing_sign.getDefaultState());fixture.storage.set(5,4,4,Blocks.skull.getStateFromMeta(1));chunk.addTileEntity(sp,sign);chunk.addTileEntity(hp,skull);
        var renderers=(Map<Class<?>,TileEntitySpecialRenderer<?>>)get(TileEntityRendererDispatcher.instance,"mapSpecialRenderers");
        var sr=renderers.put(TileEntitySign.class,new TileEntitySpecialRenderer<TileEntitySign>(){public void renderTileEntityAt(TileEntitySign tile,double x,double y,double z,float ticks,int stage){signDraws++;if(fail)throw FAILURE;}});
        var hr=renderers.put(TileEntitySkull.class,new TileEntitySpecialRenderer<TileEntitySkull>(){public void renderTileEntityAt(TileEntitySkull tile,double x,double y,double z,float ticks,int stage){skullDraws++;}});
        ResourceLocation skin=net.minecraft.client.resources.DefaultPlayerSkin.getDefaultSkinLegacy();var pending=new ThreadDownloadImageData(null,null,null,null);ITextureObject oldSkin=textureMap.put(skin,pending);
        int[] dirty={0};net.minecraft.world.IWorldAccess listener=(net.minecraft.world.IWorldAccess)Proxy.newProxyInstance(PreparationChecks.class.getClassLoader(),new Class[]{net.minecraft.world.IWorldAccess.class},(proxy,method,args)->{
            if(method.getDeclaringClass()==Object.class)return switch(method.getName()){case "equals"->proxy==args[0];case "hashCode"->System.identityHashCode(proxy);default->"preparation-world-listener";};
            if(method.getName().equals("markBlockRangeForRenderUpdate"))dirty[0]++;return null;
        });fixture.world.addWorldAccess(listener);
        ArgentumWorldRenderer owner=global.getArgentumTerrain();
        try {
            global.loadRenderers();owner=global.getArgentumTerrain();cows.owner=owner;settle(global,camera);
            frame(global,camera,owner);SignText first=sign.argentum$getBakedText();check(first!=null&&first.bakeable()&&skull.argentum$getBakedHead()==null,"first sign preparation and pending head");
            int stable=dirty[0];frame(global,camera,owner);check(sign.argentum$getBakedText()==first&&dirty[0]==stable,"warm sign preparation avoids rebuild/layout");
            sign.signText[0]=new ChatComponentText("§kA");frame(global,camera,owner);check(!sign.argentum$getBakedText().bakeable()&&dirty[0]>stable,"bakeable-to-fallback dirties real world/RenderGlobal");
            stable=dirty[0];frame(global,camera,owner);check(dirty[0]==stable,"stable fallback does not rebuild");
            set(null,Config.class,"entityInstancing",false);sign.signText[0]=new ChatComponentText("A");frame(global,camera,owner);check(sign.argentum$getBakedText().bakeable()&&dirty[0]>stable,"preparation independent of model toggle");set(null,Config.class,"entityInstancing",true);
            var image=new BufferedImage(64,64,BufferedImage.TYPE_INT_ARGB);for(int y=0;y<64;y++)for(int x=0;x<64;x++)image.setRGB(x,y,0xff123456);pending.setBufferedImage(image);
            frame(global,camera,owner);var entry=skull.argentum$getBakedHead();check(entry!=null&&entry.use(),"ready head uploaded through production owner");
            int bound=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);GL11.glBindTexture(GL11.GL_TEXTURE_2D,atlas.getGlTextureId());var read=org.lwjgl.system.MemoryUtil.memAllocInt(1024*1024);
            try{GL11.glGetTexImage(GL11.GL_TEXTURE_2D,0,org.lwjgl.opengl.GL12.GL_BGRA,org.lwjgl.opengl.GL12.GL_UNSIGNED_INT_8_8_8_8_REV,read);for(int y=0;y<16;y++)for(int x=0;x<64;x++)check(read.get(y*1024+x)==0xff123456,"actual prepared head texels");}finally{org.lwjgl.system.MemoryUtil.memFree(read);GL11.glBindTexture(GL11.GL_TEXTURE_2D,bound);}
            first=sign.argentum$getBakedText();sign.signText[0]=new ChatComponentText("B");fail=true;
            try{frame(global,camera,owner);throw new AssertionError("renderer failure expected");}catch(net.minecraft.util.ReportedException expected){check(expected.getCause()==FAILURE,"renderer failure cause preserved");}finally{fail=false;}
            check(sign.argentum$getBakedText()==first&&((List<?>)get(owner,"bakeCandidates")).isEmpty(),"failed tile frame skips preparation and clears candidates");frame(global,camera,owner);check(sign.argentum$getBakedText()!=first,"preparation recovers next frame");
            global.loadRenderers();check(!entry.use()&&GL11.glIsTexture(atlas.getGlTextureId()),"reload evicts slots after old owner retirement without deleting atlas");owner=global.getArgentumTerrain();cows.owner=owner;settle(global,camera);frame(global,camera,owner);
            entry=skull.argentum$getBakedHead();global.setWorldAndLoadRenderers(null);check(!entry.use(),"world removal invalidates head slots");
            global.setWorldAndLoadRenderers(fixture.world);owner=global.getArgentumTerrain();cows.owner=owner;settle(global,camera);frame(global,camera,owner);
            check(GL11.glGetError()==0,"preparation lifecycle GL error");
            System.out.println("Production preparation: real RenderGlobal/owner tile boundary, sign cache/rebuild/fallback, model-toggle independence, pending/ready GPU head, failed renderer recovery and reload/world slot retirement passed");return owner;
        } finally {
            fail=false;fixture.world.removeWorldAccess(listener);renderers.put(TileEntitySign.class,sr);renderers.put(TileEntitySkull.class,hr);chunk.removeTileEntity(sp);chunk.removeTileEntity(hp);fixture.storage.set(3,4,4,oldSignState);fixture.storage.set(5,4,4,oldHeadState);
            textureMap.remove(skin);if(oldSkin!=null)textureMap.put(skin,oldSkin);pending.deleteGlTexture();font.argentum$shutdownTextRenderer();if(textureMap.get(ascii)!=oldAscii){textures.deleteTexture(ascii);if(oldAscii!=null)textureMap.put(ascii,oldAscii);}
            set(mc,Minecraft.class,"mcResourceManager",oldResources);set(mc,Minecraft.class,"textureMapBlocks",oldAtlas);mc.fontRendererObj=oldFont;set(null,Config.class,"entityInstancing",oldModels);atlas.deleteGlTexture();
        }
    }
}
