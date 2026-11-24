package myau.argentum.render.blockentity;

import myau.argentum.render.terrain.RenderPassConfigurationBuilder;
import myau.argentum.render.terrain.compile.PrimitiveBuiltRenderSectionData;
import myau.argentum.world.biome.BiomeColorCache;
import myau.argentum.world.cloned.ChunkRenderContext;
import myau.argentum.world.cloned.ClonedChunkSectionCache;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.tileentity.*;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.init.Blocks;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.*;
import net.minecraft.world.*;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import org.embeddedt.embeddium.impl.common.util.NativeBuffer;
import org.embeddedt.embeddium.impl.model.quad.properties.ModelQuadFacing;
import org.embeddedt.embeddium.impl.render.chunk.compile.ChunkBuildBuffers;
import org.embeddedt.embeddium.impl.render.chunk.vertex.format.impl.CompactChunkVertex;
import org.embeddedt.embeddium.impl.util.position.SectionPos;
import org.junit.BeforeClass;
import org.junit.Test;

import java.awt.image.BufferedImage;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;

import static org.junit.Assert.*;

public class BlockEntityBakerTest {
    @BeforeClass public static void bootstrap() { net.minecraft.init.Bootstrap.register(); }

    @Test public void chestsRequireFrozenAdjacencyAndKeepOpenFallback() throws Exception {
        try (Fixture f = new Fixture()) {
            for (BlockAndType chest : List.of(new BlockAndType(Blocks.chest.getDefaultState(), BakedBlockEntitySnapshot.ChestType.NORMAL),
                    new BlockAndType(Blocks.trapped_chest.getDefaultState(), BakedBlockEntitySnapshot.ChestType.TRAPPED))) {
                var result = f.bake(value(new BakedBlockEntitySnapshot.Position(8, 8, 8), chest.state, TileEntityChestRenderer.class,
                        new BakedBlockEntitySnapshot.Chest(0, 0, 0, chest.type)), false);
                assertTrue(result.baked); assertEquals(72, result.vertices);
                if (chest.type == BakedBlockEntitySnapshot.ChestType.NORMAL) assertFirstChestVertex(result.bytes, f.posBlock, chest.state);
            }
            assertTrue(f.bake(value(f.pos, Blocks.chest.getDefaultState(), TileEntityChestRenderer.class,
                    new BakedBlockEntitySnapshot.Chest(0, 0, 0, BakedBlockEntitySnapshot.ChestType.NORMAL)), true).baked);
            f.regions.put(BakedBlockEntities.CHRISTMAS_CHEST,region(.72F,.11F,.2F,.2F,255));
            var seasonal=f.bake(value(f.pos,Blocks.chest.getDefaultState(),TileEntityChestRenderer.class,
                    new BakedBlockEntitySnapshot.Chest(0,0,0,BakedBlockEntitySnapshot.ChestType.NORMAL)),true);
            assertTrue("seasonal chest fallback",seasonal.baked);
            assertTrue("seasonal atlas UV mismatch: "+firstUV(seasonal.bytes),allUVsIn(seasonal.bytes,f.regions.get(BakedBlockEntities.CHRISTMAS_CHEST)));
            assertLight(seasonal.bytes);
            assertColorsOpaque(seasonal.bytes);
            var north=f.bake(value(f.pos,Blocks.chest.getDefaultState().withProperty(net.minecraft.block.BlockChest.FACING,EnumFacing.NORTH),TileEntityChestRenderer.class,
                    new BakedBlockEntitySnapshot.Chest(0,0,0,BakedBlockEntitySnapshot.ChestType.NORMAL)),false);
            var east=f.bake(value(f.pos,Blocks.chest.getDefaultState().withProperty(net.minecraft.block.BlockChest.FACING,EnumFacing.EAST),TileEntityChestRenderer.class,
                    new BakedBlockEntitySnapshot.Chest(0,0,0,BakedBlockEntitySnapshot.ChestType.NORMAL)),false);
            assertFalse("chest facing must rotate its model",Arrays.equals(north.bytes,east.bytes));
            for (var open : List.of(new BakedBlockEntitySnapshot.Chest(.1F, 0, 0, BakedBlockEntitySnapshot.ChestType.NORMAL),
                    new BakedBlockEntitySnapshot.Chest(0, .1F, 0, BakedBlockEntitySnapshot.ChestType.NORMAL),
                    new BakedBlockEntitySnapshot.Chest(0, 0, 1, BakedBlockEntitySnapshot.ChestType.NORMAL))) {
                var result=f.bake(value(f.pos,Blocks.chest.getDefaultState(),TileEntityChestRenderer.class,open),false);
                assertFalse(result.baked); assertEquals(0,result.vertices);
            }
            assertTrue(f.bake(value(f.pos,Blocks.ender_chest.getDefaultState(),TileEntityEnderChestRenderer.class,
                    new BakedBlockEntitySnapshot.EnderChest(0,0,0,BakedBlockEntitySnapshot.ChestType.ENDER)),false).baked);
            assertFalse(f.bake(value(f.pos,Blocks.ender_chest.getDefaultState(),TileEntityEnderChestRenderer.class,
                    new BakedBlockEntitySnapshot.EnderChest(0,.01F,0,BakedBlockEntitySnapshot.ChestType.ENDER)),false).baked);

            f.set(9,8,8,Blocks.chest.getDefaultState()); f.reprepare();
            var neighbor = value(new BakedBlockEntitySnapshot.Position(9,8,8),Blocks.chest.getDefaultState(),TileEntityChestRenderer.class,
                    new BakedBlockEntitySnapshot.Chest(0,0,0,BakedBlockEntitySnapshot.ChestType.NORMAL));
            var primary=value(f.pos,Blocks.chest.getDefaultState(),TileEntityChestRenderer.class,
                    new BakedBlockEntitySnapshot.Chest(0,0,0,BakedBlockEntitySnapshot.ChestType.NORMAL));
            var pair=f.bake(primary,false,Map.of(neighbor.position(),neighbor));
            assertTrue(pair.baked); assertEquals(72,pair.vertices); // ModelLargeChest: three 30x10/30x5 pieces.
            assertTrue(f.bake(value(new BakedBlockEntitySnapshot.Position(9,8,8),Blocks.chest.getDefaultState(),TileEntityChestRenderer.class,
                    new BakedBlockEntitySnapshot.Chest(0,0,0,BakedBlockEntitySnapshot.ChestType.NORMAL)),false,
                    Map.of(new BakedBlockEntitySnapshot.Position(8,8,8),primary)).baked);
            assertEquals(0,f.last.vertices);
            assertFalse(f.bake(primary,false,Map.of()).baked); assertEquals(0,f.last.vertices);
            assertFalse(f.bake(primary,false,Map.of(neighbor.position(),value(neighbor.position(),Blocks.chest.getDefaultState(),TileEntityChestRenderer.class,
                    new BakedBlockEntitySnapshot.Chest(0,0,0,BakedBlockEntitySnapshot.ChestType.UNKNOWN)))).baked);
            assertFalse(f.bake(primary,false,Map.of(neighbor.position(),value(neighbor.position(),Blocks.chest.getDefaultState(),TileEntityChestRenderer.class,
                    new BakedBlockEntitySnapshot.Chest(0,0,0,BakedBlockEntitySnapshot.ChestType.TRAPPED)))).baked);
            assertEquals(0,f.last.vertices);
        }
    }

    @Test public void skullModelsUseCapturedRotationAndBothHumanoidHeadBoxes() throws Exception {
        try (Fixture f = new Fixture()) {
            for (EnumFacing facing : List.of(EnumFacing.UP, EnumFacing.NORTH, EnumFacing.SOUTH, EnumFacing.WEST, EnumFacing.EAST)) {
                IBlockState state=Blocks.skull.getDefaultState().withProperty(net.minecraft.block.BlockSkull.FACING,facing);
                var result=f.bake(value(f.pos,state,TileEntitySkullRenderer.class,new BakedBlockEntitySnapshot.Skull(0,7,null)),false);
                assertTrue(result.baked); assertEquals(48,result.vertices); assertBounds(result.bytes, 0,16);
            }
            var humanoid=f.bake(value(f.pos,Blocks.skull.getDefaultState(),TileEntitySkullRenderer.class,
                    new BakedBlockEntitySnapshot.Skull(2,3,null)),false);
            assertTrue(humanoid.baked); assertEquals(96,humanoid.vertices);
            BakedTextureRegion headRegion=region(.61F,.12F,.18F,.18F,255);
            SlotSheet.Entry head=entry(headRegion); head.acquire();
            var player=value(f.pos,Blocks.skull.getDefaultState(),TileEntitySkullRenderer.class,new BakedBlockEntitySnapshot.Skull(3,0,head));
            int refs=headRefs(head);
            var playerResult=f.bake(player,false);
            assertTrue(playerResult.baked); assertEquals(96,playerResult.vertices); assertEquals(refs,headRefs(head));
            assertTrue("head atlas UV mismatch: "+firstUV(playerResult.bytes),allUVsIn(playerResult.bytes,headRegion));
            assertLight(playerResult.bytes); assertColorsOpaque(playerResult.bytes);
            assertFalse(f.bake(value(f.pos,Blocks.skull.getDefaultState(),TileEntitySkullRenderer.class,
                    new BakedBlockEntitySnapshot.Skull(3,0,null)),false).baked);
            assertEquals(0,f.last.vertices); head.release();
        }
    }

    @Test public void signPreflightsTextAndUsesPreparedTextAsDecal() throws Exception {
        try (Fixture f = new Fixture(); SignTextTest.Fixture fontFixture = new SignTextTest.Fixture()) {
            var blank=f.bake(value(f.pos,Blocks.standing_sign.getDefaultState(),TileEntitySignRenderer.class,
                    new BakedBlockEntitySnapshot.Sign(false,-1,false,null)),false);
            assertTrue(blank.baked); assertEquals(48,blank.vertices);
            var wall=f.bake(value(f.pos,Blocks.wall_sign.getDefaultState(),TileEntitySignRenderer.class,
                    new BakedBlockEntitySnapshot.Sign(false,-1,false,null)),false);
            assertTrue(wall.baked); assertEquals(24,wall.vertices);
            var editingBlank=f.bake(value(f.pos,Blocks.standing_sign.getDefaultState(),TileEntitySignRenderer.class,
                    new BakedBlockEntitySnapshot.Sign(false,0,false,null)),false);
            assertFalse(editingBlank.baked);assertEquals(0,editingBlank.vertices);
            var renderer=fontFixture.renderer(); var fontRegion=SignTextTest.region();
            SignText layout=SignText.of(new IChatComponent[]{new ChatComponentText("A"),null,null,null},renderer,fontRegion,null);
            assertTrue(layout.bakeable());
            var sign=value(f.pos,Blocks.standing_sign.getDefaultState(),TileEntitySignRenderer.class,
                    new BakedBlockEntitySnapshot.Sign(true,-1,true,layout));
            var baked=f.bake(sign,false);
            assertTrue(baked.baked); assertEquals(52,baked.vertices); assertEquals(4,baked.count(RenderPassConfigurationBuilder.DECAL));
            assertEquals(48,baked.count(RenderPassConfigurationBuilder.UNMIPPED_SOLID));
            assertEquals(0,baked.count(net.minecraft.util.EnumWorldBlockLayer.CUTOUT));
            assertLight(baked.bytes); assertColorsOpaque(baked.bytes);
            SignText legacy=SignText.of(new IChatComponent[]{new ChatComponentText("§cA"),null,null,null},renderer,fontRegion,null);
            var colored=f.bake(value(f.pos,Blocks.standing_sign.getDefaultState(),TileEntitySignRenderer.class,
                    new BakedBlockEntitySnapshot.Sign(true,-1,true,legacy)),false);
            assertEquals(52,colored.vertices); assertTrue("legacy color was lost",hasRedTint(colored.bytes));
            for (var bad : List.of(new BakedBlockEntitySnapshot.Sign(true,0,true,layout),
                    new BakedBlockEntitySnapshot.Sign(true,-1,false,layout),
                    new BakedBlockEntitySnapshot.Sign(true,-1,true,null))) {
                var fallback=f.bake(value(f.pos,Blocks.standing_sign.getDefaultState(),TileEntitySignRenderer.class,bad),false);
                assertFalse(fallback.baked); assertEquals(0,fallback.vertices);
            }
            assertFalse(f.bake(value(f.pos,Blocks.standing_sign.getDefaultState(),TileEntitySignRenderer.class,
                    new BakedBlockEntitySnapshot.Sign(true,-1,true,layout)),false,Map.of(),without(BakedBlockEntities.SIGN)).baked);
            assertEquals(0,f.last.vertices);
        }
    }

    @Test public void bannersEmitOnlyStaticStandAndBarAndPreserveDynamicFallback() throws Exception {
        try (Fixture f = new Fixture()) {
            for (int meta : new int[]{0, 4, 8, 12}) {
                var banner=f.bake(value(f.pos,Blocks.standing_banner.getStateFromMeta(meta),TileEntityBannerRenderer.class,
                        new BakedBlockEntitySnapshot.Banner()),false);
                assertTrue("standing banner static parts meta="+meta,banner.staticOnly);
                assertFalse("standing banner stays dynamic meta="+meta,banner.baked);
                assertEquals(48,banner.vertices);
            }
            for (int meta : new int[]{2, 3, 4, 5}) {
                var wall=f.bake(value(f.pos,Blocks.wall_banner.getStateFromMeta(meta),TileEntityBannerRenderer.class,
                        new BakedBlockEntitySnapshot.Banner()),false);
                assertTrue("wall banner static parts meta="+meta,wall.staticOnly);
                assertFalse("wall banner stays dynamic meta="+meta,wall.baked);
                assertEquals(24,wall.vertices);
            }
            var missing=f.bake(value(f.pos,Blocks.standing_banner.getDefaultState(),TileEntityBannerRenderer.class,
                    new BakedBlockEntitySnapshot.Banner()),false,Map.of(),without(BakedBlockEntities.BANNER));
            assertFalse(missing.baked); assertFalse(missing.staticOnly); assertEquals(0,missing.vertices);
        }
    }

    @Test public void alphaClassificationBoundsClosedHandleUnsupportedAndNativeCleanup() throws Exception {
        try (Fixture f = new Fixture()) {
            BakedTextureRegion translucent=region(.1F,.1F,.25F,.25F,0);
            f.regions.put(BakedBlockEntities.CHEST,translucent);
            var cutout=f.bake(value(f.pos,Blocks.chest.getDefaultState(),TileEntityChestRenderer.class,
                    new BakedBlockEntitySnapshot.Chest(0,0,0,BakedBlockEntitySnapshot.ChestType.NORMAL)),false);
            assertEquals(72,cutout.count(net.minecraft.util.EnumWorldBlockLayer.CUTOUT)); assertBounds(cutout.bytes,0,16);
            assertFalse(f.bake(value(f.pos,Blocks.chest.getDefaultState(),TileEntitySkullRenderer.class,
                    new BakedBlockEntitySnapshot.Skull(0,0,null)),false).baked); assertEquals(0,f.last.vertices);
            assertFalse(f.bake(value(f.pos,Blocks.stone.getDefaultState(),TileEntityChestRenderer.class,
                    new BakedBlockEntitySnapshot.Chest(0,0,0,BakedBlockEntitySnapshot.ChestType.NORMAL)),false).baked);
            var closed=handle(value(f.pos,Blocks.chest.getDefaultState(),TileEntityChestRenderer.class,
                    new BakedBlockEntitySnapshot.Chest(0,0,0,BakedBlockEntitySnapshot.ChestType.NORMAL)),List.of());
            closed.close(); assertThrows(IllegalStateException.class,closed::value);
            assertThrows(IllegalStateException.class,()->f.bake(closed,false,Map.of(),f.regions));
            long before=NativeBuffer.getTotalAllocated(); f.closeBuffers(); assertEquals(before,NativeBuffer.getTotalAllocated());
        }
    }

    private static final class BlockAndType { final IBlockState state; final BakedBlockEntitySnapshot.ChestType type; BlockAndType(IBlockState s,BakedBlockEntitySnapshot.ChestType t){state=s;type=t;} }
    private static BakedBlockEntitySnapshot.Value value(BakedBlockEntitySnapshot.Position pos,IBlockState state,Class<?> renderer,BakedBlockEntitySnapshot.Data data){return new BakedBlockEntitySnapshot.Value(pos,state,renderer,data);}
    private static BakedBlockEntitySnapshot handle(BakedBlockEntitySnapshot.Value value,Collection<SlotSheet.Entry> pins)throws Exception { Constructor<BakedBlockEntitySnapshot> c=BakedBlockEntitySnapshot.class.getDeclaredConstructor(BakedBlockEntitySnapshot.Value.class,Collection.class);c.setAccessible(true);return c.newInstance(value,pins); }
    private static BakedBlockEntitySnapshot.Position position(int x,int y,int z){return new BakedBlockEntitySnapshot.Position(x,y,z);}
    private static Map<String,BakedTextureRegion> without(String key){Map<String,BakedTextureRegion> m=regions();m.remove(key);return m;}
    private static Map<String,BakedTextureRegion> regions(){Map<String,BakedTextureRegion> m=new HashMap<>();for(String k:List.of(BakedBlockEntities.CHEST,BakedBlockEntities.TRAPPED_CHEST,BakedBlockEntities.CHRISTMAS_CHEST,BakedBlockEntities.ENDER_CHEST,BakedBlockEntities.DOUBLE_CHEST,BakedBlockEntities.TRAPPED_DOUBLE_CHEST,BakedBlockEntities.CHRISTMAS_DOUBLE_CHEST,BakedBlockEntities.SKELETON_SKULL,BakedBlockEntities.WITHER_SKULL,BakedBlockEntities.ZOMBIE_SKULL,BakedBlockEntities.CREEPER_SKULL,BakedBlockEntities.SIGN,BakedBlockEntities.BANNER))m.put(k,region(0,0,1,1,255));return m;}
    private static BakedTextureRegion region(float u,float v,float w,float h,int alpha){int[] p=new int[64*64];Arrays.fill(p,(alpha<<24)|0x00ffffff);return new BakedTextureRegion(u,v,w,h,p,64,64);}
    private static SlotSheet.Entry entry(BakedTextureRegion region)throws Exception {Constructor<SlotSheet.Entry> c=SlotSheet.Entry.class.getDeclaredConstructor(ResourceLocation.class,BakedTextureRegion.class,int.class,int.class);c.setAccessible(true);return c.newInstance(new ResourceLocation("test","head"),region,0,0);}
    private static int headRefs(SlotSheet.Entry e)throws Exception {Field f=e.getClass().getDeclaredField("references");f.setAccessible(true);return f.getInt(e);}
    private static void assertBounds(byte[] bytes,float lo,float hi){ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder());assertTrue(b.remaining()>0);for(int i=0;i<bytes.length/24;i++)for(int a=0;a<3;a++){float p=position(b,i*24,a);assertTrue("axis "+a+" vertex "+i+" = "+p,p>=lo&&p<=hi);}}
    private static void assertLight(byte[] bytes){ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder());for(int i=0;i<bytes.length/24;i++)assertEquals("packed sky light",0xf000,b.getInt(i*24+16)>>>16);}
    private static void assertColorsOpaque(byte[] bytes){for(int i=0;i<bytes.length/24;i++)assertEquals(255,bytes[i*24+11]&255);}
    private static boolean hasRedTint(byte[] bytes){for(int i=0;i<bytes.length/24;i++){int at=i*24+8;int red=bytes[at]&255,green=bytes[at+1]&255,blue=bytes[at+2]&255;if(red>green+40&&red>blue+40)return true;}return false;}
    private static boolean allUVsIn(byte[] bytes,BakedTextureRegion r){ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder());for(int i=0;i<bytes.length/24;i++){float u=Short.toUnsignedInt(b.getShort(i*24+12))/32768F,v=Short.toUnsignedInt(b.getShort(i*24+14))/32768F;if(u<r.u()-.0001F||u>r.u()+r.width()+.0001F||v<r.v()-.0001F||v>r.v()+r.height()+.0001F)return false;}return true;}
    private static void assertFirstChestVertex(byte[] bytes,BlockPos blockPos,IBlockState state){var model=new net.minecraft.client.model.ModelChest();var source=model.chestLid.cubeList.get(0).argentum$getFaces()[0].vertexPositions[0].vector3D;int meta=state.getBlock().getMetaFromState(state);var expected=new org.joml.Vector3f((float)source.xCoord,(float)source.yCoord,(float)source.zCoord).mul(.0625F);var transform=new org.joml.Matrix4f().translate(0,1,1).scale(1,-1,-1).translate(.5F,.5F,.5F).rotateY(meta==2?(float)Math.PI:meta==4?(float)(Math.PI/2):meta==5?(float)(-Math.PI/2):0).translate(-.5F,-.5F,-.5F).translate(model.chestLid.rotationPointX*.0625F,model.chestLid.rotationPointY*.0625F,model.chestLid.rotationPointZ*.0625F);transform.transformPosition(expected);expected.add(blockPos.getX()&15,blockPos.getY()&15,blockPos.getZ()&15);ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder());for(int axis=0;axis<3;axis++)assertEquals("vanilla chest model vertex axis "+axis,expected.get(axis),position(b,0,axis),.001F);}
    private static float position(ByteBuffer b,int offset,int axis){int high=Short.toUnsignedInt(b.getShort(offset+axis*2));int low=(Short.toUnsignedInt(b.getShort(offset+6))>>(axis*5))&31;return CompactChunkVertex.decodePosition((high<<5)|low);}
    private static String firstUV(byte[] bytes){if(bytes.length<16)return "empty";ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder());return Short.toUnsignedInt(b.getShort(12))/32768F+","+Short.toUnsignedInt(b.getShort(14))/32768F;}
    private static boolean uvIn(byte[] bytes,BakedTextureRegion r){ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder());for(int i=0;i<bytes.length/24;i++){float u=Short.toUnsignedInt(b.getShort(i*24+12))/32768F,v=Short.toUnsignedInt(b.getShort(i*24+14))/32768F;if(u>=r.u()&&u<=r.u()+r.width()&&v>=r.v()&&v<=r.v()+r.height())return true;}return false;}

    static final class Fixture implements AutoCloseable {
        final BlockPos posBlock=new BlockPos(8,8,8); final BakedBlockEntitySnapshot.Position pos=position(8,8,8);
        final WorldClient world=new WorldClient(null,new WorldSettings(1,WorldSettings.GameType.SURVIVAL,false,false,WorldType.DEFAULT),0,EnumDifficulty.NORMAL,new Profiler());
        final ExtendedBlockStorage storage=new ExtendedBlockStorage(0,true); ChunkRenderContext context;
        final Map<String,BakedTextureRegion> regions=regions(); final List<ChunkBuildBuffers> buffers=new ArrayList<>(); BakeResult last;
        Fixture(){Chunk chunk=((net.minecraft.client.multiplayer.ChunkProviderClient)world.getChunkProvider()).loadChunk(0,0);chunk.getBlockStorageArray()[0]=storage;storage.set(8,8,8,Blocks.chest.getDefaultState());for(int x=0;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++)storage.getSkylightArray().set(x,y,z,15);this.context=prepare();}
        ChunkRenderContext prepare(){ChunkRenderContext c=ChunkRenderContext.prepare(world,new SectionPos(0,0,0),new ClonedChunkSectionCache(world));c.resetCaches(new short[8000],new BiomeColorCache(0));return c;}
        void set(int x,int y,int z,IBlockState state){storage.set(x,y,z,state);}
        void reprepare(){context=prepare();}
        BakeResult bake(BakedBlockEntitySnapshot.Value value,boolean christmas){return bake(value,christmas,Map.of(),regions);}
        BakeResult bake(BakedBlockEntitySnapshot.Value value,boolean christmas,Map<BakedBlockEntitySnapshot.Position,BakedBlockEntitySnapshot.Value> neighbors){return bake(value,christmas,neighbors,regions);}
        BakeResult bake(BakedBlockEntitySnapshot.Value value,boolean christmas,Map<BakedBlockEntitySnapshot.Position,BakedBlockEntitySnapshot.Value> neighbors,Map<String,BakedTextureRegion> textures){try{var handle=handle(value,List.of());return bake(handle,christmas,neighbors,textures);}catch(Exception e){throw new AssertionError(e);}}
        BakeResult bake(BakedBlockEntitySnapshot handle,boolean christmas,Map<BakedBlockEntitySnapshot.Position,BakedBlockEntitySnapshot.Value> neighbors,Map<String,BakedTextureRegion> textures){var config=RenderPassConfigurationBuilder.build(new CompactChunkVertex(),true,0,true);var b=new ChunkBuildBuffers(config);b.init(new PrimitiveBuiltRenderSectionData(),0);buffers.add(b);var outcome=new BlockEntityBaker(textures,christmas).bake(handle,context,neighbors,b);int count=0;Map<Object,Integer> passCounts=new HashMap<>();var cutout=config.getMaterialForRenderType(net.minecraft.util.EnumWorldBlockLayer.CUTOUT);var solid=config.getMaterialForRenderType(RenderPassConfigurationBuilder.UNMIPPED_SOLID);var decal=config.getMaterialForRenderType(RenderPassConfigurationBuilder.DECAL);for(var pass:b.getBuilderPasses()){var mb=b.get(pass).getVertexBuffer(ModelQuadFacing.UNASSIGNED);count+=mb.count();}passCounts.put(net.minecraft.util.EnumWorldBlockLayer.CUTOUT,count(b,cutout));passCounts.put(RenderPassConfigurationBuilder.UNMIPPED_SOLID,count(b,solid));passCounts.put(RenderPassConfigurationBuilder.DECAL,count(b,decal));byte[] bytes=new byte[count*24];int offset=0;for(var pass:b.getBuilderPasses()){var bb=b.get(pass).getVertexBuffer(ModelQuadFacing.UNASSIGNED).slice().duplicate();int n=bb.remaining();bb.get(bytes,offset,n);offset+=n;}last=new BakeResult(outcome==BlockEntityBaker.BakeOutcome.SUPPRESSED,outcome==BlockEntityBaker.BakeOutcome.STATIC_ONLY,count,bytes,passCounts);return last;}
        int count(ChunkBuildBuffers b,org.embeddedt.embeddium.impl.render.chunk.terrain.material.Material material){return b.getBuilderPasses().contains(material.pass)?b.get(material).getVertexBuffer(ModelQuadFacing.UNASSIGNED).count():0;}
        void closeBuffers(){for(var b:buffers)b.destroy();buffers.clear();}
        public void close(){closeBuffers();}
    }
    record BakeResult(boolean baked,boolean staticOnly,int vertices,byte[] bytes,Map<Object,Integer> passes){int count(Object key){return passes.getOrDefault(key,0);}}
}
