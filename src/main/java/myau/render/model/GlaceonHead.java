package myau.render.model;

import myau.platform.math.Matrix4f;

/**
 * Head/neck look distribution for Milestone B.
 *
 * <p>Look input is body-relative yaw/pitch in degrees using vanilla
 * convention (positive pitch looks down). The total is clamped to
 * anatomical limits, then split between {@code bip_neck} and
 * {@code bip_head}: neck takes 40% yaw / 50% pitch, head takes the
 * remainder. Yaw wraps to {@code [-180,180]} before clamping so
 * {@code 179} and {@code -181} agree (shortest arc, no snap).
 * Neutral {@code (0,0)} is exactly neutral, so returning to neutral
 * clears the pose without stale offsets. Nonfinite inputs are rejected
 * by the explicit setters; the render path falls back to {@code 0}
 * only when handed a nonfinite interpolated angle.
 */
public final class GlaceonHead {
    public static final float MAX_YAW_DEG = 80f;
    public static final float MIN_YAW_DEG = -80f;
    public static final float MIN_PITCH_DEG = -55f;
    public static final float MAX_PITCH_DEG = 65f;
    public static final float NECK_YAW_FRACTION = 0.4f;
    public static final float NECK_PITCH_FRACTION = 0.5f;
    private static final myau.platform.math.Vector3f AXIS_Y = new myau.platform.math.Vector3f(0, 1, 0);
    private static final myau.platform.math.Vector3f AXIS_X = new myau.platform.math.Vector3f(1, 0, 0);

    private GlaceonHead() { }

    /** Shortest-arc wrap to [-180,180], with +180 kept for stability. */
    public static float wrapYaw(float yaw) {
        if (!Float.isFinite(yaw)) throw new IllegalArgumentException("Look yaw must be a finite number");
        float wrapped = ((yaw + 180f) % 360f + 360f) % 360f - 180f;
        return wrapped == -180f ? 180f : wrapped;
    }

    public static float clampYaw(float yaw) {
        float wrapped = wrapYaw(yaw);
        return Math.max(MIN_YAW_DEG, Math.min(MAX_YAW_DEG, wrapped));
    }

    public static float clampPitch(float pitch) {
        if (!Float.isFinite(pitch)) throw new IllegalArgumentException("Look pitch must be a finite number");
        return Math.max(MIN_PITCH_DEG, Math.min(MAX_PITCH_DEG, pitch));
    }

    public static float neckYaw(float yaw) {
        return clampYaw(yaw) * NECK_YAW_FRACTION;
    }

    public static float headYaw(float yaw) {
        return clampYaw(yaw) * (1f - NECK_YAW_FRACTION);
    }

    public static float neckPitch(float pitch) {
        return clampPitch(pitch) * NECK_PITCH_FRACTION;
    }

    public static float headPitch(float pitch) {
        return clampPitch(pitch) * (1f - NECK_PITCH_FRACTION);
    }

    /** Shortest-arc yaw interpolation; always takes the small turn. */
    public static float interpolateYaw(float from, float to, float alpha) {
        if (!Float.isFinite(from) || !Float.isFinite(to) || !Float.isFinite(alpha)) {
            throw new IllegalArgumentException("Yaw interpolation inputs must be finite");
        }
        float t = Math.max(0f, Math.min(1f, alpha));
        float delta = wrapYaw(to - from);
        return wrapYaw(from + delta * t);
    }

    /**
     * Extra rotation in character/model space: yaw about the model up
     * axis (+Y in glTF root space, where the face looks along +Z and
     * the character's right is -X), pitch about the model left axis
     * (+X), applied yaw-then-pitch as {@code Ry * Rx}, matching FPS
     * look. Positive yaw therefore turns the face horizontally toward
     * the character's left and positive pitch looks down, preserving
     * head-up alignment.
     *
     * <p>This is <em>not</em> a rotation about an imported bone's local
     * axes: {@code bip_neck}/{@code bip_head} local Y is tilted far
     * from model up in the prepared export, so applying this directly
     * in joint space would roll the head. {@link GlaceonMesh}
     * conjugates this model-space rotation into each joint's rest
     * world basis ({@code W^-1 * R * W}) around the joint pivot.
     */
    public static Matrix4f extraRotation(float yawDeg, float pitchDeg, Matrix4f dest) {
        if (dest == null) dest = new Matrix4f();
        float yaw = Float.isFinite(yawDeg) ? yawDeg : 0f;
        float pitch = Float.isFinite(pitchDeg) ? pitchDeg : 0f;
        dest.setIdentity();
        // Matrix4f.rotate post-multiplies (dest = dest * R), so yaw first
        // gives R = Ry * Rx.
        if (Math.abs(yaw) > 1e-9f) dest.rotate((float) Math.toRadians(yaw), AXIS_Y, dest);
        if (Math.abs(pitch) > 1e-9f) dest.rotate((float) Math.toRadians(pitch), AXIS_X, dest);
        return dest;
    }
}
