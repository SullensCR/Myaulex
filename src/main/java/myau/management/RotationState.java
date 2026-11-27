package myau.management;

import myau.events.UpdateEvent;
import net.minecraft.util.MathHelper;

/** Server-facing rotation state. The Minecraft hook restores camera angles in finally. */
public final class RotationState {
    private float cameraYaw, cameraPitch, serverYaw, serverPitch;
    private boolean active;
    private myau.events.UpdateEvent update;

    public void begin(float yaw, float pitch, UpdateEvent event) {
        begin(yaw, pitch, event, true);
    }

    public void begin(float yaw, float pitch, UpdateEvent event, boolean allowRotation) {
        update = event;
        cameraYaw = yaw;
        cameraPitch = pitch;
        active = allowRotation && event.isRotated() && Float.isFinite(yaw) && Float.isFinite(pitch)
                && Float.isFinite(event.getNewYaw()) && Float.isFinite(event.getNewPitch());
        float referenceYaw = event.hasContinuousYaw() && Float.isFinite(event.getYaw()) ? event.getYaw() : yaw;
        serverYaw = active ? referenceYaw + MathHelper.wrapAngleTo180_float(event.getNewYaw() - referenceYaw) : yaw;
        serverPitch = active ? MathHelper.clamp_float(event.getNewPitch(), -90, 90) : pitch;
    }

    /** Pitch does not affect movement integration; yaw remains fixed for the whole update. */
    public boolean refinePitch(Object owner, float pitch) {
        if (!ownsRotation(owner) || !update.refinePitch(owner, pitch)) return false;
        serverPitch = update.getNewPitch();
        return true;
    }

    public float cameraYaw() {
        return cameraYaw;
    }

    public float cameraPitch() {
        return cameraPitch;
    }

    public float serverYaw() {
        return serverYaw;
    }

    public float serverPitch() {
        return serverPitch;
    }

    public float movementYaw(float vanillaYaw) {
        return active() && update != null && update.hasMovementYaw() ? update.getMovementYaw() : vanillaYaw;
    }

    public boolean active() {
        return active && update != null && update.isRotated();
    }

    /** Query after PRE dispatch; a successful earlier request may have been preempted. */
    public boolean ownsRotation(Object owner) {
        return active() && update.ownsRotation(owner);
    }

    public void releaseOwner(Object owner) {
        if (update != null)
            update.releaseRotation(owner);
    }

    public void reset() {
        cameraYaw = cameraPitch = serverYaw = serverPitch = 0;
        active = false;
        update = null;
    }
}
