package myau.render.ui;

/** Reusable bounded scroll position with animated wheel movement. */
public final class UiScroll {
    private final UiTransition transition = new UiTransition(120_000_000L, 0);

    public void move(float delta, float max, UiMotion.Mode mode, long now) {
        transition.set(clamp(transition.target() + delta, max), UiMotion.duration(mode, 120, true) * 1_000_000L, now);
    }

    public void seek(float position,float max,UiMotion.Mode mode,long now) {
        transition.set(clamp(position,max),UiMotion.duration(mode,120,true)*1_000_000L,now);
    }
    public float target(float max) {return clamp(transition.target(),max);}

    public float value(float max, UiMotion.Mode mode, long now) {
        float target = clamp(transition.target(), max);
        float current = clamp(transition.value(now), max);
        if (current != transition.value(now)) transition.snap(current);
        transition.set(target, UiMotion.duration(mode, 120, true) * 1_000_000L, now);
        if (mode != UiMotion.Mode.FULL) transition.finish();
        return transition.value(now);
    }

    public void shift(float delta,float max,UiMotion.Mode mode,long now) {
        float next=clamp(transition.target()+delta,max);
        transition.snap(clamp(transition.value(now)+delta,max));
        transition.set(next,UiMotion.duration(mode,120,true)*1_000_000L,now);
    }
    public void snap(float position, float max) { transition.snap(clamp(position, max)); }
    private static float clamp(float value, float max) { return Math.max(0, Math.min(Math.max(0, max), value)); }
}
