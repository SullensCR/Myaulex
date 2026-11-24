package myau.argentum.render.particle;

import net.minecraft.client.particle.EntityFX;
import myau.argentum.render.terrain.PlaneFrustum;
import org.embeddedt.embeddium.impl.render.viewport.CameraTransform;
import org.embeddedt.embeddium.impl.render.viewport.frustum.Frustum;
import org.junit.Test;

import static org.junit.Assert.*;

public class ParticleCullingTest {
    /** Unit box [-1,1]^3 as six plane equations for PlaneFrustum's positive-vertex test. */
    private static final Frustum UNIT_BOX=new PlaneFrustum(new float[]{
        1,0,0,1, -1,0,0,1, 0,1,0,1, 0,-1,0,1, 0,0,1,1, 0,0,-1,1
    });
    private static final CameraTransform ORIGIN=new CameraTransform(0,0,0);

    static final class TestParticle extends EntityFX {
        TestParticle(float scale,float width){
            super(null,0,0,0);
            this.particleScale=scale;
            this.setSize(width,0.2F);
        }
        protected void entityInit(){}
    }

    @Test public void optionsDefaultAndRoundTripPreserveUnknownFields(){
        assertTrue(ParticleCullingOptions.DEFAULT.enabled());
        var client=new com.google.gson.JsonObject();
        var culling=new com.google.gson.JsonObject();culling.addProperty("future",3);client.add("particle-culling",culling);
        assertEquals(ParticleCullingOptions.DEFAULT,ParticleCullingOptions.read(client));
        ParticleCullingOptions.DEFAULT.write(client);
        assertEquals(3,culling.get("future").getAsInt());
        assertTrue(culling.get("enabled").getAsBoolean());
    }

    @Test public void optionsRejectInvalidTypes(){
        var client=new com.google.gson.JsonObject();
        client.add("particle-culling",new com.google.gson.JsonPrimitive("off"));
        assertThrows(IllegalArgumentException.class,()->ParticleCullingOptions.read(client));
        var culling=new com.google.gson.JsonObject();culling.addProperty("enabled",0);client.add("particle-culling",culling);
        assertThrows(IllegalArgumentException.class,()->ParticleCullingOptions.read(client));
        culling.addProperty("enabled",false);
        assertFalse(ParticleCullingOptions.read(client).enabled());
    }

    @Test public void halfExtentCoversTheRotatedQuadNotOnlyTheEntityWidth(){
        assertEquals("sub-unit scale never shrinks below the entity width",0.1*Math.sqrt(2.0),
            ParticleCulling.halfExtent(new TestParticle(0.5F,0.2F)),1.0E-9);
        assertEquals(0.1*Math.sqrt(2.0),ParticleCulling.halfExtent(new TestParticle(1.0F,0.2F)),1.0E-9);
        assertEquals(0.1*Math.sqrt(2.0)*4.0,ParticleCulling.halfExtent(new TestParticle(4.0F,0.2F)),1.0E-9);
        assertEquals("a widened entity box still wins",1.0,ParticleCulling.halfExtent(new TestParticle(1.0F,2.0F)),1.0E-9);
    }

    @Test public void frustumTestUsesTheCameraRelativeBox(){
        assertTrue(ParticleCulling.inFrustum(UNIT_BOX,ORIGIN,0,0,0,0.1));
        assertTrue("box touching the plane",ParticleCulling.inFrustum(UNIT_BOX,ORIGIN,0.9,0,0,0.1));
        assertTrue("box straddling the plane",ParticleCulling.inFrustum(UNIT_BOX,ORIGIN,1.05,0,0,0.1));
        assertFalse("box past the plane",ParticleCulling.inFrustum(UNIT_BOX,ORIGIN,1.15,0,0,0.1));
        assertFalse("behind the near plane",ParticleCulling.inFrustum(UNIT_BOX,ORIGIN,0,0,2,0.1));
        var camera=new CameraTransform(10,20,30);
        assertTrue(ParticleCulling.inFrustum(UNIT_BOX,camera,10,20,31,0.1));
        assertFalse(ParticleCulling.inFrustum(UNIT_BOX,camera,10,20,32,0.1));
        assertFalse("fractional camera offsets are removed too",ParticleCulling.inFrustum(UNIT_BOX,new CameraTransform(10.5,20,30),10.5,20,32,0.1));
    }

    @Test public void missingOwnerIgnoresStaleTickFlag(){
        var particle=new TestParticle(1.0F,0.2F);
        assertTrue(particle.argentum$isVisible());
        assertTrue(ParticleCulling.shouldRender(null,particle,0.5F));
        particle.argentum$setVisible(false);
        assertTrue(ParticleCulling.shouldRender(null,particle,0.5F));
        particle.argentum$setVisible(true);
        assertTrue(ParticleCulling.shouldRender(null,particle,0.5F));
    }
}
