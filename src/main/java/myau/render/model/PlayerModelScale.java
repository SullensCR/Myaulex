package myau.render.model;

/** Temporary, client-thread tuning; deliberately not saved in profiles. */
public final class PlayerModelScale {
    public static final float DEFAULT = 1.24f;
    private static float value = DEFAULT;

    private PlayerModelScale() { }

    public static float get() { return value; }

    public static void set(float scale) {
        if (!Float.isFinite(scale) || scale < 0.25f || scale > 3f) {
            throw new IllegalArgumentException("Model scale must be a number from 0.25 to 3");
        }
        value = scale;
    }
}
