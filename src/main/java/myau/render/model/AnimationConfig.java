package myau.render.model;

/** Temporary character-animation controls; not saved to installed profiles. */
public final class AnimationConfig {
    public static boolean base = true;
    public static boolean stabilizeHead = true;
    public static final float HEAD_GAIT_WEIGHT = .35f;
    public static final float BLEND_SECONDS = .16f;
    public static final float MAX_STEP_SECONDS = 1f/30f;
    public static final float MAX_CATCHUP_SECONDS = .15f;
    public static final float FOOT_WEIGHT_CUTOFF = .5f;
    public static final float STOP_DISTANCE = .002f;
    public static final float RELOCATION_DISTANCE = 4f;
    public static final float FORWARD_ALIGNMENT = .8f;
    /** Temporary clip override for experiments; null = automatic selection. Not persisted. */
    public static String clipOverride = null;
    private AnimationConfig() { }
}
