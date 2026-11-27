package myau.events;

import myau.event.events.Event;
import myau.event.types.EventType;

public class UpdateEvent implements Event {
    private final EventType type;
    private final float yaw;
    private final float pitch;
    private float newYaw;
    private float newPitch;
    private float prevYaw;
    private int lastPriority = -1;
    private int priority = -1;
    private boolean rotated = false;
    private boolean pervRotated;
    private Object rotationOwner;
    private boolean continuousYaw;
    private Object movementOwner;
    private float movementYaw;
    private final float originalNewYaw;
    private final float originalNewPitch;
    private static final Object LEGACY_ROTATION_OWNER = new Object();

    public UpdateEvent(EventType type, float yaw, float pitch, float newYaw, float newPitch) {
        this.type = type;
        this.yaw = yaw;
        this.pitch = pitch;
        this.newYaw = newYaw;
        this.newPitch = newPitch;
        this.originalNewYaw = newYaw;
        this.originalNewPitch = newPitch;
        this.prevYaw = newYaw;
    }

    public EventType getType() {
        return this.type;
    }

    public float getYaw() {
        return this.yaw;
    }

    public float getPitch() {
        return this.pitch;
    }

    public float getNewYaw() {
        return this.newYaw;
    }

    public float getNewPitch() {
        return this.newPitch;
    }

    public float getPreYaw() {
        return this.prevYaw;
    }

    public int isRotating() {
        return this.priority;
    }

    public boolean isRotated() {
        return this.rotated;
    }

    /** Legacy callers share one identity and therefore cannot be arbitrated separately. */
    public void setRotation(float yaw, float pitch, int priority) {
        requestRotation(LEGACY_ROTATION_OWNER, yaw, pitch, priority);
    }

    /** First claimant wins equal priorities; an owner may update its own claim. */
    public boolean requestRotation(Object owner, float yaw, float pitch, int priority) {
        return requestRotation(owner, yaw, pitch, priority, false);
    }

    /** Resolve equivalent packet angles against the previous reported yaw. */
    public boolean requestContinuousRotation(Object owner, float yaw, float pitch, int priority) {
        return requestRotation(owner, yaw, pitch, priority, true);
    }

    public boolean hasContinuousYaw() {
        return continuousYaw && rotationOwner != null;
    }

    private boolean requestRotation(Object owner, float yaw, float pitch, int priority, boolean continuousYaw) {
        if (owner == null || (owner == LEGACY_ROTATION_OWNER && this.rotationOwner != null
                && this.rotationOwner != LEGACY_ROTATION_OWNER) || !Float.isFinite(yaw) || !Float.isFinite(pitch)
                || this.type != EventType.PRE
                || (this.rotationOwner != owner && this.rotationOwner != null && this.lastPriority >= priority)) {
            return false;
        }
        if (this.rotationOwner != owner) movementOwner = null;
        this.rotationOwner = owner;
        this.continuousYaw = continuousYaw;
        this.newYaw = net.minecraft.util.MathHelper.wrapAngleTo180_float(yaw);
        this.newPitch = net.minecraft.util.MathHelper.clamp_float(pitch, -90, 90);
        this.lastPriority = priority;
        this.rotated = true;
        return true;
    }

    /** Movement follows only the winning rotation owner; a later preemption invalidates it. */
    public boolean requestMovementYaw(Object owner, float yaw) {
        if (type != EventType.PRE || !ownsRotation(owner) || !Float.isFinite(yaw)) return false;
        movementOwner = owner;
        movementYaw = net.minecraft.util.MathHelper.wrapAngleTo180_float(yaw);
        return true;
    }

    public float getMovementYaw() { return movementYaw; }

    public boolean hasMovementYaw() {
        return ownsRotation(movementOwner);
    }

    public boolean ownsRotation(Object owner) {
        return owner != null && rotationOwner == owner;
    }

    /** Clears only this owner's current claim, restoring the angles at event creation. */
    public boolean releaseRotation(Object owner) {
        if (owner == null || this.rotationOwner != owner) {
            return false;
        }
        this.rotationOwner = null;
        this.continuousYaw = false;
        movementOwner = null;
        this.lastPriority = -1;
        this.newYaw = this.originalNewYaw;
        this.newPitch = this.originalNewPitch;
        this.rotated = this.pervRotated;
        return true;
    }

    public boolean refinePitch(Object owner, float pitch) {
        return ownsRotation(owner) && Float.isFinite(pitch)
                && requestRotation(owner, newYaw, pitch, lastPriority, continuousYaw);
    }

    public void setPervRotation(float yaw, int priority) {
        if (this.type == EventType.PRE && Float.isFinite(yaw) && this.priority < priority) {
            this.prevYaw = yaw;
            this.priority = priority;
            this.pervRotated = true;
            this.rotated = true;
        }
    }
}
