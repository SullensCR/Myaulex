package myau.argentum.render.terrain.compile.pipeline;

import myau.argentum.render.entity.instancing.EntityCapture;
import myau.argentum.render.terrain.ArgentumWorldRenderer;
import myau.config.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.renderer.tileentity.*;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.entity.passive.EntityCow;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.*;
import net.minecraft.util.*;
import org.lwjgl.opengl.GL11;
import java.util.*;
import static myau.argentum.render.terrain.compile.pipeline.TerrainOwnerProbe.*;
import static myau.argentum.render.terrain.compile.pipeline.LivingEntityProbe.*;

/** Actual dispatcher/renderers with observed model callbacks and generated textures. */
final class TileEntityChecks {
    static boolean expectedCapture,failChest;
    static int observations,unknownCalls;
    static void observe(ModelRenderer part,TileEntity tile,String pass){
        part.argentum$setRenderListener(ignored->{
            try {
                var capture=EntityCapture.current();
                check((capture!=null)==expectedCapture,"tile capture eligibility for "+tile.getClass());
                if(capture!=null){
                    check((int)get(capture,"packedLight")==tile.getWorld().getCombinedLight(tile.getPos(),0),"actual current tile light");
                    check(get(capture,"pass").toString().equals(pass),"known tile material pass");
                }
                observations++;
                if(failChest&&tile instanceof TileEntityChest)throw new IllegalStateException("deliberate chest model failure");
            } catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
            catch(Exception failure){throw new RuntimeException(failure);}
        });
    }
    static boolean[] frame(RenderGlobal global,EntityArmorStand camera,ArgentumWorldRenderer owner,boolean enabled)throws Exception {
        expectedCapture=enabled;observations=0;set(null,Config.class,"entityInstancing",enabled);
        prepareFrame();global.renderEntities(camera,FRUSTUM,.5f);
        check(observations==5,"five real supported tile model callbacks: "+observations);
        var state=owner.getEntityInstancing();
        check((int)get(state,"entityCount")== (enabled?6:0),"ordinary cow plus five tiles accumulate counts: "+state.getDebugString());
        check(!owner.getModelInstancer().isBatchActive()&&get(state,"activeCapture")==null,"tile terminal batch cleanup");
        cacheChecks();check(GL11.glGetError()==0,"tile GL error");
        var data=org.lwjgl.BufferUtils.createByteBuffer(128*128*4);GL11.glReadPixels(0,0,128,128,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,data);
        var mask=new boolean[128*128];int left=0,center=0,right=0;
        for(int i=0;i<mask.length;i++)if((data.get(i*4)&255)+(data.get(i*4+1)&255)+(data.get(i*4+2)&255)>24){
            mask[i]=true;if(i%128<48)left++;else if(i%128<80)center++;else right++;
        }
        check(left>40&&center>20&&right>40,"tile framebuffer regions "+left+"/"+center+"/"+right);
        System.out.println("tiles enabled="+enabled+" regions="+left+"/"+center+"/"+right+" "+state.getDebugString());
        return mask;
    }
    static void compare(boolean[] a,boolean[] b){
        int difference=0,total=0;for(int i=0;i<a.length;i++){if(a[i]!=b[i])difference++;if(a[i]||b[i])total++;}
        check(difference<=Math.max(4,total/20),"tile vanilla silhouette mismatch "+difference+"/"+total);
        System.out.println("tile silhouette difference="+difference+"/"+total);
    }
    static void pendingClear(TileEntityRendererDispatcher dispatcher)throws Exception {
        check(get(dispatcher,"pendingTile")==null,"pending world-call tile cleared");
    }
    static final class UnknownTile extends TileEntityChest {}
    @SuppressWarnings("unchecked") static ArgentumWorldRenderer run(CpuMeshingTest.Fixture fixture,Minecraft mc,RenderGlobal global,
            EntityArmorStand camera,TextureManager textures,CowRenderer cowRenderer)throws Exception {
        var original=new ArrayList<Entity>(fixture.world.loadedEntityList);
        var dispatcher=TileEntityRendererDispatcher.instance;
        var chest=new TileEntityChest();chest.prevLidAngle=.3f;chest.lidAngle=.7f;
        var skull=new TileEntitySkull();var banner=new TileEntityBanner();
        var ender=new TileEntityEnderChest();ender.prevLidAngle=.2f;ender.lidAngle=.6f;
        var enchanting=new TileEntityEnchantmentTable();enchanting.bookSpreadPrev=.4f;enchanting.bookSpread=.8f;
        var nbt=new net.minecraft.nbt.NBTTagCompound();nbt.setInteger("Base",0);banner.readFromNBT(nbt);
        var positions=List.of(new BlockPos(2,4,4),new BlockPos(4,4,4),new BlockPos(6,4,4),new BlockPos(2,4,6),new BlockPos(4,4,6));
        var oldStates=positions.stream().map(fixture.world::getBlockState).toList();
        var oldLights=positions.stream().map(p->fixture.storage.getBlocklightArray().get(p.getX(),p.getY(),p.getZ())).toList();
        var chunk=fixture.world.getChunkFromChunkCoords(0,0);
        var states=List.of(Blocks.chest.getStateFromMeta(2),Blocks.skull.getStateFromMeta(1),Blocks.standing_banner.getStateFromMeta(0),Blocks.ender_chest.getStateFromMeta(2),Blocks.enchanting_table.getDefaultState());
        var tiles=List.<TileEntity>of(chest,skull,banner,ender,enchanting);
        for(int i=0;i<tiles.size();i++){var pos=positions.get(i);fixture.storage.set(pos.getX(),pos.getY(),pos.getZ(),states.get(i));chunk.addTileEntity(pos,tiles.get(i));}
        var allocated=new ArrayList<DynamicTexture>();
        for(String path:List.of("textures/entity/chest/normal.png","textures/entity/chest/christmas.png","textures/entity/skeleton/skeleton.png","textures/blocks/destroy_stage_0.png","textures/entity/chest/ender.png","textures/entity/enchanting_table_book.png","probe:banner"))
            allocated.add(ItemEntityChecks.texture(textures,path,0xffffffff));
        var field=TileEntityBannerRenderer.class.getDeclaredField("DESIGNS");field.setAccessible(true);
        var designs=(Map<String,Object>)field.get(null);String key=banner.getPatternResourceLocation();check(!key.isEmpty(),"generated banner data");
        var timed=Class.forName(TileEntityBannerRenderer.class.getName()+"$TimedBannerTexture");
        var constructor=timed.getDeclaredConstructor();constructor.setAccessible(true);var entry=constructor.newInstance();
        set(entry,timed,"bannerTexture",new ResourceLocation("probe:banner"));Object oldDesign=designs.put(key,entry);
        var chestRenderer=(TileEntityChestRenderer)dispatcher.<TileEntityChest>getSpecialRenderer(chest);
        var chestModel=(net.minecraft.client.model.ModelChest)get(chestRenderer,"simpleChest");
        var headModel=(net.minecraft.client.model.ModelSkeletonHead)get(dispatcher.getSpecialRenderer(skull),"skeletonHead");
        var bannerModel=(net.minecraft.client.model.ModelBanner)get(dispatcher.getSpecialRenderer(banner),"bannerModel");
        var enderModel=(net.minecraft.client.model.ModelChest)get(dispatcher.getSpecialRenderer(ender),"field_147521_c");
        var book=(net.minecraft.client.model.ModelBook)get(dispatcher.getSpecialRenderer(enchanting),"field_147541_c");
        var parts=List.of(chestModel.chestLid,headModel.skeletonHead,bannerModel.bannerSlate,enderModel.chestLid,book.coverRight);
        observe(parts.get(0),chest,"CULL_BACK");observe(parts.get(1),skull,"NO_CULL");observe(parts.get(2),banner,"CULL_BACK");
        observe(parts.get(3),ender,"CULL_BACK");observe(parts.get(4),enchanting,"CULL_BACK");
        var renderers=(Map<Class<?>,TileEntitySpecialRenderer<?>>)get(dispatcher,"mapSpecialRenderers");
        var previousUnknown=renderers.put(UnknownTile.class,new TileEntitySpecialRenderer<UnknownTile>(){
            public void renderTileEntityAt(UnknownTile tile,double x,double y,double z,float ticks,int destroy){
                check(EntityCapture.current()==null,"unsupported custom renderer stays immediate");unknownCalls++;
                dispatcher.renderTileEntityAt(chest,x,y,z,ticks,-1);
            }
        });
        var lightNeighbor=chest.getPos().up();
        int oldNeighborLight=fixture.storage.getBlocklightArray().get(lightNeighbor.getX(),lightNeighbor.getY(),lightNeighbor.getZ());
        try {
            fixture.world.loadedEntityList.clear();var cow=new EntityCow(fixture.world);place(cow,7.5,4,3);fixture.world.loadedEntityList.add(cow);
            global.loadRenderers();var owner=global.getArgentumTerrain();cowRenderer.owner=owner;
            for(int i=0;i<100;i++){global.setupTerrain(camera,.5,null,200+i,false);Thread.sleep(2);}
            set(global,RenderGlobal.class,"renderEntitiesStartupCounter",0);
            var enabled=frame(global,camera,owner,true);compare(enabled,frame(global,camera,owner,false));frame(global,camera,owner,true);
            expectedCapture=false;check(owner.beginEntityBatch(true),"real batch for direct/damage/fallback checks");
            try {
                int before=observations;
                dispatcher.renderTileEntityAt(chest,-1,0,-4,.5f,-1);pendingClear(dispatcher);
                dispatcher.renderTileEntity(chest,.5f,0);pendingClear(dispatcher);
                var unknown=new UnknownTile();unknown.setWorldObj(fixture.world);unknown.setPos(chest.getPos());
                unknownCalls=0;dispatcher.renderTileEntity(unknown,.5f,-1);pendingClear(dispatcher);
                check(unknownCalls==1&&observations==before+3,"direct/damage/nested unsupported calls exactly once");
                check((int)get(owner.getModelInstancer(),"instanceCount")==0,"fallback calls do not enqueue tile geometry");
            } finally {owner.discardEntityBatch();}
            expectedCapture=true;failChest=true;check(owner.beginEntityBatch(true),"real batch for renderer failure");
            try {
                try {dispatcher.renderTileEntity(chest,.5f,-1);throw new AssertionError("model failure missing");}
                catch(ReportedException expected){
                    Throwable cause=expected;boolean found=false;
                    while(cause!=null){found|=String.valueOf(cause.getMessage()).contains("deliberate chest model");cause=cause.getCause();}
                    check(found,"dispatcher retains renderer failure cause");
                }
                pendingClear(dispatcher);check(EntityCapture.current()==null,"failed renderer releases capture");
            } finally {failChest=false;owner.discardEntityBatch();}
            int lightBefore=fixture.world.getCombinedLight(chest.getPos(),0);
            int generationBefore=fixture.world.argentum$getBlockEntityLight().generation(chest.getPos());
            fixture.world.setLightFor(net.minecraft.world.EnumSkyBlock.BLOCK,lightNeighbor,12);
            check(fixture.world.getCombinedLight(chest.getPos(),0)!=lightBefore,"changed live tile-light fixture");
            check(fixture.world.argentum$getBlockEntityLight().generation(chest.getPos())>generationBefore,"world light dirty dispatch invalidates tile generation");
            frame(global,camera,owner,true);pendingClear(dispatcher);
            System.out.println("Actual tile world light/material, direct/damaged/unsupported fallback, nested light and renderer failure cleanup passed");
            return owner;
        } finally {
            failChest=false;for(var part:parts)part.argentum$setRenderListener(null);
            fixture.world.loadedEntityList.clear();fixture.world.loadedEntityList.addAll(original);
            for(int i=0;i<tiles.size();i++){
                var pos=positions.get(i);chunk.removeTileEntity(pos);fixture.storage.set(pos.getX(),pos.getY(),pos.getZ(),oldStates.get(i));
                fixture.storage.getBlocklightArray().set(pos.getX(),pos.getY(),pos.getZ(),oldLights.get(i));
            }
            fixture.world.setLightFor(net.minecraft.world.EnumSkyBlock.BLOCK,lightNeighbor,oldNeighborLight);
            if(oldDesign==null)designs.remove(key);else designs.put(key,oldDesign);
            if(previousUnknown==null)renderers.remove(UnknownTile.class);else renderers.put(UnknownTile.class,previousUnknown);
            for(var texture:allocated)texture.deleteGlTexture();
        }
    }
}
