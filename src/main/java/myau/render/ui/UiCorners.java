package myau.render.ui;

/**
 * Corner curve shared by the UI shader and hit testing: a superellipse that starts as a circular
 * arc at 0 and fills the corner diagonally toward 1. {@link #SMOOTHING} is Figma's iOS preset.
 * The shader carries the same exponent mapping, so drawn and clickable corners must be changed
 * together.
 */
public final class UiCorners {
    /** Continuous-corner smoothing applied to every UI shape and rounded clip. */
    public static final float SMOOTHING = 0.6f;
    /** Fully rounded ends stay semicircular: the curve relaxes to a circle at the radius limit. */
    private static final float LIMIT_FROM = 0.5f;

    private UiCorners() {}

    /** Superellipse exponent: 2 is a circle, larger values push the corner out along the diagonal. */
    public static float exponent(float smoothing) {
        check(smoothing);
        return 2 + 3 * smoothing;
    }

    /** L^n radius of a corner offset; a point is inside when this is at most the corner radius. */
    public static float span(float dx, float dy, float smoothing) {
        float n = exponent(smoothing);
        return (float) Math.pow(Math.pow(dx, n) + Math.pow(dy, n), 1 / n);
    }

    /** Smoothing that still fits the shape: zero once the radius reaches half the shorter side. */
    public static float effective(float smoothing, float radius, float halfWidth, float halfHeight) {
        check(smoothing);
        float limit = Math.min(halfWidth, halfHeight);
        if (!(limit > 0)) return 0;
        float fill = Math.min(1, Math.max(0, radius / limit));
        return smoothing * (1 - smoothstep(LIMIT_FROM, 1, fill));
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = Math.min(1, Math.max(0, (x - edge0) / (edge1 - edge0)));
        return t * t * (3 - 2 * t);
    }

    private static void check(float smoothing) {
        if (!Float.isFinite(smoothing) || smoothing < 0 || smoothing > 1)
            throw new IllegalArgumentException("Invalid corner smoothing");
    }
}
