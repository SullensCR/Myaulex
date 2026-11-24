package myau.render;

import myau.events.UpdateEvent;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.world.World;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.entity.Entity;
import net.minecraft.util.MathHelper;

/** Completed walking angles for the local head model; never a gameplay rotation lease. */
public final class HeadRotationState {
    private EntityPlayerSP player;
    private World world;
    private UpdateEvent update;
    private boolean preserveOnRelease;
    private float previousYaw, yaw, previousPitch, pitch;
    private Scope renderScope;

    public void capture(EntityPlayerSP next, UpdateEvent event, float nextYaw, float nextPitch) {
        if (event == null || !event.isRotated() || next.isRiding() || next.isDead
                || !Float.isFinite(nextYaw) || !Float.isFinite(nextPitch)) {
            reset();
            return;
        }
        boolean continuing = player == next && world == next.worldObj && update != null;
        previousYaw = continuing ? yaw : next.prevRotationYawHead;
        previousPitch = continuing ? pitch : next.prevRotationPitch;
        player = next;
        world = next.worldObj;
        update = event;
        preserveOnRelease = false;
        yaw = nextYaw;
        pitch = nextPitch;
    }

    public Scope begin(EntityPlayerSP entity, float partialTicks) {
        if (entity != player || entity.worldObj != world || entity.isDead || entity.isRiding()
                || update == null || !update.isRotated() || !Float.isFinite(partialTicks))
            return null;
        float partial = MathHelper.clamp_float(partialTicks, 0, 1);
        renderScope = new Scope(this, renderScope, entity,
                interpolateYaw(previousYaw, yaw, partial),
                previousPitch + (pitch - previousPitch) * partial,
                interpolateYaw(entity.prevRotationYawHead, entity.rotationYawHead, partial));
        return renderScope;
    }

    /** Interpolated server-facing yaw for the whole rendered body, or NaN outside this render scope. */
    public float bodyYaw(Entity entity) {
        Scope scope = renderScope;
        if (scope == null || entity != scope.player || entity != player || entity.worldObj != world
                || entity.isDead || entity.isRiding() || update == null || !update.isRotated())
            return Float.NaN;
        return scope.yaw;
    }

    public void applyToModel(Entity entity, ModelRenderer head) {
        Scope scope = renderScope;
        if (scope == null || entity != scope.player || entity != player || entity.worldObj != world
                || entity.isDead || entity.isRiding() || update == null || !update.isRotated())
            return;
        // Run after vanilla limb animations so head presentation cannot change swing/bow motion.
        head.rotateAngleY += MathHelper.wrapAngleTo180_float(scope.yaw - scope.vanillaYaw)
                / (180F / (float) Math.PI);
        head.rotateAngleX = scope.pitch / (180F / (float) Math.PI);
    }

    private static float interpolateYaw(float previous, float current, float partial) {
        return previous + MathHelper.wrapAngleTo180_float(current - previous) * partial;
    }

    /** Bridge the render gap before a pending return tick, without retaining any gameplay claim. */
    public void preserveOnRelease(Object owner) {
        if (update != null && update.ownsRotation(owner)) preserveOnRelease = true;
    }

    public void releaseOwner(Object owner) {
        if (update == null || !update.ownsRotation(owner)) return;
        if (preserveOnRelease) {
            preserveOnRelease = false;
            return;
        }
        reset();
    }

    public void reset() {
        player = null;
        world = null;
        update = null;
        preserveOnRelease = false;
        renderScope = null;
    }

    /** Keeps world-model presentation out of inventory previews and unrelated entity draws. */
    public record Scope(HeadRotationState state, Scope previous, EntityPlayerSP player,
                        float yaw, float pitch, float vanillaYaw) implements AutoCloseable {
        @Override
        public void close() {
            if (state.renderScope == this) state.renderScope = previous;
        }
    }
}
