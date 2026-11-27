package myau.argentum.render.terrain.compile.pipeline;

import myau.argentum.render.terrain.RenderPassConfigurationBuilder;
import myau.argentum.render.terrain.compile.*;
import myau.argentum.render.terrain.compile.task.ChunkBuilderMeshingTask;
import myau.argentum.world.cloned.*;
import myau.platform.math.Vector3f;
import net.minecraft.block.*;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.multiplayer.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.model.*;
import net.minecraft.init.*;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.*;
import net.minecraft.world.*;
import net.minecraft.world.chunk.*;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import org.embeddedt.embeddium.impl.model.quad.properties.*;
import org.embeddedt.embeddium.impl.render.chunk.*;
import org.embeddedt.embeddium.impl.render.chunk.compile.*;
import org.embeddedt.embeddium.impl.render.chunk.sprite.SpriteTransparencyLevel;
import org.embeddedt.embeddium.impl.render.chunk.vertex.format.impl.CompactChunkVertex;
import org.embeddedt.embeddium.impl.util.position.SectionPos;
import org.embeddedt.embeddium.impl.util.task.CancellationToken;
import org.joml.Vector3d;
import org.junit.*;
import sun.misc.Unsafe;
import java.awt.image.BufferedImage;
import java.nio.*;
import java.util.*;
import static org.junit.Assert.*;

public class CpuMeshingTest {
    @BeforeClass public static void bootstrap() { Bootstrap.register(); }
    static TextureAtlasSprite sprite(int alpha) throws Exception {
        var constructor = TextureAtlasSprite.class.getDeclaredConstructor(String.class);
        constructor.setAccessible(true);
        TextureAtlasSprite sprite = constructor.newInstance("blocks/test");
        BufferedImage image = new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
        for (int y=0;y<16;y++) for(int x=0;x<16;x++) image.setRGB(x,y,((x==0?alpha:255)<<24)|0x88bbdd);
        sprite.loadSprite(new BufferedImage[]{image},null);
        sprite.initSprite(16,16,0,0,false);
        return sprite;
    }
    static BakedQuad quad(EnumFacing face, TextureAtlasSprite sprite, boolean tint, float lo, float hi) {
        return new FaceBakery().makeBakedQuad(new Vector3f(lo,lo,lo),new Vector3f(hi,hi,hi),
            new BlockPartFace(face,tint?0:-1,"test",new BlockFaceUV(new float[]{0,0,16,16},0)),
            sprite,face,ModelRotation.X0_Y0,null,false,true);
    }
    static IBakedModel model(TextureAtlasSprite sprite, boolean tint, boolean empty, float lo, float hi) {
        var faces=new EnumMap<EnumFacing,List<BakedQuad>>(EnumFacing.class);
        for(var face:EnumFacing.values()) faces.put(face,empty?List.of():List.of(quad(face,sprite,tint,lo,hi)));
        return new IBakedModel() {
            public List<BakedQuad> getFaceQuads(EnumFacing f){return faces.get(f);}
            public List<BakedQuad> getGeneralQuads(){return List.of();}
            public boolean isAmbientOcclusion(){return true;}
            public boolean isGui3d(){return true;}
            public boolean isBuiltInRenderer(){return false;}
            public TextureAtlasSprite getParticleTexture(){return sprite;}
            public ItemCameraTransforms getItemCameraTransforms(){return ItemCameraTransforms.DEFAULT;}
        };
    }
    static final class Fixture implements AutoCloseable {
        final WorldClient world = new WorldClient(null,new WorldSettings(1L,WorldSettings.GameType.SURVIVAL,false,false,WorldType.DEFAULT),0,EnumDifficulty.NORMAL,new Profiler());
        final ExtendedBlockStorage storage=new ExtendedBlockStorage(0,true);
        final RenderPassConfiguration<?> passes=RenderPassConfigurationBuilder.build(new CompactChunkVertex(),true,0,true);
        final TextureMap atlas;
        final BlockRendererDispatcher dispatcher;
        final ArgentumChunkBuildContext context;
        Fixture(Block block, TextureAtlasSprite sprite, IBakedModel model, boolean ao) {
            this(block,sprite,model,ao,Map.of());
        }
        Fixture(Block block, TextureAtlasSprite sprite, IBakedModel model, boolean ao, Map<String,myau.argentum.render.blockentity.BakedTextureRegion> tileRegions) {
            atlas=new TextureMap("textures") { @Override public TextureAtlasSprite getAtlasSprite(String name){return sprite;}
                @Override public TextureAtlasSprite argentum$findFromUV(float u,float v){return sprite;}};
            try {
                var field=TextureMap.class.getDeclaredField("mapUploadedSprites");field.setAccessible(true);
                @SuppressWarnings("unchecked") var sprites=(Map<String,TextureAtlasSprite>)field.get(atlas);
                sprites.put("test",sprite);atlas.argentum$buildLookup();
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            Chunk chunk=((ChunkProviderClient)world.getChunkProvider()).loadChunk(0,0);
            chunk.getBlockStorageArray()[0]=storage;
            Arrays.fill(chunk.getBiomeArray(),(byte)net.minecraft.world.biome.BiomeGenBase.forest.biomeID);
            storage.set(4,4,4,block.getDefaultState());
            for(int x=0;x<16;x++)for(int y=0;y<16;y++)for(int z=0;z<16;z++)storage.getSkylightArray().set(x,y,z,15);
            dispatcher=new BlockRendererDispatcher(Map.of(block.getDefaultState(),model),model,atlas,false);
            context=new ArgentumChunkBuildContext(passes,atlas,dispatcher,ao,false,3,true,tileRegions);
        }
        ChunkBuilderMeshingTask task() {
            var snapshot=ChunkRenderContext.prepare(world,new SectionPos(0,0,0),new ClonedChunkSectionCache(world));
            return new ChunkBuilderMeshingTask(new RenderSection(null,0,0,0),snapshot,7,new Vector3d(0,8,0),true);
        }
        ChunkBuilderMeshingTask bakedTileTask(boolean enabled, Map<String,myau.argentum.render.blockentity.BakedTextureRegion> regions) {
            return bakedTileTask(enabled,regions,net.minecraft.client.renderer.tileentity.TileEntitySkullRenderer.class);
        }
        ChunkBuilderMeshingTask bakedTileTask(boolean enabled, Map<String,myau.argentum.render.blockentity.BakedTextureRegion> regions, Class<?> rendererClass) {
            net.minecraft.client.Minecraft client;
            try {
                var unsafeField=Unsafe.class.getDeclaredField("theUnsafe");unsafeField.setAccessible(true);var unsafe=(Unsafe)unsafeField.get(null);
                client=(net.minecraft.client.Minecraft)unsafe.allocateInstance(net.minecraft.client.Minecraft.class);
                var thread=net.minecraft.client.Minecraft.class.getDeclaredField("mcThread");
                unsafe.putObject(client,unsafe.objectFieldOffset(thread),Thread.currentThread());
            } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
            var snapshot=ChunkRenderContext.prepare(world,new SectionPos(0,0,0),new ClonedChunkSectionCache(world));
            return new ChunkBuilderMeshingTask(new RenderSection(null,0,0,0),snapshot,7,new Vector3d(0,8,0),true,tile->false,
                    tile->rendererClass,client,enabled,regions);
        }
        ChunkBuildOutput build(){return task().execute(context,token(-1));}
        public void close(){context.cleanup();}
    }
    static CancellationToken token(int cancelAt) {return new CancellationToken(){int calls;boolean cancelled;
        public boolean isCancelled(){return cancelled||++calls==cancelAt;}public void setCancelled(){cancelled=true;}};}
    static byte[] bytes(ChunkBuildOutput out) {
        var output=new java.io.ByteArrayOutputStream();
        for(var mesh:out.meshes.values()){var b=mesh.vertexBuffer().getDirectBuffer().duplicate();byte[] data=new byte[b.remaining()];b.get(data);output.writeBytes(data);}
        return output.toByteArray();
    }
    static int vertexCount(ChunkBuildOutput out){return bytes(out).length/24;}
    static float position(ByteBuffer b,int offset,int axis) {
        int high=Short.toUnsignedInt(b.getShort(offset+axis*2)); int low=(Short.toUnsignedInt(b.getShort(offset+6))>>(axis*5))&31;
        return CompactChunkVertex.decodePosition((high<<5)|low);
    }
    @Test public void quadMetadataPreservesDataAndTrustsOnlyContainedUVs() throws Exception {
        var sprite=sprite(255);var q=quad(EnumFacing.UP,sprite,true,0,16);
        assertSame(sprite,q.celeritas$getSprite());assertEquals(ModelQuadFacing.POS_Y,q.getNormalFace());
        assertEquals(ModelQuadFacing.POS_Y,q.getLightFace());assertEquals(0,q.getColorIndex());assertEquals(4,q.getVerticesCount());
        assertTrue((q.getFlags()&ModelQuadFlags.IS_TRUSTED_SPRITE)!=0);assertEquals(0,q.getForgeNormal(0));assertEquals(0,q.getLight(0));
        assertEquals(SpriteTransparencyLevel.OPAQUE,q.getTransparencyLevel());
        int[] data=q.getVertexData().clone();data[4]=Float.floatToIntBits(2);var outside=new BakedQuad(data,0,EnumFacing.UP,sprite);
        assertEquals(0,outside.getFlags()&ModelQuadFlags.IS_TRUSTED_SPRITE);
        var late=new BakedQuad(q.getVertexData(),0,EnumFacing.UP);late.getFlags();late.argentum$setSprite(sprite);
        assertTrue((late.getFlags()&ModelQuadFlags.IS_TRUSTED_SPRITE)!=0);
        for(int i=0;i<4;i++){assertEquals(Float.intBitsToFloat(data[i*7]),outside.getX(i),0);assertEquals(q.getTexV(i),outside.getTexV(i),0);}
    }
    @Test public void transparencyAndConservativeFaceCoverage() throws Exception {
        var opaque=sprite(255);var cutout=sprite(0);var translucent=sprite(128);
        assertEquals(SpriteTransparencyLevel.TRANSPARENT,cutout.embeddium$getTransparencyLevel());assertEquals(SpriteTransparencyLevel.TRANSLUCENT,translucent.embeddium$getTransparencyLevel());
        FaceCoverage coverage=new FaceCoverage();var full=model(opaque,false,false,0,16);var inset=model(opaque,false,false,4,12);
        for(var face:EnumFacing.values()){assertTrue(coverage.isHidden(full,full,face));assertFalse(coverage.isHidden(full,inset,face));assertFalse(coverage.isHidden(full,model(cutout,false,false,0,16),face));}
    }
    @Test public void compactSolidGeometryIsSemanticAndRepeatable() throws Exception {
        var sprite=sprite(255);try(var f=new Fixture(Blocks.stone,sprite,model(sprite,false,false,0,16),true)) {
            var first=f.build();byte[] expected=bytes(first);assertEquals(24,vertexCount(first));assertEquals(1,first.meshes.size());
            var b=ByteBuffer.wrap(expected).order(ByteOrder.nativeOrder());
            for(int i=0;i<24;i++){for(int axis=0;axis<3;axis++){float value=position(b,i*24,axis);assertTrue(value==4||value==5);} assertEquals(0xf000,b.getInt(i*24+16)>>>16);}
            first.delete();var second=f.build();assertArrayEquals(expected,bytes(second));second.delete();
        }
    }
    @Test public void solidCutoutAndSortedTranslucentSelectRealPasses() throws Exception {
        Block[] blocks={Blocks.stone,Blocks.tallgrass,Blocks.stained_glass};int[] alpha={255,0,128};
        for(int i=0;i<3;i++){var sprite=sprite(alpha[i]);try(var f=new Fixture(blocks[i],sprite,model(sprite,false,false,0,16),false)) {
            var out=f.build();assertEquals(24,vertexCount(out));var mesh=out.meshes.values().iterator().next();
            if(i==2){assertNotNull(mesh.indexBuffer());assertNotNull(mesh.sortState());assertEquals(36*4,mesh.indexBuffer().getDirectBuffer().remaining());
                var indices=mesh.indexBuffer().getDirectBuffer().order(ByteOrder.nativeOrder());
                var seen=new HashSet<Integer>();
                for(int j=0;j<36;j+=6){int base=indices.getInt(j*4);assertEquals(0,base%4);seen.add(base);
                    assertEquals(base+1,indices.getInt((j+1)*4));assertEquals(base+2,indices.getInt((j+2)*4));
                    assertEquals(base+2,indices.getInt((j+3)*4));assertEquals(base+3,indices.getInt((j+4)*4));assertEquals(base,indices.getInt((j+5)*4));}
                assertEquals(6,seen.size());}
            else assertNull(mesh.indexBuffer());
            assertTrue(out.meshes.containsKey(f.passes.getMaterialForRenderType(blocks[i].getBlockLayer()).pass));out.delete();
        }}
    }
    @Test public void coveredFacesAreRemoved() throws Exception {
        var sprite=sprite(255);try(var f=new Fixture(Blocks.stone,sprite,model(sprite,false,false,0,16),true)) {
            f.storage.set(5,4,4,Blocks.stone.getDefaultState());var out=f.build();assertEquals(40,vertexCount(out));out.delete();
        }
    }
    @Test public void emptyModelProducesNoGeometry() throws Exception {
        var sprite=sprite(255);try(var f=new Fixture(Blocks.stone,sprite,model(sprite,false,true,0,16),true)) {
            var out=f.build();assertTrue(out.meshes.isEmpty());assertFalse(out.info.hasBlockGeometry);out.delete();
        }
    }
    @Test public void fluidHasLitDoubleSidedFacesAndCancellationDiscardsRawData() throws Exception {
        var sprite=sprite(128);try(var f=new Fixture(Blocks.water,sprite,model(sprite,false,false,0,16),true)) {
            var out=f.build();int count=vertexCount(out);assertTrue(count>=24);byte[] expected=bytes(out);
            var b=ByteBuffer.wrap(expected).order(ByteOrder.nativeOrder());for(int i=0;i<count;i++)assertTrue((b.getInt(i*24+16)>>>16)!=0);
            out.delete();assertNull(f.task().execute(f.context,token(6)));var retry=f.build();assertArrayEquals(expected,bytes(retry));retry.delete();
        }
    }
    @Test public void cancellationClearsEncodedGeometryAndAllowsReuse() throws Exception {
        var sprite=sprite(255);try(var f=new Fixture(Blocks.stone,sprite,model(sprite,false,false,0,16),true)) {
            var before=f.build();byte[] expected=bytes(before);before.delete();assertNull(f.task().execute(f.context,token(6)));
            var after=f.build();assertArrayEquals(expected,bytes(after));after.delete();
        }
    }
    @Test public void biomeTintAndOffsetReachEncodedVertices() throws Exception {
        var sprite=sprite(0);try(var f=new Fixture(Blocks.tallgrass,sprite,model(sprite,true,false,0,16),true)) {
            var out=f.build();var b=ByteBuffer.wrap(bytes(out)).order(ByteOrder.nativeOrder());
            assertNotEquals(-1,b.getInt(8));assertNotEquals(4,position(b,0,0),0.00001);out.delete();
        }
    }
    @Test public void aoDarkensOccludedCornerButEmissiveUsesFlatLight() throws Exception {
        var sprite=sprite(255);byte[][] geometry=new byte[3][];
        for(int mode=0;mode<3;mode++){Block block=mode==2?Blocks.glowstone:Blocks.stone;
            try(var f=new Fixture(block,sprite,model(sprite,false,false,0,16),mode!=1)){
                f.storage.set(3,5,4,Blocks.stone.getDefaultState());f.storage.set(4,5,3,Blocks.stone.getDefaultState());
                var out=f.build();geometry[mode]=bytes(out);out.delete();
            }}
        assertFalse(Arrays.equals(geometry[0],geometry[1]));assertFalse(Arrays.equals(geometry[0],geometry[2]));
    }
    @Test public void rawBufferAppendAndGrowthPreserveVertices() {
        var buffer=new WorldRenderer(8);buffer.begin(7,DefaultVertexFormats.BLOCK);
        int[] quad=new int[28];quad[0]=Float.floatToIntBits(2);quad[1]=Float.floatToIntBits(3);
        buffer.argentum$appendVertices(quad,28);buffer.argentum$appendTranslated(quad,5,7);
        assertEquals(8,buffer.getVertexCount());assertEquals(7,Float.intBitsToFloat(buffer.argentum$rawIntBuffer().get(28)),0);
        assertEquals(10,Float.intBitsToFloat(buffer.argentum$rawIntBuffer().get(29)),0);buffer.finishDrawing();buffer.reset();
    }

    @Test public void atlasLookupAndSpriteOptimizationUseCapturedGeneration() throws Exception {
        var opaque=sprite(255);var partial=sprite(128);var atlas=new TextureMap("textures");
        var field=TextureMap.class.getDeclaredField("mapUploadedSprites");field.setAccessible(true);
        @SuppressWarnings("unchecked") var sprites=(Map<String,TextureAtlasSprite>)field.get(atlas);
        sprites.put("test",opaque);atlas.argentum$buildLookup();assertSame(opaque,atlas.argentum$findFromUV(.5f,.5f));
        var generation=atlas.argentum$snapshotLookup();sprites.put("test",partial);atlas.argentum$buildLookup();
        assertSame(opaque,generation.find(.5f,.5f));assertSame(partial,atlas.argentum$findFromUV(.5f,.5f));
        try(var f=new Fixture(Blocks.stained_glass,opaque,model(opaque,false,false,0,16),true)) {
            assertSame(f.passes.defaultCutoutMippedMaterial(),f.context.selectMaterial(f.passes.defaultTranslucentMaterial(),opaque));
            assertSame(f.passes.defaultSolidMaterial(),f.context.selectMaterial(f.passes.defaultCutoutMippedMaterial(),opaque));
            assertSame(f.passes.defaultTranslucentMaterial(),f.context.selectMaterial(f.passes.defaultTranslucentMaterial(),partial));
            var out=f.build();assertTrue(out.meshes.containsKey(f.passes.defaultCutoutMippedMaterial().pass));out.delete();
        }
    }
    @Test public void tileMembershipSurvivesWithoutWorkerTileAccess() throws Exception {
        var sprite=sprite(255);try(var f=new Fixture(Blocks.chest,sprite,model(sprite,false,true,0,16),true)) {
            var chunk=f.world.getChunkFromChunkCoords(0,0);var pos=new BlockPos(4,4,4);
            var tile=new net.minecraft.tileentity.TileEntityChest();chunk.addTileEntity(pos,tile);
            var task=f.task();chunk.getTileEntityMap().clear();var out=task.execute(f.context,token(-1));
            assertSame(tile,((PrimitiveBuiltRenderSectionData)out.info).culledBlockEntities.get(0));assertEquals(pos,tile.getPos());out.delete();
        }
    }
    @Test public void skullTerrainBakeAddsGeometryAndSuppressesOnlyItsSuccessfulDynamicReference() throws Exception {
        long nativeBefore=org.embeddedt.embeddium.impl.common.util.NativeBuffer.getTotalAllocated();
        var sprite=sprite(255);
        var region=new myau.argentum.render.blockentity.BakedTextureRegion(.1f,.1f,.25f,.25f,new int[64*16],64,16);
        var regions=Map.of(myau.argentum.render.blockentity.BakedBlockEntities.SKELETON_SKULL,region,
                myau.argentum.render.blockentity.BakedBlockEntities.WITHER_SKULL,region,
                myau.argentum.render.blockentity.BakedBlockEntities.ZOMBIE_SKULL,region,
                myau.argentum.render.blockentity.BakedBlockEntities.CREEPER_SKULL,region);
        try(var f=new Fixture(Blocks.skull,sprite,model(sprite,false,true,0,16),true,regions)) {
            var chunk=f.world.getChunkFromChunkCoords(0,0);var pos=new BlockPos(4,4,4);
            f.storage.set(4,4,4,Blocks.skull.getDefaultState());
            var tile=new net.minecraft.tileentity.TileEntitySkull();tile.setType(1);chunk.addTileEntity(pos,tile);
            var task=f.bakedTileTask(true,regions);
            var jobs=ChunkBuilderMeshingTask.class.getDeclaredField("blockEntityJobs");jobs.setAccessible(true);assertEquals(1,((List<?>)jobs.get(task)).size());
            var out=task.execute(f.context,token(-1));
            assertNotNull(out);assertFalse(((PrimitiveBuiltRenderSectionData)out.info).culledBlockEntities.contains(tile));assertTrue(vertexCount(out)>0);
            out.delete();
        }
        assertEquals(nativeBefore,org.embeddedt.embeddium.impl.common.util.NativeBuffer.getTotalAllocated());
    }
    @Test public void disabledMissingRegionAndCustomSkullsKeepDynamicFallback() throws Exception {
        var sprite=sprite(255);
        var region=new myau.argentum.render.blockentity.BakedTextureRegion(.1f,.1f,.25f,.25f,new int[64*16],64,16);
        var regions=Map.of(myau.argentum.render.blockentity.BakedBlockEntities.SKELETON_SKULL,region,
                myau.argentum.render.blockentity.BakedBlockEntities.WITHER_SKULL,region,
                myau.argentum.render.blockentity.BakedBlockEntities.ZOMBIE_SKULL,region,
                myau.argentum.render.blockentity.BakedBlockEntities.CREEPER_SKULL,region);
        for (int mode=0;mode<5;mode++) try(var f=new Fixture(Blocks.skull,sprite,model(sprite,false,true,0,16),true,mode==1?Map.of():regions)) {
            var chunk=f.world.getChunkFromChunkCoords(0,0);var pos=new BlockPos(4,4,4);
            f.storage.set(4,4,4,Blocks.skull.getDefaultState());
            net.minecraft.tileentity.TileEntitySkull tile=mode==2?new CustomSkull():new net.minecraft.tileentity.TileEntitySkull();tile.setType(mode==4?3:1);chunk.addTileEntity(pos,tile);
            var renderer=mode==3?CustomSkullRenderer.class:net.minecraft.client.renderer.tileentity.TileEntitySkullRenderer.class;
            var out=f.bakedTileTask(mode!=0,mode==1?Map.of():regions,renderer).execute(f.context,token(-1));
            assertTrue(((PrimitiveBuiltRenderSectionData)out.info).culledBlockEntities.contains(tile));assertEquals(0,vertexCount(out));out.delete();
        }
    }
    @Test public void closedEnderChestUsesCapturedStateAndRemovesOnlyItsDynamicMembership() throws Exception {
        long nativeBefore=org.embeddedt.embeddium.impl.common.util.NativeBuffer.getTotalAllocated();
        var sprite=sprite(255);
        var region=new myau.argentum.render.blockentity.BakedTextureRegion(.2f,.3f,.25f,.25f,new int[64*64],64,64);
        var regions=Map.of(myau.argentum.render.blockentity.BakedBlockEntities.ENDER_CHEST,region);
        try(var f=new Fixture(Blocks.ender_chest,sprite,model(sprite,false,true,0,16),true,regions)) {
            var chunk=f.world.getChunkFromChunkCoords(0,0);
            var closedPos=new BlockPos(4,4,4);var movingPos=new BlockPos(5,4,4);
            f.storage.set(5,4,4,Blocks.ender_chest.getDefaultState());
            var closed=new net.minecraft.tileentity.TileEntityEnderChest();
            var moving=new net.minecraft.tileentity.TileEntityEnderChest();moving.lidAngle=.25F;
            chunk.addTileEntity(closedPos,closed);chunk.addTileEntity(movingPos,moving);
            var task=f.bakedTileTask(true,regions,net.minecraft.client.renderer.tileentity.TileEntityEnderChestRenderer.class);
            var jobs=ChunkBuilderMeshingTask.class.getDeclaredField("blockEntityJobs");jobs.setAccessible(true);assertEquals(2,((List<?>)jobs.get(task)).size());
            closed.lidAngle=.8F;closed.prevLidAngle=.7F;closed.numPlayersUsing=2; // worker output must use the frozen closed value
            var out=task.execute(f.context,token(-1));
            var data=(PrimitiveBuiltRenderSectionData)out.info;
            assertEquals(List.of(moving),data.culledBlockEntities);
            assertEquals(72,vertexCount(out));assertTrue(bytes(out).length>0);
            out.delete();
        }
        assertEquals(nativeBefore,org.embeddedt.embeddium.impl.common.util.NativeBuffer.getTotalAllocated());
    }
    @Test public void chestTerrainBakeDispatchesJobsAndSuppressesDynamicReference() throws Exception {
        var sprite=sprite(255);
        var region=new myau.argentum.render.blockentity.BakedTextureRegion(.1f,.1f,.25f,.25f,new int[64*16],64,16);
        var regions=Map.of(myau.argentum.render.blockentity.BakedBlockEntities.CHEST,region,
                myau.argentum.render.blockentity.BakedBlockEntities.TRAPPED_CHEST,region,
                myau.argentum.render.blockentity.BakedBlockEntities.DOUBLE_CHEST,region,
                myau.argentum.render.blockentity.BakedBlockEntities.TRAPPED_DOUBLE_CHEST,region,
                myau.argentum.render.blockentity.BakedBlockEntities.CHRISTMAS_CHEST,region,
                myau.argentum.render.blockentity.BakedBlockEntities.CHRISTMAS_DOUBLE_CHEST,region);
        try(var f=new Fixture(Blocks.chest,sprite,model(sprite,false,true,0,16),true,regions)) {
            var chunk=f.world.getChunkFromChunkCoords(0,0);var pos=new BlockPos(4,4,4);
            f.storage.set(4,4,4,Blocks.chest.getDefaultState());
            var tile=new net.minecraft.tileentity.TileEntityChest();chunk.addTileEntity(pos,tile);
            var task=f.bakedTileTask(true,regions,net.minecraft.client.renderer.tileentity.TileEntityChestRenderer.class);
            var jobs=ChunkBuilderMeshingTask.class.getDeclaredField("blockEntityJobs");jobs.setAccessible(true);assertEquals(1,((List<?>)jobs.get(task)).size());
            var out=task.execute(f.context,token(-1));
            var data=(PrimitiveBuiltRenderSectionData)out.info;
            assertFalse(data.culledBlockEntities.contains(tile));assertTrue(vertexCount(out)>0);
            out.delete();
        }
    }
    @Test public void chestPairTerrainBakeDispatchesBothAndSuppressesOnlyDynamicMembership() throws Exception {
        var sprite=sprite(255);
        var region=new myau.argentum.render.blockentity.BakedTextureRegion(.1f,.1f,.25f,.25f,new int[64*16],64,16);
        var regions=Map.of(myau.argentum.render.blockentity.BakedBlockEntities.CHEST,region,
                myau.argentum.render.blockentity.BakedBlockEntities.DOUBLE_CHEST,region,
                myau.argentum.render.blockentity.BakedBlockEntities.TRAPPED_DOUBLE_CHEST,region);
        try(var f=new Fixture(Blocks.chest,sprite,model(sprite,false,true,0,16),true,regions)) {
            var chunk=f.world.getChunkFromChunkCoords(0,0);
            var west=new BlockPos(4,4,4);var east=new BlockPos(5,4,4);
            f.storage.set(west.getX(),west.getY(),west.getZ(),Blocks.chest.getDefaultState());
            f.storage.set(east.getX(),east.getY(),east.getZ(),Blocks.chest.getDefaultState());
            var westTile=new net.minecraft.tileentity.TileEntityChest();var eastTile=new net.minecraft.tileentity.TileEntityChest();
            chunk.addTileEntity(west,westTile);chunk.addTileEntity(east,eastTile);
            var task=f.bakedTileTask(true,regions,net.minecraft.client.renderer.tileentity.TileEntityChestRenderer.class);
            var jobs=ChunkBuilderMeshingTask.class.getDeclaredField("blockEntityJobs");jobs.setAccessible(true);assertEquals(2,((List<?>)jobs.get(task)).size());
            var out=task.execute(f.context,token(-1));
            var data=(PrimitiveBuiltRenderSectionData)out.info;
            assertFalse(data.culledBlockEntities.contains(westTile));assertFalse(data.culledBlockEntities.contains(eastTile));
            assertTrue(vertexCount(out)>0);
            out.delete();
        }
    }
    @Test public void signTerrainBakeDispatchesJobsAndSuppressesDynamicReference() throws Exception {
        var sprite=sprite(255);
        var region=new myau.argentum.render.blockentity.BakedTextureRegion(.1f,.1f,.25f,.25f,new int[64*16],64,16);
        var regions=Map.of(myau.argentum.render.blockentity.BakedBlockEntities.SIGN,region);
        try(var f=new Fixture(Blocks.standing_sign,sprite,model(sprite,false,true,0,16),true,regions)) {
            var chunk=f.world.getChunkFromChunkCoords(0,0);var pos=new BlockPos(4,4,4);
            f.storage.set(4,4,4,Blocks.standing_sign.getDefaultState());
            var tile=new net.minecraft.tileentity.TileEntitySign();chunk.addTileEntity(pos,tile);
            var task=f.bakedTileTask(true,regions,net.minecraft.client.renderer.tileentity.TileEntitySignRenderer.class);
            var jobs=ChunkBuilderMeshingTask.class.getDeclaredField("blockEntityJobs");jobs.setAccessible(true);assertEquals(1,((List<?>)jobs.get(task)).size());
            var out=task.execute(f.context,token(-1));
            var data=(PrimitiveBuiltRenderSectionData)out.info;
            assertFalse(data.culledBlockEntities.contains(tile));assertTrue(vertexCount(out)>0);
            out.delete();
        }
    }
    @Test public void bannerTerrainBakeDispatchesJobs() throws Exception {
        var sprite=sprite(255);
        var region=new myau.argentum.render.blockentity.BakedTextureRegion(.1f,.1f,.25f,.25f,new int[64*16],64,16);
        var regions=Map.of(myau.argentum.render.blockentity.BakedBlockEntities.BANNER,region);
        try(var f=new Fixture(Blocks.standing_banner,sprite,model(sprite,false,true,0,16),true,regions)) {
            var chunk=f.world.getChunkFromChunkCoords(0,0);var pos=new BlockPos(4,4,4);
            f.storage.set(4,4,4,Blocks.standing_banner.getDefaultState());
            chunk.addTileEntity(pos,new net.minecraft.tileentity.TileEntityBanner());
            var task=f.bakedTileTask(true,regions,net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer.class);
            var jobs=ChunkBuilderMeshingTask.class.getDeclaredField("blockEntityJobs");jobs.setAccessible(true);assertEquals(1,((List<?>)jobs.get(task)).size());
        }
    }
    @Test public void disabledOpenCustomAndMissingEnderChestCasesKeepNativeFallback() throws Exception {
        var sprite=sprite(255);
        var region=new myau.argentum.render.blockentity.BakedTextureRegion(.1f,.1f,.25f,.25f,new int[64*64],64,64);
        var regions=Map.of(myau.argentum.render.blockentity.BakedBlockEntities.ENDER_CHEST,region);
        for(int mode=0;mode<6;mode++)try(var f=new Fixture(Blocks.ender_chest,sprite,model(sprite,false,true,0,16),true,mode==5?Map.of():regions)){
            var pos=new BlockPos(4,4,4);
            net.minecraft.tileentity.TileEntityEnderChest tile=mode==3?new CustomEnderChest():new net.minecraft.tileentity.TileEntityEnderChest();
            if(mode==1)tile.lidAngle=.2F;
            if(mode==2)tile.prevLidAngle=.2F;
            f.world.getChunkFromChunkCoords(0,0).addTileEntity(pos,tile);
            Class<?> renderer=mode==4?CustomEnderChestRenderer.class:net.minecraft.client.renderer.tileentity.TileEntityEnderChestRenderer.class;
            var out=f.bakedTileTask(mode!=0,mode==5?Map.of():regions,renderer).execute(f.context,token(-1));
            assertEquals(List.of(tile),((PrimitiveBuiltRenderSectionData)out.info).culledBlockEntities);assertEquals(0,vertexCount(out));out.delete();
        }
    }
    @Test public void cancelledEnderChestBakeReleasesNativeBuffers() throws Exception {
        long nativeBefore=org.embeddedt.embeddium.impl.common.util.NativeBuffer.getTotalAllocated();
        var sprite=sprite(255);var region=new myau.argentum.render.blockentity.BakedTextureRegion(.1f,.1f,.25f,.25f,new int[64*64],64,64);
        var regions=Map.of(myau.argentum.render.blockentity.BakedBlockEntities.ENDER_CHEST,region);
        try(var f=new Fixture(Blocks.ender_chest,sprite,model(sprite,false,true,0,16),true,regions)){
            f.world.getChunkFromChunkCoords(0,0).addTileEntity(new BlockPos(4,4,4),new net.minecraft.tileentity.TileEntityEnderChest());
            var out=f.bakedTileTask(true,regions,net.minecraft.client.renderer.tileentity.TileEntityEnderChestRenderer.class).execute(f.context,token(1));
            assertNull(out);
        }
        assertEquals(nativeBefore,org.embeddedt.embeddium.impl.common.util.NativeBuffer.getTotalAllocated());
    }
    @Test public void bannerStaticPartsKeepDynamicMembershipAndInstalledSuppression() throws Exception {
        var sprite=sprite(255);var region=new myau.argentum.render.blockentity.BakedTextureRegion(0,0,1,1,new int[64*64],64,64);
        var regions=Map.of(myau.argentum.render.blockentity.BakedBlockEntities.BANNER,region);
        try(var f=new Fixture(Blocks.standing_banner,sprite,model(sprite,false,true,0,16),true,regions)) {
            var chunk=f.world.getChunkFromChunkCoords(0,0);var pos=new BlockPos(4,4,4);
            f.storage.set(4,4,4,Blocks.standing_banner.getDefaultState());
            var tile=new net.minecraft.tileentity.TileEntityBanner();chunk.addTileEntity(pos,tile);
            var out=f.bakedTileTask(true,regions,net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer.class).execute(f.context,token(-1));
            assertNotNull(out);var data=(PrimitiveBuiltRenderSectionData)out.info;
            assertTrue("banner remains in dynamic membership",data.culledBlockEntities.contains(tile));
            assertTrue("static banner parts recorded",data.hasStaticBanner(tile));
            assertTrue(vertexCount(out)>0);
            assertFalse("queued data does not suppress",myau.argentum.render.blockentity.BannerBaking.suppresses(tile));
            data.adopt();var previous=myau.argentum.render.blockentity.BannerBaking.enterWorldRender(tile);
            try { assertTrue("installed data suppresses post and bar",myau.argentum.render.blockentity.BannerBaking.suppresses(tile)); }
            finally { myau.argentum.render.blockentity.BannerBaking.leaveWorldRender(previous); }
            assertFalse("direct renderer calls keep full native geometry",myau.argentum.render.blockentity.BannerBaking.suppresses(tile));
            out.delete();data.close();
            assertFalse("retirement clears suppression",myau.argentum.render.blockentity.BannerBaking.suppresses(tile));
        }
    }
    @Test public void bannerMissingResourceDisabledAndCustomTypesKeepFullNativeFallback() throws Exception {
        var sprite=sprite(255);var region=new myau.argentum.render.blockentity.BakedTextureRegion(0,0,1,1,new int[64*64],64,64);
        var regions=Map.of(myau.argentum.render.blockentity.BakedBlockEntities.BANNER,region);
        try(var f=new Fixture(Blocks.standing_banner,sprite,model(sprite,false,true,0,16),true,regions)) {
            var chunk=f.world.getChunkFromChunkCoords(0,0);var pos=new BlockPos(4,4,4);
            f.storage.set(4,4,4,Blocks.standing_banner.getDefaultState());
            var tile=new net.minecraft.tileentity.TileEntityBanner();chunk.addTileEntity(pos,tile);
            var missing=f.bakedTileTask(true,Map.of(),net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer.class).execute(f.context,token(-1));
            var missingData=(PrimitiveBuiltRenderSectionData)missing.info;
            assertTrue(missingData.culledBlockEntities.contains(tile));assertFalse(missingData.hasStaticBanner(tile));assertEquals(0,vertexCount(missing));missing.delete();
            var disabled=f.bakedTileTask(false,regions,net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer.class).execute(f.context,token(-1));
            var disabledData=(PrimitiveBuiltRenderSectionData)disabled.info;
            assertTrue(disabledData.culledBlockEntities.contains(tile));assertFalse(disabledData.hasStaticBanner(tile));assertEquals(0,vertexCount(disabled));disabled.delete();
            chunk.removeTileEntity(pos);var custom=new CustomBanner();chunk.addTileEntity(pos,custom);
            var customOut=f.bakedTileTask(true,regions,CustomBannerRenderer.class).execute(f.context,token(-1));
            var customData=(PrimitiveBuiltRenderSectionData)customOut.info;
            assertTrue(customData.culledBlockEntities.contains(custom));assertFalse(customData.hasStaticBanner(custom));assertEquals(0,vertexCount(customOut));customOut.delete();
        }
    }

    @Test public void bannerTerrainBakeEmitsExactStandingAndWallStaticParts() throws Exception {
        var sprite=sprite(255);var region=new myau.argentum.render.blockentity.BakedTextureRegion(0,0,1,1,new int[64*64],64,64);
        var regions=Map.of(myau.argentum.render.blockentity.BakedBlockEntities.BANNER,region);
        Block[] blocks={Blocks.standing_banner,Blocks.wall_banner};int[] expected={48,24};
        for(int i=0;i<blocks.length;i++)try(var f=new Fixture(blocks[i],sprite,model(sprite,false,true,0,16),true,regions)) {
            var chunk=f.world.getChunkFromChunkCoords(0,0);var pos=new BlockPos(4,4,4);
            f.storage.set(4,4,4,blocks[i].getDefaultState());
            var tile=new net.minecraft.tileentity.TileEntityBanner();chunk.addTileEntity(pos,tile);
            var task=f.bakedTileTask(true,regions,net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer.class);
            var jobs=ChunkBuilderMeshingTask.class.getDeclaredField("blockEntityJobs");jobs.setAccessible(true);assertEquals(1,((List<?>)jobs.get(task)).size());
            var out=task.execute(f.context,token(-1));assertNotNull(out);
            var data=(PrimitiveBuiltRenderSectionData)out.info;
            assertEquals(blocks[i].getUnlocalizedName()+" static vertices",expected[i],vertexCount(out));
            assertTrue("cloth keeps its dynamic membership",data.culledBlockEntities.contains(tile));
            assertTrue("static parts are recorded for adoption",data.hasStaticBanner(tile));
            assertFalse("queued output must not register suppression",inWorldPass(tile));
            data.adopt();
            assertTrue("installed output suppresses inside the owned world pass",inWorldPass(tile));
            out.delete();
            assertTrue("output deletion keeps installed metadata",data.hasStaticBanner(tile));
            assertTrue("output deletion keeps installed suppression until retirement",inWorldPass(tile));
            data.close();
            assertFalse("retirement clears installed suppression",inWorldPass(tile));
            assertFalse(myau.argentum.render.blockentity.BannerBaking.suppresses(tile));
        }
    }
    @Test public void bannerTerrainBakeFallbackModesEmitNoStaticGeometry() throws Exception {
        var sprite=sprite(255);var region=new myau.argentum.render.blockentity.BakedTextureRegion(0,0,1,1,new int[64*64],64,64);
        var regions=Map.of(myau.argentum.render.blockentity.BakedBlockEntities.BANNER,region);
        var withoutBanner=new HashMap<>(regions);withoutBanner.remove(myau.argentum.render.blockentity.BakedBlockEntities.BANNER);
        withoutBanner.put(myau.argentum.render.blockentity.BakedBlockEntities.SIGN,region);
        for(int mode=0;mode<4;mode++)try(var f=new Fixture(Blocks.standing_banner,sprite,model(sprite,false,true,0,16),true,mode==1?withoutBanner:regions)) {
            var chunk=f.world.getChunkFromChunkCoords(0,0);var pos=new BlockPos(4,4,4);
            net.minecraft.tileentity.TileEntityBanner tile=mode==2?new CustomBanner():new net.minecraft.tileentity.TileEntityBanner();
            chunk.addTileEntity(pos,tile);
            Class<?> renderer=mode==3?CustomBannerRenderer.class:net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer.class;
            var task=f.bakedTileTask(mode!=0,mode==1?withoutBanner:regions,renderer);
            var jobs=ChunkBuilderMeshingTask.class.getDeclaredField("blockEntityJobs");jobs.setAccessible(true);assertEquals("mode "+mode,mode==1?1:0,((List<?>)jobs.get(task)).size());
            var out=task.execute(f.context,token(-1));
            var data=(PrimitiveBuiltRenderSectionData)out.info;
            assertTrue("mode "+mode+" keeps dynamic membership",data.culledBlockEntities.contains(tile));
            assertFalse("mode "+mode+" records no static parts",data.hasStaticBanner(tile));
            assertEquals("mode "+mode+" emits no static geometry",0,vertexCount(out));
            data.adopt();assertFalse("mode "+mode+" never suppresses",inWorldPass(tile));
            out.delete();data.close();
        }
    }
    @Test public void cancelledBannerTerrainBakeDiscardsStaticPartsAndBalancesBuffers() throws Exception {
        long nativeBefore=org.embeddedt.embeddium.impl.common.util.NativeBuffer.getTotalAllocated();
        var sprite=sprite(255);var region=new myau.argentum.render.blockentity.BakedTextureRegion(0,0,1,1,new int[64*64],64,64);
        var regions=Map.of(myau.argentum.render.blockentity.BakedBlockEntities.BANNER,region);
        try(var f=new Fixture(Blocks.standing_banner,sprite,model(sprite,false,true,0,16),true,regions)) {
            var chunk=f.world.getChunkFromChunkCoords(0,0);var pos=new BlockPos(4,4,4);
            f.storage.set(4,4,4,Blocks.standing_banner.getDefaultState());
            var tile=new net.minecraft.tileentity.TileEntityBanner();chunk.addTileEntity(pos,tile);
            var task=f.bakedTileTask(true,regions,net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer.class);
            var jobs=ChunkBuilderMeshingTask.class.getDeclaredField("blockEntityJobs");jobs.setAccessible(true);assertEquals(1,((List<?>)jobs.get(task)).size());
            assertNull("cancelled build publishes no output",task.execute(f.context,token(1)));
            assertFalse("discarded static parts never install suppression",inWorldPass(tile));
            var retry=f.bakedTileTask(true,regions,net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer.class).execute(f.context,token(-1));
            assertNotNull(retry);assertEquals(48,vertexCount(retry));
            var data=(PrimitiveBuiltRenderSectionData)retry.info;data.adopt();
            assertTrue("a later successful build still adopts",inWorldPass(tile));
            retry.delete();data.close();assertFalse("retirement clears suppression",inWorldPass(tile));
            var ownership=new myau.argentum.render.terrain.TerrainBuildOwnership();
            var queued=ownership.own(f.bakedTileTask(true,regions,net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer.class).execute(f.context,token(-1)));
            assertNotNull(queued);ownership.retire();ownership.discard();ownership.discard();
            assertEquals(0,ownership.pendingCount());assertFalse("discarded static parts never register",inWorldPass(tile));
        }
        assertEquals(nativeBefore,org.embeddedt.embeddium.impl.common.util.NativeBuffer.getTotalAllocated());
    }
    @Test public void skullHeadReferencesFollowOutputOwnershipAndCancellation() throws Exception {
        long nativeBefore=org.embeddedt.embeddium.impl.common.util.NativeBuffer.getTotalAllocated();
        var sprite=sprite(255);
        var region=new myau.argentum.render.blockentity.BakedTextureRegion(.1f,.1f,.25f,.25f,new int[64*16],64,16);
        var regions=Map.of(myau.argentum.render.blockentity.BakedBlockEntities.SKELETON_SKULL,region);
        try(var f=new Fixture(Blocks.skull,sprite,model(sprite,false,true,0,16),true,regions)) {
            var chunk=f.world.getChunkFromChunkCoords(0,0);var pos=new BlockPos(4,4,4);
            f.storage.set(4,4,4,Blocks.skull.getDefaultState());
            var tile=new net.minecraft.tileentity.TileEntitySkull();tile.setType(3);
            var head=playerHeadEntry(region);tile.argentum$setBakedHead(head);chunk.addTileEntity(pos,tile);
            var queued=f.bakedTileTask(true,regions);assertEquals(0,headReferences(head));
            var cancelled=queued.execute(f.context,token(1));assertNull(cancelled);assertEquals(0,headReferences(head));
            var first=f.bakedTileTask(true,regions).execute(f.context,token(-1));
            var generation=new myau.argentum.render.terrain.TerrainBuildOwnership();
            var second=generation.own(f.bakedTileTask(true,regions).execute(f.context,token(-1)));
            assertNotNull(first);assertNotNull(second);assertEquals(2,headReferences(head));
            assertTrue(((PrimitiveBuiltRenderSectionData)first.info).equals(second.info));
            var installed=(PrimitiveBuiltRenderSectionData)first.info;installed.adopt();
            generation.retire();generation.discard();generation.discard();assertEquals(0,generation.pendingCount());assertEquals(1,headReferences(head));
            first.delete();assertEquals("output deletion preserves installed mesh pins",1,headReferences(head));
            installed.close();installed.close();assertEquals(0,headReferences(head));
        }
        assertEquals(nativeBefore,org.embeddedt.embeddium.impl.common.util.NativeBuffer.getTotalAllocated());
    }
    @Test public void unavailableQueuedHeadKeepsNativeMembershipAndRequestsClientRetry() throws Exception {
        var sprite=sprite(255);var region=new myau.argentum.render.blockentity.BakedTextureRegion(.1f,.1f,.25f,.25f,new int[64*16],64,16);
        var regions=Map.of(myau.argentum.render.blockentity.BakedBlockEntities.SKELETON_SKULL,region);
        try(var f=new Fixture(Blocks.skull,sprite,model(sprite,false,true,0,16),true,regions)) {
            var chunk=f.world.getChunkFromChunkCoords(0,0);var pos=new BlockPos(4,4,4);f.storage.set(4,4,4,Blocks.skull.getDefaultState());
            var tile=new net.minecraft.tileentity.TileEntitySkull();tile.setType(3);var head=playerHeadEntry(region);tile.argentum$setBakedHead(head);chunk.addTileEntity(pos,tile);
            var task=f.bakedTileTask(true,regions);assertEquals(0,headReferences(head));
            var jobs=ChunkBuilderMeshingTask.class.getDeclaredField("blockEntityJobs");jobs.setAccessible(true);assertEquals(1,((List<?>)jobs.get(task)).size());
            var evicted=myau.argentum.render.blockentity.SlotSheet.Entry.class.getDeclaredField("evicted");evicted.setAccessible(true);evicted.setBoolean(head,true);
            var out=task.execute(f.context,token(-1));var data=(PrimitiveBuiltRenderSectionData)out.info;
            assertTrue(data.culledBlockEntities.contains(tile));assertTrue(data.needsBlockEntityRetry());assertEquals(0,headReferences(head));out.delete();
        }
    }
    @Test public void skullBakeExceptionReleasesWorkerRetainBeforeOutputPublication() throws Exception {
        var sprite=sprite(255);var region=new myau.argentum.render.blockentity.BakedTextureRegion(.1f,.1f,.25f,.25f,new int[64*16],64,16);
        var regions=Map.of(myau.argentum.render.blockentity.BakedBlockEntities.SKELETON_SKULL,region);
        try(var f=new Fixture(Blocks.skull,sprite,model(sprite,false,true,0,16),true,regions)) {
            var chunk=f.world.getChunkFromChunkCoords(0,0);var pos=new BlockPos(4,4,4);f.storage.set(4,4,4,Blocks.skull.getDefaultState());
            var tile=new net.minecraft.tileentity.TileEntitySkull();tile.setType(3);var head=playerHeadEntry(region);tile.argentum$setBakedHead(head);chunk.addTileEntity(pos,tile);
            var task=f.bakedTileTask(true,regions);
            var failing=new ArgentumChunkBuildContext(f.passes,f.atlas,f.dispatcher,true,false,3,true,regions) {
                @Override public myau.argentum.render.blockentity.BlockEntityBaker.BakeOutcome bakeBlockEntity(myau.argentum.render.blockentity.BakedBlockEntitySnapshot snapshot,ChunkRenderContext world,ChunkBuildBuffers buffers,java.util.Map<myau.argentum.render.blockentity.BakedBlockEntitySnapshot.Position,myau.argentum.render.blockentity.BakedBlockEntitySnapshot.Value> neighbors) {
                    throw new IllegalStateException("bake failure");
                }
            };
            try { task.execute(failing,token(-1));fail("expected injected CPU failure"); }
            catch(IllegalStateException expected){assertEquals("bake failure",expected.getMessage());}
            assertEquals(0,headReferences(head));failing.cleanup();
        }
    }
    private static boolean inWorldPass(net.minecraft.tileentity.TileEntity tile) {
        var previous=myau.argentum.render.blockentity.BannerBaking.enterWorldRender(tile);
        try { return myau.argentum.render.blockentity.BannerBaking.suppresses(tile); }
        finally { myau.argentum.render.blockentity.BannerBaking.leaveWorldRender(previous); }
    }
    private static final class CustomBanner extends net.minecraft.tileentity.TileEntityBanner { }
    private static final class CustomBannerRenderer extends net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer { }
    private static final class CustomSkull extends net.minecraft.tileentity.TileEntitySkull { }
    private static final class CustomSkullRenderer extends net.minecraft.client.renderer.tileentity.TileEntitySkullRenderer { }
    private static final class CustomEnderChest extends net.minecraft.tileentity.TileEntityEnderChest { }
    private static final class CustomEnderChestRenderer extends net.minecraft.client.renderer.tileentity.TileEntityEnderChestRenderer { }
    private static myau.argentum.render.blockentity.SlotSheet.Entry playerHeadEntry(myau.argentum.render.blockentity.BakedTextureRegion region) throws Exception {
        var constructor=myau.argentum.render.blockentity.SlotSheet.Entry.class.getDeclaredConstructor(net.minecraft.util.ResourceLocation.class,
                myau.argentum.render.blockentity.BakedTextureRegion.class,int.class,int.class);
        constructor.setAccessible(true);return constructor.newInstance(new net.minecraft.util.ResourceLocation("test","head"),region,0,0);
    }
    private static int headReferences(myau.argentum.render.blockentity.SlotSheet.Entry entry) throws Exception {
        var field=myau.argentum.render.blockentity.SlotSheet.Entry.class.getDeclaredField("references");field.setAccessible(true);return field.getInt(entry);
    }
    @Test public void nativeOutputsAreFreedAndCpuServiceDoesNotNeedCapabilities() throws Exception {
        long before=org.embeddedt.embeddium.impl.common.util.NativeBuffer.getTotalAllocated();
        var sprite=sprite(255);try(var f=new Fixture(Blocks.stone,sprite,model(sprite,false,false,0,16),true)) {
            var out=f.build();var mesh=out.meshes.values().iterator().next();assertTrue(org.embeddedt.embeddium.impl.common.util.NativeBuffer.getTotalAllocated()>before);
            out.delete();assertThrows(IllegalStateException.class,()->mesh.vertexBuffer().getDirectBuffer());
        }
        assertEquals(before,org.embeddedt.embeddium.impl.common.util.NativeBuffer.getTotalAllocated());
        var service=org.taumc.celeritas.lwjgl.LWJGLServiceProvider.LWJGL;
        var memory=service.memAlloc(32);try {
            var ints=memory.asIntBuffer();ints.position(1);
            assertEquals(service.memAddress(ints)+8,service.memAddress(ints,2));
            service.memPutInt(service.memAddress(memory),123);assertEquals(123,memory.order(ByteOrder.nativeOrder()).getInt(0));
        } finally {service.memFree(memory);}
    }

    @Test public void animatedSpritesAreTrackedAndRetainTheirPass() throws Exception {
        var sprite=sprite(255);var image=new BufferedImage(16,32,BufferedImage.TYPE_INT_ARGB);
        for(int x=0;x<16;x++)for(int y=0;y<32;y++)image.setRGB(x,y,0xffabcdef);
        sprite.loadSprite(new BufferedImage[]{image},new net.minecraft.client.resources.data.AnimationMetadataSection(List.of(),16,16,1,false));
        sprite.initSprite(16,16,0,0,false);
        try(var f=new Fixture(Blocks.stained_glass,sprite,model(sprite,false,false,0,16),true)) {
            var out=f.build();assertTrue(((PrimitiveBuiltRenderSectionData)out.info).animatedSprites.contains(sprite));
            assertTrue(out.meshes.containsKey(f.passes.defaultTranslucentMaterial().pass));out.delete();
        }
    }
    @Test public void adjacentFluidsCullSharedFaces() throws Exception {
        var sprite=sprite(128);try(var f=new Fixture(Blocks.water,sprite,model(sprite,false,false,0,16),true)) {
            var single=f.build();int count=vertexCount(single);single.delete();f.storage.set(5,4,4,Blocks.water.getDefaultState());
            var pair=f.build();assertTrue(vertexCount(pair)<count*2);assertTrue(vertexCount(pair)>count);pair.delete();
        }
    }
}
