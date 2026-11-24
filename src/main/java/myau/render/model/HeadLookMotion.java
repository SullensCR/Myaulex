package myau.render.model;

import java.util.List;

/**
 * Deterministic head/neck look track for fixed-camera preview
 * captures. A single {@link Pose} at an explicit time is a pure
 * function of that time (no wall clock, no state), interpolated
 * with a smoothstep between keyframes and shortest-arc yaw so the
 * loop has no snap. Endpoints return to neutral.
 */
public final class HeadLookMotion {
    /** Look pose in degrees (vanilla convention, positive pitch down). */
    public record Pose(float yawDeg, float pitchDeg) { }

    private record Key(float progress, float yawDeg, float pitchDeg) { }

    private static final List<Key> KEYS = List.of(
            new Key(0.00f, 0f, 0f),
            new Key(0.20f, 60f, 0f),
            new Key(0.40f, 0f, 0f),
            new Key(0.60f, -60f, 0f),
            new Key(0.80f, 0f, -25f),
            new Key(1.00f, 0f, 0f));

    public static final float DURATION_SECONDS = 4f;
    public static final Pose NEUTRAL = new Pose(0f, 0f);

    private HeadLookMotion() { }

    public static Pose sample(float timeSeconds, float durationSeconds) {
        if (!Float.isFinite(timeSeconds)) throw new IllegalArgumentException("Motion time must be a finite number");
        AnimationSampler.requireDuration(durationSeconds);
        float progress = AnimationSampler.progressAt(timeSeconds, durationSeconds);
        return sampleProgress(progress);
    }

    public static Pose sampleProgress(float progress) {
        if (!Float.isFinite(progress)) throw new IllegalArgumentException("Motion progress must be a finite number");
        float p = Math.max(0f, Math.min(1f, progress));
        if (p <= 0f || p >= 1f) return NEUTRAL;
        for (int i = 1; i < KEYS.size(); i++) {
            Key to = KEYS.get(i);
            if (p <= to.progress()) {
                Key from = KEYS.get(i - 1);
                float span = to.progress() - from.progress();
                float alpha = span <= 0f ? 0f : (p - from.progress()) / span;
                float eased = smoothstep(alpha);
                float yaw = GlaceonHead.interpolateYaw(from.yawDeg(), to.yawDeg(), eased);
                float pitch = from.pitchDeg() + (to.pitchDeg() - from.pitchDeg()) * eased;
                return new Pose(GlaceonHead.clampYaw(yaw), GlaceonHead.clampPitch(pitch));
            }
        }
        return NEUTRAL;
    }

    private static float smoothstep(float t) {
        float x = Math.max(0f, Math.min(1f, t));
        return x * x * (3f - 2f * x);
    }

    public static List<float[]> keyframeTable() {
        return KEYS.stream().map(k -> new float[]{k.progress(), k.yawDeg(), k.pitchDeg()}).toList();
    }
}
