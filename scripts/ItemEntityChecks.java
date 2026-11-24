package myau.argentum.render.terrain.compile.pipeline;

import myau.argentum.render.terrain.ArgentumWorldRenderer;
import myau.config.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.model.*;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.*;
import net.minecraft.entity.monster.*;
import net.minecraft.init.*;
import net.minecraft.item.ItemStack;
import net.minecraft.util.*;
import org.lwjgl.opengl.*;
import java.util.*;
import static myau.argentum.render.terrain.compile.pipeline.TerrainOwnerProbe.*;
import static myau.argentum.render.terrain.compile.pipeline.LivingEntityProbe.*;

/** Real item/living renderers, with generated atlas and baked models. */
final class ItemEntityChecks {
    record Image(boolean[] mask,long red,long green,long blue,int parts,int draws){}
    static Image frame(RenderGlobal global,EntityArmorStand camera,ArgentumWorldRenderer owner,boolean enabled,int expected,String label)throws Exception {
        set(null,Config.class,"entityInstancing",enabled);prepareFrame();global.renderEntities(camera,FRUSTUM,.5f);
        var data=org.lwjgl.BufferUtils.createByteBuffer(128*128*4);GL11.glReadPixels(0,0,128,128,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,data);
        var mask=new boolean[128*128];int count=0;long red=0,green=0,blue=0;
        for(int i=0;i<mask.length;i++){
            int r=data.get(i*4)&255,g=data.get(i*4+1)&255,b=data.get(i*4+2)&255;
            red+=r;green+=g;blue+=b;if(r+g+b>24){mask[i]=true;count++;}
        }
        check(count>5,label+" visible pixels: "+count);
        var capture=owner.getEntityInstancing();int entities=(int)get(capture,"entityCount"),parts=(int)get(capture,"instanceCount"),draws=(int)get(capture,"drawCount");
        check(entities==(enabled?expected:0),label+" entity count "+capture.getDebugString());
        if(enabled)check(parts>=expected&&draws>0,label+" actual backend draw");
        else check(parts==0&&draws==0,label+" vanilla fallback");
        check(get(capture,"activeCapture")==null&&!owner.getModelInstancer().isBatchActive(),label+" terminal state");
        cacheChecks();check(GL11.glGetError()==0,label+" GL error");
        System.out.println(label+" enabled="+enabled+" pixels="+count+" rgb="+red+"/"+green+"/"+blue+" "+capture.getDebugString());
        return new Image(mask,red,green,blue,parts,draws);
    }
    static void compare(Image a,Image b,String label){
        int different=0,total=0;for(int i=0;i<a.mask.length;i++){if(a.mask[i]!=b.mask[i])different++;if(a.mask[i]||b.mask[i])total++;}
        check(different<=Math.max(4,total/20),label+" silhouette mismatch "+different+"/"+total);
        System.out.println(label+" silhouette difference="+different+"/"+total);
    }
    static DynamicTexture texture(TextureManager textures,String location,int color){
        var texture=new DynamicTexture(32,32);Arrays.fill(texture.getTextureData(),color);texture.updateDynamicTexture();
        textures.loadTexture(new ResourceLocation(location),texture);return texture;
    }
    @SuppressWarnings("unchecked") static void run(CpuMeshingTest.Fixture fixture,Minecraft mc,RenderGlobal global,
            EntityArmorStand camera,ArgentumWorldRenderer owner,RenderManager manager,TextureManager textures)throws Exception {
        var previousEntities=new ArrayList<>(fixture.world.loadedEntityList);
        Object previousRenderItem=get(mc,"renderItem"),previousItemRenderer=get(mc,"itemRenderer");
        var renderers=(Map<Class<?>,Render<?>>)get(manager,"entityRenderMap");var oldItemRenderer=renderers.get(EntityItem.class);
        var oldZombieRenderer=renderers.get(EntityZombie.class);var oldEndermanRenderer=renderers.get(EntityEnderman.class);
        // Keep real model/layer drawing; this fixture deliberately has no player network/profile or font service.
        renderers.put(EntityZombie.class,new RenderZombie(manager){@Override protected boolean canRenderName(EntityZombie entity){return false;}});
        renderers.put(EntityEnderman.class,new RenderEnderman(manager){@Override protected boolean canRenderName(EntityEnderman entity){return false;}});
        var model=CpuMeshingTest.model(fixture.atlas.getAtlasSprite("test"),false,false,0,16);
        var models=new ModelManager(fixture.atlas);
        set(models,ModelManager.class,"modelRegistry",new RegistrySimple<ModelResourceLocation,IBakedModel>());
        set(models,ModelManager.class,"defaultModel",model);
        check(textures.loadTexture(TextureMap.locationBlocksTexture,fixture.atlas),"generated atlas registration");
        var items=new RenderItem(textures,models);set(mc,Minecraft.class,"renderItem",items);
        set(mc,Minecraft.class,"itemRenderer",new ItemRenderer(mc));
        renderers.put(EntityItem.class,new RenderEntityItem(manager,items));
        int bound=GlStateManager.getBoundTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);GlStateManager.bindTexture(fixture.atlas.getGlTextureId());
        var pixels=org.lwjgl.BufferUtils.createByteBuffer(16*16*4);while(pixels.hasRemaining())pixels.put((byte)255);pixels.flip();
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL11.GL_RGBA8,16,16,0,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_NEAREST);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_NEAREST);
        GlStateManager.bindTexture(bound);
        var allocated=new ArrayList<DynamicTexture>();
        allocated.add(texture(textures,"textures/misc/enchanted_item_glint.png",0xffffffff));
        allocated.add(texture(textures,"textures/entity/zombie/zombie.png",0xffffffff));
        allocated.add(texture(textures,"textures/entity/enderman/enderman.png",0xffffffff));
        allocated.add(texture(textures,"textures/entity/enderman/enderman_eyes.png",0xffffffff));
        try {
            fixture.world.loadedEntityList.clear();
            var a=new EntityItem(fixture.world,3,4.6,4,new ItemStack(Items.stick));a.hoverStart=0;place(a,3,4.6,4);
            var b=new EntityItem(fixture.world,6,4.6,4,new ItemStack(Items.stick,8));b.hoverStart=0;place(b,6,4.6,4);
            fixture.world.loadedEntityList.addAll(List.of(a,b));
            var plain=frame(global,camera,owner,true,2,"dropped stacks");check(plain.parts==3&&plain.draws==1,"one plus two model copies in one batch");
            check(plain.red==plain.green&&plain.green==plain.blue,"generated white atlas sampled, not missing-texture fallback");
            compare(plain,frame(global,camera,owner,false,2,"dropped stacks"),"dropped stacks");
            frame(global,camera,owner,true,2,"dropped stacks recovered");
            a.getEntityItem().addEnchantment(net.minecraft.enchantment.Enchantment.unbreaking,1);
            b.getEntityItem().addEnchantment(net.minecraft.enchantment.Enchantment.unbreaking,1);
            var glint=frame(global,camera,owner,true,2,"dropped glint");
            check(glint.parts>plain.parts&&glint.draws>plain.draws,"glint submits separate effect geometry/draws");
            check(glint.blue>plain.blue||glint.red>plain.red,"glint visibly changes pixels");
            compare(glint,frame(global,camera,owner,false,2,"dropped glint"),"glint geometry");
            frame(global,camera,owner,true,2,"glint recovered");
            fixture.world.loadedEntityList.clear();
            var zombie=new EntityZombie(fixture.world);place(zombie,4.5,4,4);fixture.world.loadedEntityList.add(zombie);
            var bare=frame(global,camera,owner,true,1,"zombie bare");
            zombie.setCurrentItemOrArmor(0,new ItemStack(Items.stick));
            var held=frame(global,camera,owner,true,1,"zombie held item");check(held.parts==bare.parts+1,"real held-item layer captured");
            compare(held,frame(global,camera,owner,false,1,"zombie held item"),"held item");
            fixture.world.loadedEntityList.clear();
            var enderman=new EntityEnderman(fixture.world);place(enderman,4.5,3.5,4);fixture.world.loadedEntityList.add(enderman);
            var empty=frame(global,camera,owner,true,1,"enderman bare");
            enderman.setHeldBlockState(Blocks.stone.getDefaultState());
            var carried=frame(global,camera,owner,true,1,"enderman carried block");check(carried.parts==empty.parts+1,"real carried-block layer captured");
            compare(carried,frame(global,camera,owner,false,1,"enderman carried block"),"carried block");
            frame(global,camera,owner,true,1,"carried block recovered");
        } finally {
            owner.discardEntityBatch();fixture.world.loadedEntityList.clear();fixture.world.loadedEntityList.addAll(previousEntities);
            renderers.put(EntityItem.class,oldItemRenderer);set(mc,Minecraft.class,"renderItem",previousRenderItem);set(mc,Minecraft.class,"itemRenderer",previousItemRenderer);
            renderers.put(EntityZombie.class,oldZombieRenderer);renderers.put(EntityEnderman.class,oldEndermanRenderer);
            for(var texture:allocated)texture.deleteGlTexture();
        }
    }
}
