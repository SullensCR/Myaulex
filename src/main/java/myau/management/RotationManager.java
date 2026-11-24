package myau.management;

import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.event.types.Priority;
import myau.events.TickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.util.MathHelper;

public class RotationManager {
    private static Minecraft mc() {
        return Minecraft.getMinecraft();
    }

    private float lastUpdate;
    private float yawDelta;
    private float pitchDelta;
    private int priority;
    private boolean rotated;
    private Object owner;
    private static final Object LEGACY_OWNER = new Object();

    public RotationManager() {
        this.lastUpdate = Float.NaN;
        this.yawDelta = Float.NaN;
        this.pitchDelta = Float.NaN;
        this.priority = Integer.MIN_VALUE;
        this.rotated = false;
    }

    private void applyRotation(float partialTicks) {
        if (mc().thePlayer != null && Float.isFinite(partialTicks) && !Float.isNaN(this.yawDelta)
                && !Float.isNaN(this.pitchDelta) && !Float.isNaN(this.lastUpdate)) {
            partialTicks = MathHelper.clamp_float(partialTicks, 0.0F, 1.0F);
            partialTicks = Math.max(partialTicks, this.lastUpdate);
            float yaw = this.yawDelta * (partialTicks - this.lastUpdate);
            if (yaw != 0.0F) {
                mc().thePlayer.prevRotationYaw = mc().thePlayer.rotationYaw;
                mc().thePlayer.rotationYaw += yaw;
            }
            float pitch = this.pitchDelta * (partialTicks - this.lastUpdate);
            if (pitch != 0.0F) {
                mc().thePlayer.prevRotationPitch = mc().thePlayer.rotationPitch;
                mc().thePlayer.rotationPitch += pitch;
                mc().thePlayer.rotationPitch =
                        MathHelper.clamp_float(mc().thePlayer.rotationPitch, -90.0F, 90.0F);
            }
            this.lastUpdate = partialTicks;
        }
    }

    public void resetRotationState() {
        this.lastUpdate = Float.NaN;
        this.yawDelta = Float.NaN;
        this.pitchDelta = Float.NaN;
        this.priority = Integer.MIN_VALUE;
        this.rotated = false;
        this.owner = null;
    }

    /** Legacy callers share one identity and therefore cannot be arbitrated separately. */
    public void setRotation(float yaw, float pitch, int priority, boolean force) {
        requestRotation(LEGACY_OWNER, yaw, pitch, priority, force);
    }

    /** First claimant wins equal priorities; an owner may update its own claim. */
    public boolean requestRotation(Object owner, float yaw, float pitch, int priority, boolean force) {
        if (owner == null || (owner == LEGACY_OWNER && this.owner != null && this.owner != LEGACY_OWNER)
                || mc().thePlayer == null || !Float.isFinite(yaw) || !Float.isFinite(pitch)
                || (this.owner != owner && this.owner != null && this.priority >= priority)) {
            return false;
        }
        this.owner = owner;
        this.priority = priority;
        this.yawDelta = MathHelper.wrapAngleTo180_float(yaw - mc().thePlayer.rotationYaw);
        float targetPitch = MathHelper.clamp_float(pitch, -90.0F, 90.0F);
        this.pitchDelta = targetPitch - mc().thePlayer.rotationPitch;
        this.lastUpdate = 0.0F;
        this.rotated = force;
        this.applyRotation(0.0F);
        return true;
    }

    /** Applies an elapsed-time-based camera step exactly once, under the existing priority claim. */
    public boolean applyCameraRotation(Object owner, float yaw, float pitch, int priority) {
        if (!requestRotation(owner, yaw, pitch, priority, true)) return false;
        applyRotation(1);
        return true;
    }

    public boolean ownsRotation(Object owner) {
        return owner != null && this.owner == owner;
    }

    /** The current claim, so an action can tell whether another owner is rotating. */
    public Object rotationOwner() {
        return this.owner;
    }

    public boolean cancelOwner(Object owner) {
        if (owner == null || this.owner != owner) {
            return false;
        }
        resetRotationState();
        return true;
    }

    public boolean release(Object owner) {
        return cancelOwner(owner);
    }

    public boolean isRotated() {
        return this.rotated;
    }

    @EventTarget(Priority.HIGHEST)
    public void onTick(TickEvent event) {
        if (event.getType() != EventType.PRE) {
            return;
        }
        this.applyRotation(1.0F);
        this.resetRotationState();
    }

    public void frame(float partialTicks) {
        this.applyRotation(partialTicks);
    }
}
