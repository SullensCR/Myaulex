package myau.argentum.render.terrain.compile.pipeline;

import myau.argentum.render.terrain.*;
import myau.argentum.world.TerrainChunkTracker;
import net.minecraft.init.*;
import net.minecraft.client.multiplayer.ChunkProviderClient;
import org.embeddedt.embeddium.impl.render.chunk.map.ChunkStatus;
import org.embeddedt.embeddium.impl.common.util.NativeBuffer;
import org.junit.*;
import static org.junit.Assert.*;
import java.util.*;

public class TerrainLifecycleTest {
    @BeforeClass public static void bootstrap(){Bootstrap.register();}
    @Test public void readyEventsRequireDataAndLightAndAllNeighbors(){
        var tracker=new TerrainChunkTracker();var events=new ArrayList<String>();
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)tracker.onChunkStatusAdded(x,z,ChunkStatus.FLAG_HAS_BLOCK_DATA);
        tracker.forEachEvent((x,z)->events.add("load"),(x,z)->events.add("unload"));assertTrue(events.isEmpty());
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)tracker.onChunkStatusAdded(x,z,ChunkStatus.FLAG_HAS_LIGHT_DATA);
        tracker.forEachEvent((x,z)->events.add("load"),(x,z)->events.add("unload"));assertEquals(List.of("load"),events);
        tracker.onChunkStatusRemoved(1,1,ChunkStatus.FLAG_ALL);
        tracker.forEachEvent((x,z)->events.add("load"),(x,z)->events.add("unload"));assertEquals(List.of("load","unload"),events);
    }
    @Test public void unreadyDataChangesAreCoalescedAndDrained(){
        var tracker=new TerrainChunkTracker();tracker.dataChanged(-4,7);tracker.dataChanged(-4,7);
        var events=new ArrayList<String>();tracker.drainDataChanges((x,z)->events.add(x+":"+z));
        assertEquals(List.of("-4:7"),events);tracker.drainDataChanges((x,z)->fail());assertTrue(tracker.getReadyChunks().isEmpty());
    }
    @Test public void fullPartialUnloadAndReloadUseActualPacketFill(){
        var sprite=uncheckedSprite();try(var fixture=new CpuMeshingTest.Fixture(Blocks.stone,sprite,CpuMeshingTest.model(sprite,false,false,0,16),false)){
            var tracker=fixture.world.sodium$getTracker();tracker.setRequiredNeighborRadius(0);
            var provider=(ChunkProviderClient)fixture.world.getChunkProvider();var first=provider.provideChunk(0,0);
            assertTrue(tracker.getReadyChunks().isEmpty());
            first.fillChunk(new byte[256],0,true);assertEquals(1,tracker.getReadyChunks().size());
            first.fillChunk(new byte[0],0,false);assertEquals(1,tracker.getReadyChunks().size());
            var events=new ArrayList<String>();tracker.forEachEvent((x,z)->events.add("load"),(x,z)->events.add("unload"));
            provider.unloadChunk(0,0);tracker.forEachEvent((x,z)->events.add("load"),(x,z)->events.add("unload"));
            var second=provider.loadChunk(0,0);assertNotSame(first,second);assertTrue(tracker.getReadyChunks().isEmpty());
            second.fillChunk(new byte[256],0,true);tracker.forEachEvent((x,z)->events.add("load"),(x,z)->events.add("unload"));
            assertEquals(List.of("load","unload","load"),events);
        }
    }
    @Test public void nativeOutputsAreDeletedOnceAndRetiredGenerationsRejectResults(){
        var sprite=uncheckedSprite();try(var fixture=new CpuMeshingTest.Fixture(Blocks.stone,sprite,CpuMeshingTest.model(sprite,false,false,0,16),false)){
            long base=NativeBuffer.getTotalAllocated();var generation=new TerrainBuildOwnership();
            var first=generation.own(fixture.build());assertEquals(1,generation.pendingCount());assertTrue(NativeBuffer.getTotalAllocated()>base);
            first.delete();first.delete();assertEquals(base,NativeBuffer.getTotalAllocated());
            generation.own(fixture.build());generation.retire();generation.discard();assertEquals(0,generation.pendingCount());assertEquals(base,NativeBuffer.getTotalAllocated());
            assertNull(generation.own(fixture.build()));assertEquals(base,NativeBuffer.getTotalAllocated());
        }
    }
    @Test public void globalTilesAreCapturedOnceWithoutWorkerClassification() throws Exception {
        var sprite=uncheckedSprite();try(var fixture=new CpuMeshingTest.Fixture(Blocks.chest,sprite,CpuMeshingTest.model(sprite,false,true,0,16),false)){
            var pos=new net.minecraft.util.BlockPos(4,4,4);var tile=new net.minecraft.tileentity.TileEntityChest();fixture.world.getChunkFromChunkCoords(0,0).addTileEntity(pos,tile);
            var snapshot=myau.argentum.world.cloned.ChunkRenderContext.prepare(fixture.world,new org.embeddedt.embeddium.impl.util.position.SectionPos(0,0,0),new myau.argentum.world.cloned.ClonedChunkSectionCache(fixture.world));
            var calls=new java.util.concurrent.atomic.AtomicInteger();Thread client=Thread.currentThread();
            var task=new myau.argentum.render.terrain.compile.task.ChunkBuilderMeshingTask(new org.embeddedt.embeddium.impl.render.chunk.RenderSection(null,0,0,0),snapshot,0,new org.joml.Vector3d(),true,t->{assertSame(client,Thread.currentThread());calls.incrementAndGet();return true;});
            var result=new java.util.concurrent.atomic.AtomicReference<org.embeddedt.embeddium.impl.render.chunk.compile.ChunkBuildOutput>();
            var worker=new Thread(()->result.set(task.execute(fixture.context,CpuMeshingTest.token(-1))));worker.start();worker.join();
            var out=result.get();assertNotNull(out);
            var data=(myau.argentum.render.terrain.compile.PrimitiveBuiltRenderSectionData)out.info;
            assertTrue(data.culledBlockEntities.isEmpty());assertEquals(List.of(tile),data.globalBlockEntities);assertEquals(1,calls.get());out.delete();
        }
    }
    @Test public void settingsValidateTypesRangesAndPreserveUnknownFields(){
        assertFalse(TerrainOptions.DEFAULT.safeEdges());assertTrue(TerrainOptions.DEFAULT.deferUpdates());assertFalse(TerrainOptions.DEFAULT.rasterCulling());
        assertEquals(org.embeddedt.embeddium.impl.render.chunk.occlusion.AsyncOcclusionMode.EVERYTHING,TerrainOptions.DEFAULT.asyncOcclusion());
        var client=new com.google.gson.JsonObject();var terrain=new com.google.gson.JsonObject();terrain.addProperty("future",42);client.add("terrain",terrain);
        assertEquals(TerrainOptions.DEFAULT,TerrainOptions.read(client));TerrainOptions.DEFAULT.write(client);assertEquals(42,terrain.get("future").getAsInt());
        terrain.addProperty("threads",-1);assertThrows(IllegalArgumentException.class,()->TerrainOptions.read(client));
        terrain.addProperty("threads",1.5);assertThrows(IllegalArgumentException.class,()->TerrainOptions.read(client));
        terrain.addProperty("threads",0);terrain.addProperty("compact","true");assertThrows(IllegalArgumentException.class,()->TerrainOptions.read(client));
        terrain.addProperty("compact",true);terrain.addProperty("async-occlusion","INVALID");assertThrows(IllegalArgumentException.class,()->TerrainOptions.read(client));
    }
    @Test public void ordinaryEntityMembershipPreservesSelfSleepingPerspectiveAndBuildHeightRules(){
        var sprite=uncheckedSprite();try(var fixture=new CpuMeshingTest.Fixture(Blocks.stone,sprite,CpuMeshingTest.model(sprite,false,false,0,16),false)){
            var camera=new net.minecraft.entity.passive.EntityPig(fixture.world);camera.setPosition(4,4,4);
            var remote=new net.minecraft.entity.passive.EntityPig(fixture.world);remote.setPosition(4,4,4);
            assertFalse(ArgentumWorldRenderer.isOrdinaryEntityEligible(fixture.world,camera,camera,0,false));
            assertTrue(ArgentumWorldRenderer.isOrdinaryEntityEligible(fixture.world,camera,camera,1,false));
            assertTrue(ArgentumWorldRenderer.isOrdinaryEntityEligible(fixture.world,camera,camera,0,true));
            assertTrue(ArgentumWorldRenderer.isOrdinaryEntityEligible(fixture.world,remote,camera,0,false));
            remote.setPosition(30_000_001,4,0);assertFalse(ArgentumWorldRenderer.isOrdinaryEntityEligible(fixture.world,remote,camera,0,false));
            remote.setPosition(1000,-1,1000);assertTrue(ArgentumWorldRenderer.isOrdinaryEntityEligible(fixture.world,remote,camera,0,false));
        }
    }
    @Test public void viewportKeepsCameraOffsetAndDrawMatricesSeparate(){
        var clip=new net.minecraft.client.renderer.culling.ClippingHelper();
        new org.joml.Matrix4f().get(clip.projectionMatrix);
        new org.joml.Matrix4f().translate(0,-1.6f,-4).get(clip.modelviewMatrix);
        for(var plane:clip.frustum)plane[3]=100;
        var viewport=ArgentumWorldRenderer.createViewport(clip,-16,32,48);
        assertEquals(-16,viewport.getTransform().x,0);assertEquals(33.6,viewport.getTransform().y,.00001);assertEquals(52,viewport.getTransform().z,0);
        assertEquals(0,viewport.getVpMatrix().m31(),0);assertTrue(viewport.isBoxVisible(-16,32,48,-15,33,49));
    }
    private static net.minecraft.client.renderer.texture.TextureAtlasSprite uncheckedSprite(){try{return CpuMeshingTest.sprite(255);}catch(Exception e){throw new AssertionError(e);}}
}
