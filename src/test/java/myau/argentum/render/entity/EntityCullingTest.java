package myau.argentum.render.entity;

import net.minecraft.util.AxisAlignedBB;
import org.junit.Test;

import static org.junit.Assert.*;

public class EntityCullingTest {
    @Test public void optionsDefaultAndRoundTripPreserveUnknownFields(){
        assertTrue(EntityCullingOptions.DEFAULT.enabled());
        assertEquals(50,EntityCullingOptions.DEFAULT.intervalMs());
        var client=new com.google.gson.JsonObject();
        var culling=new com.google.gson.JsonObject();culling.addProperty("future",7);client.add("entity-culling",culling);
        assertEquals(EntityCullingOptions.DEFAULT,EntityCullingOptions.read(client));
        EntityCullingOptions.DEFAULT.write(client);
        assertEquals(7,culling.get("future").getAsInt());
        assertEquals(true,culling.get("enabled").getAsBoolean());
        assertEquals(50,culling.get("interval-ms").getAsInt());
    }

    @Test public void optionsRejectInvalidRangesAndTypes(){
        var client=new com.google.gson.JsonObject();
        client.add("entity-culling",new com.google.gson.JsonPrimitive("invalid"));
        assertThrows(IllegalArgumentException.class,()->EntityCullingOptions.read(client));
        var culling=new com.google.gson.JsonObject();culling.addProperty("enabled","true");client.add("entity-culling",culling);
        assertThrows(IllegalArgumentException.class,()->EntityCullingOptions.read(client));
        culling.remove("enabled");culling.addProperty("interval-ms",1.5);assertThrows(IllegalArgumentException.class,()->EntityCullingOptions.read(client));
        culling.addProperty("interval-ms",-1);assertThrows(IllegalArgumentException.class,()->EntityCullingOptions.read(client));
        culling.addProperty("interval-ms",60_001);assertThrows(IllegalArgumentException.class,()->EntityCullingOptions.read(client));
        culling.addProperty("interval-ms",0);assertEquals(0,EntityCullingOptions.read(client).intervalMs());
    }

    @Test public void cullableBoxRequiresFiniteBoundedVolumeAndVisibleSection(){
        var box=new AxisAlignedBB(0,0,0,1,1,1);
        assertTrue(EntityOcclusionCuller.isCullableBox(box,false,false,false,false,true));
        assertFalse("camera entity",EntityOcclusionCuller.isCullableBox(box,true,false,false,false,true));
        assertFalse("dead entity",EntityOcclusionCuller.isCullableBox(box,false,true,false,false,true));
        assertFalse("ignoreFrustumCheck",EntityOcclusionCuller.isCullableBox(box,false,false,true,false,true));
        assertFalse("leashed/boss/guardian",EntityOcclusionCuller.isCullableBox(box,false,false,false,true,true));
        assertFalse("section not rendered",EntityOcclusionCuller.isCullableBox(box,false,false,false,false,false));
        var flat=new AxisAlignedBB(0,0,0,1,0,1);
        assertFalse("zero volume",EntityOcclusionCuller.isCullableBox(flat,false,false,false,false,true));
        var huge=new AxisAlignedBB(0,0,0,65,65,65);
        assertFalse("oversized box",EntityOcclusionCuller.isCullableBox(huge,false,false,false,false,true));
        var large=new AxisAlignedBB(0,0,0,64,64,64);
        assertTrue("largest accepted box",EntityOcclusionCuller.isCullableBox(large,false,false,false,false,true));
        var broken=new AxisAlignedBB(0,0,0,Double.NaN,1,1);
        assertFalse("non-finite box",EntityOcclusionCuller.isCullableBox(broken,false,false,false,false,true));
        assertFalse(EntityOcclusionCuller.isFinite(broken));
    }

    @Test public void staleResultOnlyHidesTheBoxAndEyeItWasIssuedFor(){
        var snapshot=new EntityOcclusionCuller.Snapshot();
        snapshot.set(10,20,30,0,0,0,2,2,2);
        assertTrue(snapshot.covers(10,20,30,0.1,0.5,0.5,0.5,1.5,1.5,1.5));
        assertTrue("exact tolerance",snapshot.covers(10.1,20,30,0.1,0.5,0.5,0.5,1.5,1.5,1.5));
        assertFalse("eye moved past tolerance",snapshot.covers(10.2,20,30,0.1,0.5,0.5,0.5,1.5,1.5,1.5));
        assertFalse("box grew",snapshot.covers(10,20,30,0.1,0.5,0.5,0.5,2.5,1.5,1.5));
        assertFalse("box moved out",snapshot.covers(10,20,30,0.1,-1,0.5,0.5,1.5,1.5,1.5));
        snapshot.set(-5,-5,-5,-6,-6,-6,-4,-4,-4);
        assertTrue("negative coordinates",snapshot.covers(-5,-5,-5,0.1,-5.5,-5.5,-5.5,-4.5,-4.5,-4.5));
        assertFalse("negative eye offset",snapshot.covers(-4.5,-5,-5,0.1,-5.5,-5.5,-5.5,-4.5,-4.5,-4.5));
    }

    @Test public void refreshDefersOnlyForPendingOrFreshCoveringResults(){
        assertTrue("pending query",EntityOcclusionCuller.deferRefresh(true,true,10_000,50,false));
        assertTrue("pending visible query",EntityOcclusionCuller.deferRefresh(true,false,10_000,50,false));
        assertTrue("fresh visible result",EntityOcclusionCuller.deferRefresh(false,false,10,50,false));
        assertTrue("fresh occluded result still covering",EntityOcclusionCuller.deferRefresh(false,true,10,50,true));
        assertFalse("fresh occluded result no longer covering",EntityOcclusionCuller.deferRefresh(false,true,10,50,false));
        assertFalse("interval elapsed",EntityOcclusionCuller.deferRefresh(false,false,50,50,false));
        assertFalse("occluded result past the interval",EntityOcclusionCuller.deferRefresh(false,true,50,50,true));
        assertFalse("zero interval refreshes every frame",EntityOcclusionCuller.deferRefresh(false,false,0,0,false));
    }
}
