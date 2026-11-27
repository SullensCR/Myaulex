package myau.render.ui;

/** Reversible elapsed-time interpolation; all positions and durations are independent of FPS. */
public final class UiTransition {
    private final long defaultDuration;
    private long durationNanos;
    private float from, target;
    private long startedAt;
    private boolean easeOut;

    public UiTransition(long durationNanos, float initial) {
        if (durationNanos <= 0) throw new IllegalArgumentException("durationNanos must be positive");
        finite(initial);
        this.defaultDuration = this.durationNanos = durationNanos;
        this.from = this.target = initial;
    }
    public void set(boolean shown, long nowNanos) { set(shown ? 1 : 0, defaultDuration, nowNanos); }
    public void set(float target, long durationNanos, long nowNanos) {
        set(target, durationNanos, nowNanos, false);
    }
    void set(float target, long durationNanos, long nowNanos, boolean easeOut) {
        finite(target);
        if (durationNanos < 0) throw new IllegalArgumentException("Negative duration");
        if (durationNanos == 0) { snap(target); return; }
        if (this.target == target) return;
        from = value(nowNanos);
        this.target = target;
        this.durationNanos = durationNanos;
        this.easeOut = easeOut;
        startedAt = nowNanos;
    }
    public float value(long nowNanos) {
        if (from == target) return target;
        float p = Math.max(0, Math.min(1, (float)(nowNanos - startedAt) / durationNanos));
        float progress = easeOut ? p * (2 - p) : p * p * (3 - 2 * p);
        return (float)(from + ((double)target - from) * progress);
    }
    public void snap(float value) { finite(value); from = target = value; }
    public void finish() { from = target; }
    public float target() { return target; }
    public boolean isSettled(long nowNanos) { return value(nowNanos) == target; }
    private static void finite(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite transition value");
    }
}
