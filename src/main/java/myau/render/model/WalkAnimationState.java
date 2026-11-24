package myau.render.model;

/**
 * One entity's multi-clip animation state and published frame pose, independent of
 * draw calls. Two layers are maintained: {@code active} (the selected clip) and
 * {@code outgoing} (the clip being faded out). Both are cross-faded over
 * {@link AnimationConfig#BLEND_SECONDS} using today's fixed-step blending so the
 * duration is identical at 30/60/144 fps.
 */
public final class WalkAnimationState {
    public final WalkClip.Pose pose;
    private final AnimationClipLibrary library;
    private Layer active, outgoing;
    private long frame = Long.MIN_VALUE;
    /** Scratch poses reused across frames; no per-frame allocation. */
    private final WalkClip.Pose blendA, blendB;

    private static final class Layer {
        final String name;
        final WalkClip clip;
        final boolean distanceDriven, loop;
        double previousPhase, phase;
        float weight;
        Layer(String name, WalkClip clip, boolean distanceDriven, boolean loop,
              double previousPhase, double phase, float weight) {
            this.name = name; this.clip = clip;
            this.distanceDriven = distanceDriven; this.loop = loop;
            this.previousPhase = previousPhase; this.phase = phase; this.weight = weight;
        }
    }

    public WalkAnimationState(AnimationClipLibrary library) {
        this.library = library;
        this.pose = library == null ? new WalkClip.Pose(0) : library.newPose();
        this.blendA = library == null ? new WalkClip.Pose(0) : library.newPose();
        this.blendB = library == null ? new WalkClip.Pose(0) : library.newPose();
    }

    /**
     * Select the clip to play. The same name never restarts a running clip.
     * {@code null} or an unknown name selects the neutral stance: the active clip
     * becomes the outgoing layer and fades out.
     */
    public void select(String clipName) {
        AnimationClipLibrary.Clip entry = clipName == null || library == null ? null : library.get(clipName);
        WalkClip clip = entry == null ? null : entry.clip;
        if (clip == null && active == null) return;
        if (clip != null && active != null && active.clip == clip) return;
        if (active != null) outgoing = new Layer(active.name, active.clip, active.distanceDriven, active.loop,
                active.phase, active.phase, 1f);
        // With no active clip the current outgoing keeps fading; it is not dropped.
        active = clip == null ? null : new Layer(clipName, entry.clip, entry.distanceDriven, entry.loop, 0, 0, 0f);
    }

    /** Advance distance-driven clip phases by travel; relocation resets the state. */
    public void tick(double distance, float scale) {
        if (!Float.isFinite(scale) || scale <= 0) throw new IllegalArgumentException("Invalid character scale");
        if (!Double.isFinite(distance) || distance > AnimationConfig.RELOCATION_DISTANCE || distance < 0) { reset(); return; }
        advance(active, distance, scale);
        advance(outgoing, distance, scale);
    }

    private static void advance(Layer layer, double distance, float scale) {
        if (layer == null || !layer.distanceDriven) return;
        layer.previousPhase = layer.phase;
        layer.phase += distance / (layer.clip.cycleDistance * scale / layer.clip.referenceScale);
        if (layer.phase > 1000) {
            double n = Math.floor(layer.phase);
            layer.phase -= n; layer.previousPhase -= n;
        }
    }

    /** Advance time-driven clip phases, step the blend weights and publish the pose. */
    public void update(long frameId, float partial, float elapsed) {
        if (frame == frameId) return;
        frame = frameId;
        if (!Float.isFinite(partial) || !Float.isFinite(elapsed) || elapsed < 0)
            throw new IllegalArgumentException("Invalid animation frame");

        // Time-driven clips advance their continuous phase here; distance-driven
        // clips were advanced in tick().
        advanceTime(active, elapsed);
        advanceTime(outgoing, elapsed);

        // The imported clip layer can be switched off entirely; the weight then
        // falls back to the neutral stance.
        float activeTarget = active == null || !AnimationConfig.base ? 0f : 1f;
        if (active != null) active.weight = stepWeight(active.weight, activeTarget, elapsed);
        if (outgoing != null) {
            outgoing.weight = stepWeight(outgoing.weight, 0f, elapsed);
            if (outgoing.weight <= 0f) outgoing = null;
        }

        float aWeight = active == null ? 0f : ease(active.weight);
        float oWeight = outgoing == null ? 0f : ease(outgoing.weight);

        if (active == null && outgoing == null) {
            pose.weight = 0f;
        } else if (active != null && outgoing == null) {
            sampleLayer(active, partial, pose);
            pose.weight = aWeight;
        } else if (active == null && outgoing != null) {
            sampleLayer(outgoing, partial, pose);
            pose.weight = oWeight;
        } else {
            sampleLayer(active, partial, blendA);
            sampleLayer(outgoing, partial, blendB);
            float total = aWeight + oWeight;
            float t = total > 0f ? aWeight / total : 0f;
            for (int i = 0; i < pose.rotations.length; i += 4)
                WalkClip.slerp(blendB.rotations, i, blendA.rotations, i, t, pose.rotations, i);
            pose.offset[0] = blendB.offset[0] + (blendA.offset[0] - blendB.offset[0]) * t;
            pose.offset[1] = blendB.offset[1] + (blendA.offset[1] - blendB.offset[1]) * t;
            pose.offset[2] = blendB.offset[2] + (blendA.offset[2] - blendB.offset[2]) * t;
            pose.weight = Math.min(1f, aWeight + oWeight);
        }
    }

    public void reset() {
        active = null; outgoing = null;
        frame = Long.MIN_VALUE;
        pose.weight = 0f;
    }

    /** The active clip's phase in cycles, or 0 when neutral. */
    public double phase() {
        return active == null ? 0 : active.phase;
    }

    /** The active clip name, or null when neutral. */
    public String clipName() {
        return active == null ? null : active.name;
    }

    private static void advanceTime(Layer layer, float elapsed) {
        if (layer == null || layer.distanceDriven) return;
        layer.previousPhase = layer.phase;
        layer.phase += elapsed / layer.clip.durationSeconds();
        if (!layer.loop && layer.phase > 1.0) layer.phase = 1.0;
    }

    private void sampleLayer(Layer layer, float partial, WalkClip.Pose out) {
        double phase;
        if (layer.distanceDriven) {
            phase = layer.previousPhase + (layer.phase - layer.previousPhase)
                    * Math.max(0f, Math.min(1f, partial));
        } else {
            phase = layer.phase;
        }
        if (!layer.loop) layer.clip.sampleClamped(phase, 1f, out);
        else layer.clip.sample(phase, 1f, out);
    }

    private static float stepWeight(float current, float target, float elapsed) {
        float left = Math.min(elapsed, AnimationConfig.MAX_CATCHUP_SECONDS);
        while (left > 0) {
            float dt = Math.min(left, AnimationConfig.MAX_STEP_SECONDS);
            float step = dt / AnimationConfig.BLEND_SECONDS;
            current = target > current ? Math.min(target, current + step) : Math.max(target, current - step);
            left -= dt;
        }
        return current;
    }

    private static float ease(float w) {
        return w * w * (3f - 2f * w);
    }
}
