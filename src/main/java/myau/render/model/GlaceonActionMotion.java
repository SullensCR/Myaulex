package myau.render.model;

/**
 * Deterministic action tracks for fixed-camera preview captures.
 * A pose at an explicit time is a pure function of that time
 * (no wall clock, no state), so repeated captures are identical.
 * The same {@link GlaceonActionPose} math drives world rendering and
 * the preview; these tracks only choose kind and progress.
 */
public final class GlaceonActionMotion {
    /** One sampled track pose: kind and action progress in [0,1]. */
    public record Pose(GlaceonAction.Kind kind, float progress) { }

    private GlaceonActionMotion() { }

    /** Known action track IDs (excluding legacy look/diagnostic). */
    public static boolean isActionTrack(String track) {
        return switch (track) {
            case "swing", "break", "place", "throw", "bowrelease", "bow", "block", "eat", "drink" -> true;
            default -> false;
        };
    }

    /** Reproducible cycle length for a track (seconds). */
    public static float defaultDuration(String track) {
        return switch (track) {
            case "swing" -> 0.5f;
            case "break" -> 1.0f;
            case "place" -> 0.6f;
            case "throw" -> 0.7f;
            case "bowrelease" -> 0.5f;
            case "bow" -> 2.0f;
            case "block" -> 2.0f;
            case "eat", "drink" -> 1.6f;
            default -> AnimationSampler.FOUR_FRAME_DURATION_SECONDS;
        };
    }

    public static Pose sample(String track, float timeSeconds, float durationSeconds) {
        if (track == null) throw new IllegalArgumentException("Action track must not be null");
        if (!isActionTrack(track)) throw new IllegalArgumentException("Unknown action track: " + track);
        if (!Float.isFinite(timeSeconds)) throw new IllegalArgumentException("Motion time must be a finite number");
        AnimationSampler.requireDuration(durationSeconds);
        float progress = AnimationSampler.progressAt(timeSeconds, durationSeconds);
        return sampleProgress(track, progress);
    }

    /** Map loop progress to (kind, action progress). Pure function. */
    public static Pose sampleProgress(String track, float progress) {
        if (track == null) throw new IllegalArgumentException("Action track must not be null");
        if (!Float.isFinite(progress)) throw new IllegalArgumentException("Motion progress must be a finite number");
        float p = Math.max(0f, Math.min(1f, progress));
        return switch (track) {
            case "swing" -> new Pose(GlaceonAction.Kind.SWING, p);
            case "break" -> new Pose(GlaceonAction.Kind.BREAK, p);
            case "place" -> new Pose(GlaceonAction.Kind.PLACE, p);
            case "throw" -> new Pose(GlaceonAction.Kind.THROW, p);
            case "bowrelease" -> new Pose(GlaceonAction.Kind.BOW_RELEASE, p);
            // Bow draw ramps 0..1 over the first 80% of the loop, then
            // holds at full draw; the timeline records both values.
            case "bow" -> new Pose(GlaceonAction.Kind.BOW_DRAW, Math.min(1f, p / 0.8f));
            case "block" -> new Pose(GlaceonAction.Kind.BLOCK, p);
            case "eat" -> new Pose(GlaceonAction.Kind.EAT, p);
            case "drink" -> new Pose(GlaceonAction.Kind.DRINK, p);
            default -> throw new IllegalArgumentException("Unknown action track: " + track);
        };
    }
}
