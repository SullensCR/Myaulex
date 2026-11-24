package myau.argentum.render.particle;

import myau.argentum.render.terrain.ArgentumWorldRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.renderer.RenderGlobal;
import org.embeddedt.embeddium.impl.render.viewport.CameraTransform;
import org.embeddedt.embeddium.impl.render.viewport.frustum.Frustum;

/**
 * Section and frustum particle visibility. The terrain owner stays the single source of scene state; nothing here mutates
 * particles, GL state or renderer caches, so a missing owner simply draws everything.
 */
public final class ParticleCulling {
    /**
     * EntityFX draws a quad of half-size {@code 0.1 * particleScale}, rotated into the view plane. The axis-aligned
     * bound of that rotated quad is at most {@code 0.1 * scale * sqrt(2)} per axis; upstream's fixed 0.1 half-width
     * under-covers larger ordinary particles. Special renderers bypass this bound below.
     */
    private static final double DRAW_HALF_EXTENT=0.1D*Math.sqrt(2.0D);

    private ParticleCulling(){}

    /** World-space extent for ordinary quads; renderers with independent geometry or scaling bypass it. */
    public static double halfExtent(EntityFX particle){
        return Math.max(particle.width*0.5D,DRAW_HALF_EXTENT*Math.max(1.0F,particle.argentum$particleScale()));
    }

    /** Camera-relative frustum test, matching the terrain viewport that produced the planes. */
    public static boolean inFrustum(Frustum frustum,CameraTransform camera,double x,double y,double z,double halfExtent){
        double centerX=x-camera.intX-camera.fracX;
        double centerY=y-camera.intY-camera.fracY;
        double centerZ=z-camera.intZ-camera.fracZ;
        float minX=(float)(centerX-halfExtent),maxX=(float)(centerX+halfExtent);
        float minY=(float)(centerY-halfExtent),maxY=(float)(centerY+halfExtent);
        float minZ=(float)(centerZ-halfExtent),maxZ=(float)(centerZ+halfExtent);
        return frustum.testAab(minX,minY,minZ,maxX,maxY,maxZ);
    }

    /** Per-frame gate used by EffectRenderer; the tick-time flag does not control rendering. */
    public static boolean shouldRender(ArgentumWorldRenderer owner,EntityFX particle,float partialTicks){
        if(particle instanceof net.minecraft.client.particle.EntityLargeExplodeFX
            ||particle instanceof net.minecraft.client.particle.EntityPickupFX
            ||particle instanceof net.minecraft.client.particle.EntityFirework.OverlayFX
            ||particle instanceof net.minecraft.client.particle.Barrier
            ||particle instanceof net.minecraft.client.particle.MobAppearance
            ||particle instanceof net.minecraft.client.particle.EntityFootStepFX
            ||particle instanceof net.minecraft.client.particle.EntitySmokeFX
            ||particle instanceof net.minecraft.client.particle.EntityReddustFX
            ||particle instanceof net.minecraft.client.particle.EntityNoteFX
            ||particle instanceof net.minecraft.client.particle.EntityLavaFX
            ||particle instanceof net.minecraft.client.particle.EntityCrit2FX
            ||particle instanceof net.minecraft.client.particle.EntitySnowShovelFX
            ||particle instanceof net.minecraft.client.particle.EntityCloudFX
            ||particle instanceof net.minecraft.client.particle.EntityPortalFX
            ||particle instanceof net.minecraft.client.particle.EntityHeartFX
            ||particle instanceof net.minecraft.client.particle.EntityFlameFX)return true;
        return owner==null||(owner.isParticleVisible(particle)&&owner.isParticleInFrustum(particle,partialTicks));
    }

    /** The active terrain owner, or null before world activation and after retirement. */
    public static ArgentumWorldRenderer owner(){
        Minecraft client=Minecraft.getMinecraft();
        RenderGlobal global=client==null?null:client.renderGlobal;
        return global==null?null:global.getArgentumTerrain();
    }
}
