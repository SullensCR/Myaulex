package myau.argentum.render.terrain.compile.pipeline;

import java.util.*;
import myau.argentum.render.blockentity.BakedBlockEntities;
import myau.config.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.renderer.tileentity.*;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.*;
import net.minecraft.util.BlockPos;
import org.embeddedt.embeddium.impl.common.util.NativeBuffer;
import org.lwjgl.opengl.GL11;
import static myau.argentum.render.terrain.compile.pipeline.SkullTerrainProbe.*;

/** Settled production terrain and native animation paths using the skull fixture resources. */
final class EnderTerrainChecks {
    private static final class SilentSounds extends SoundHandler {
        private SilentSounds(){super(null,null);}
        @Override public void playSound(ISound ignored){}
        @Override public void playDelayedSound(ISound ignored,int ticks){}
    }
    private static final class CustomChest extends TileEntityEnderChest {}
    private static final class CustomRenderer extends TileEntityEnderChestRenderer {
        int calls;
        @Override public void renderTileEntityAt(TileEntityEnderChest tile,double x,double y,double z,float ticks,int stage){calls++;super.renderTileEntityAt(tile,x,y,z,ticks,stage);}
    }
    private static byte[] nativePixels(TileEntityEnderChest chest,TileEntityEnderChestRenderer renderer){
        reset(true);renderer.renderTileEntityAt(chest,-.5,-.75,-4,.5f,-1);return pixels();
    }
    private static void frame(RenderGlobal global,EntityArmorStand camera,TileEntityEnderChest chest,TileEntityEnderChestRenderer renderer,boolean baked,String label)throws Exception {
        var owner=global.getArgentumTerrain();check(data(owner).culledBlockEntities.contains(chest)!=baked,"Ender Chest dynamic membership "+label);
        byte[] actual=terrain(global,camera);
        if(baked){entities(global,camera);check(Arrays.equals(actual,pixels()),"baked Ender Chest tile pass adds no pixels");}
        else{check(Arrays.equals(actual,new byte[128*128*4]),"native fallback has no terrain Ender Chest "+label);reset(true);entities(global,camera);actual=pixels();}
        compare(nativePixels(chest,renderer),actual,"Ender Chest "+label);
        check(GL11.glGetError()==0,"Ender Chest GL errors "+label);
    }
    @SuppressWarnings("unchecked") static void run(CpuMeshingTest.Fixture fixture,Minecraft mc,RenderGlobal global,EntityArmorStand camera,long baseline)throws Exception {
        var chunk=fixture.world.getChunkFromChunkCoords(0,0);var pos=new BlockPos(4,4,4);chunk.removeTileEntity(pos);
        var renderers=(Map<Class<?>,TileEntitySpecialRenderer<?>>)field(TileEntityRendererDispatcher.class,"mapSpecialRenderers").get(TileEntityRendererDispatcher.instance);
        var renderer=(TileEntityEnderChestRenderer)renderers.get(TileEntityEnderChest.class);
        var atlas=mc.getTextureMapBlocks();var uploaded=(Map<String,TextureAtlasSprite>)field(TextureMap.class,"mapUploadedSprites").get(atlas);
        var oldSounds=mc.getSoundHandler();var unsafe=(sun.misc.Unsafe)field(sun.misc.Unsafe.class,"theUnsafe").get(null);set(mc,Minecraft.class,"mcSoundHandler",unsafe.allocateInstance(SilentSounds.class));
        camera.posY=camera.prevPosY=camera.lastTickPosY=4.75;int number=0;
        try{
            for(int direction:new int[]{2,3,4,5})for(int mode=0;mode<5;mode++){
                fixture.storage.set(4,4,4,Blocks.ender_chest.getStateFromMeta(direction));var chest=mode==4?new CustomChest():new TileEntityEnderChest();chunk.addTileEntity(pos,chest);
                set(null,Config.class,"blockEntityBaking",mode!=1);set(null,Config.class,"entityInstancing",mode==0||mode==3);var removed=mode==2?uploaded.remove(BakedBlockEntities.ENDER_CHEST):null;
                var custom=new CustomRenderer();custom.setRendererDispatcher(TileEntityRendererDispatcher.instance);renderers.put(TileEntityEnderChest.class,mode==3?custom:renderer);
                try{
                    reset(false);global.setWorldAndLoadRenderers(fixture.world);settle(global,camera,number*1000);frame(global,camera,chest,renderer,mode==0,"direction="+direction+" mode="+mode);number++;
                    if(mode==3)check(custom.calls==1,"custom Ender renderer called exactly once");
                    if(mode==0&&direction==3){
                        var first=data(global.getArgentumTerrain());int[] notifications={0};
                        var listener=(net.minecraft.world.IWorldAccess)java.lang.reflect.Proxy.newProxyInstance(EnderTerrainChecks.class.getClassLoader(),new Class<?>[]{net.minecraft.world.IWorldAccess.class},(proxy,method,args)->{
                            if(method.getDeclaringClass()==Object.class)return switch(method.getName()){case "equals"->proxy==args[0];case "hashCode"->System.identityHashCode(proxy);default->"Ender rebuild observer";};
                            if(method.getName().equals("markBlockRangeForRenderUpdate"))notifications[0]++;return null;
                        });fixture.world.addWorldAccess(listener);
                        try{
                            chest.receiveClientEvent(1,1);
                            for(int tick=0;tick<12;tick++){chest.update();settle(global,camera,number*1000);frame(global,camera,chest,renderer,false,"opening tick="+tick);number++;check(notifications[0]==1,"opening does not rebuild every animation tick");}
                            check(first!=data(global.getArgentumTerrain()),"opening replaces baked data with dynamic membership");chest.receiveClientEvent(1,0);
                            for(int tick=0;tick<13;tick++){chest.update();boolean closed=!BakedBlockEntities.isOpen(chest.lidAngle,chest.prevLidAngle,chest.numPlayersUsing);settle(global,camera,number*1000);frame(global,camera,chest,renderer,closed,"closing tick="+tick);number++;}
                            check(notifications[0]==2,"only opening and final close schedule rebuilds");check(!data(global.getArgentumTerrain()).culledBlockEntities.contains(chest),"fully closed chest returns to terrain");
                            global.loadRenderers();settle(global,camera,number*1000);frame(global,camera,chest,renderer,true,"closed after reload");number++;
                        }finally{fixture.world.removeWorldAccess(listener);}
                    }
                }finally{global.setWorldAndLoadRenderers(null);if(removed!=null)uploaded.put(BakedBlockEntities.ENDER_CHEST,removed);renderers.put(TileEntityEnderChest.class,renderer);}
                check(NativeBuffer.getTotalAllocated()==baseline,"Ender Chest native allocation balance");
            }
        }finally{global.setWorldAndLoadRenderers(null);renderers.put(TileEntityEnderChest.class,renderer);set(mc,Minecraft.class,"mcSoundHandler",oldSounds);camera.posY=camera.prevPosY=camera.lastTickPosY=4.25;}
        System.out.println("Production Ender Chest terrain: "+number+" comparisons, exact/custom/disabled/missing fallbacks, tick transitions, reload and allocation balance passed");
    }
}
