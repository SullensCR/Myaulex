package myau.management;

import java.util.Objects;
import myau.Myau;
import myau.config.ClientSettings;
import myau.config.SharedSetting;
import myau.module.Module;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;

/**
 * Shared interaction policy. Every lookup resolves the requesting module's overrides,
 * otherwise the live Client value; direct player input passes a null owner.
 *
 * Rotation claims made here are deliberately temporary: the rotation manager clears
 * its claim on the next PRE tick, so the persistent winner resumes ownership without
 * a separate restore step.
 */
public final class InteractionManager {
    /** Snap moves the aim linearly in bounded steps and the action waits for the next call. */
    public static final int DEFAULT_SNAP_STEP = 45;
    public static final float SNAP_TOLERANCE = 1.0F;

    private static final Object DIRECT = new Object();
    /** Defaults used before the client has loaded its own settings. */
    private static final ClientSettings DEFAULTS = new ClientSettings();

    private final RotationManager rotations;

    public InteractionManager(RotationManager rotations) {
        this.rotations = Objects.requireNonNull(rotations);
    }

    public static Module module(Object owner) {
        return owner instanceof Module module ? module : null;
    }

    public static <T> T effective(SharedSetting<T> setting, Object owner) {
        ClientSettings client = Myau.settings();
        return setting.effective(client == null ? DEFAULTS : client, module(owner));
    }

    public static boolean multiModuleActions(Object owner) {
        return effective(ClientSettings.MULTI_MODULE_ACTIONS, owner);
    }

    public static boolean raycast(Object owner) {
        return effective(ClientSettings.RAYCAST, owner);
    }

    public static boolean multiActions(Object owner) {
        return effective(ClientSettings.ALLOW_MULTI_ACTIONS, owner) && itemUseAnimations(owner);
    }

    public static boolean itemUseAnimations(Object owner) {
        if (!effective(ClientSettings.ITEM_USE_ANIMATIONS, owner)) return false;
        if (effective(ClientSettings.ALLOW_OUTSIDE_BLOCK_FACES, owner)) return true;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.theWorld == null || minecraft.thePlayer == null
                || minecraft.playerController == null || minecraft.getRenderViewEntity() == null) return false;
        MovingObjectPosition hit = minecraft.objectMouseOver;
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK
                || hit.sideHit == null || hit.hitVec == null || hit.getBlockPos() == null
                || minecraft.theWorld.getBlockState(hit.getBlockPos()).getBlock().getMaterial() == Material.air)
            return false;
        double reach = minecraft.playerController.getBlockReachDistance();
        double distance = minecraft.getRenderViewEntity().getPositionEyes(1.0F).squareDistanceTo(hit.hitVec);
        return distance <= reach * reach;
    }

    /** Direct-input block-hit optimization is unavailable while item-use animations are active. */
    public static boolean optimizedBlockHits() {
        return effective(ClientSettings.OPTIMIZED_BLOCK_HITS, null);
    }

    public static boolean sendAnimations(Object owner) {
        return effective(ClientSettings.SEND_ANIMATIONS, owner) && itemUseAnimations(owner);
    }

    public static boolean noClickDelay(Object owner) {
        return effective(ClientSettings.NO_CLICK_DELAY, owner);
    }

    public static boolean noUseDelay(Object owner) {
        return effective(ClientSettings.NO_USE_DELAY, owner);
    }

    /** True when the "Unlock interactions" setting is on for this owner's context. */
    public static boolean unlocksInteractions(Object owner) {
        return effective(ClientSettings.UNLOCK_INTERACTIONS, owner);
    }

    /** Jumping is direct player input, so a module override never applies. */
    public static boolean noJumpDelay() {
        return effective(ClientSettings.NO_JUMP_DELAY, null);
    }

    /** Mining is direct player input; module overlays do not shorten its delay. */
    public static boolean noBreakDelay() {
        return effective(ClientSettings.NO_BREAK_DELAY, null);
    }

    /**
     * Applies the interaction rotation mode to a competing action aim.
     *
     * @return true when the action may run with the aim it now has; false when a Snap
     *         step was taken and the action must wait for a later call.
     */
    public boolean aim(Object owner, float yaw, float pitch) {
        if (!Float.isFinite(yaw) || !Float.isFinite(pitch)) return true;
        if (!effective(ClientSettings.UNLOCK_INTERACTIONS, owner)) return true;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.thePlayer == null) return true;
        var player = minecraft.thePlayer;
        String mode = effective(ClientSettings.INTERACTION_ROTATION, owner);
        if ("SNAP".equals(mode)) {
            float step = effective(ClientSettings.INTERACTION_SNAP_STEP, owner);
            float yawStep = MathHelper.wrapAngleTo180_float(yaw - player.rotationYaw);
            float pitchStep = MathHelper.clamp_float(pitch, -90.0F, 90.0F) - player.rotationPitch;
            if (Math.abs(yawStep) <= SNAP_TOLERANCE && Math.abs(pitchStep) <= SNAP_TOLERANCE) return true;
            rotations.requestRotation(key(owner),
                    player.rotationYaw + MathHelper.clamp_float(yawStep, -step, step),
                    player.rotationPitch + MathHelper.clamp_float(pitchStep, -step, step),
                    Integer.MAX_VALUE, true);
            return false;
        }
        if ("TICK".equals(mode)) {
            rotations.requestRotation(key(owner), yaw, pitch, Integer.MAX_VALUE, true);
        }
        return true;
    }

    public void release(Object owner) {
        rotations.cancelOwner(key(owner));
    }

    public void reset() {
        rotations.cancelOwner(DIRECT);
    }

    private static Object key(Object owner) {
        return owner == null ? DIRECT : owner;
    }
}
