package myau.render.ui;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Screen-owned scalar tracks. Stable keys keep visual state independent of rebuilt layout records. */
public final class UiMotion {
    private static final long AVAILABILITY_DURATION_MILLIS = 180;
    public enum Mode {
        FULL, REDUCED, OFF;
        public static Mode from(int value) { return value == 1 ? REDUCED : value == 2 ? OFF : FULL; }
    }
    private final Map<Object, UiTransition> tracks = new HashMap<>();
    private Mode mode = Mode.FULL;
    public Mode mode() { return mode; }
    public void setMode(Mode mode) {
        java.util.Objects.requireNonNull(mode);
        if (this.mode != mode) { tracks.values().forEach(UiTransition::finish); this.mode = mode; }
    }
    /** Full/Off policy for the single Reduce motion toggle. */
    public static Mode policy(boolean reduceMotion) {
        return reduceMotion ? Mode.OFF : Mode.FULL;
    }
    public static Mode clientPolicy() {
        return myau.Myau.ready()?policy(myau.Myau.settings().reduceMotion.getValue()):Mode.FULL;
    }
    public static long duration(Mode mode, long fullMillis, boolean spatial) {
        if (fullMillis < 0) throw new IllegalArgumentException("Negative duration");
        return mode == Mode.OFF || mode == Mode.REDUCED && spatial ? 0 : mode == Mode.REDUCED ? 100 : fullMillis;
    }
    public float value(Object key, float target, long durationMillis, boolean spatial, long nowNanos) {
        return value(key, target, durationMillis, spatial, nowNanos, false);
    }
    float value(Object key, float target, long durationMillis, boolean spatial, long nowNanos, boolean easeOut) {
        UiTransition track = tracks.computeIfAbsent(key, ignored -> new UiTransition(1, target));
        track.set(target, duration(mode, durationMillis, spatial) * 1_000_000L, nowNanos, easeOut);
        return track.value(nowNanos);
    }
    /**
     * Reversible, non-spatial transition for enabled/disabled UI treatment. A new track starts
     * at the current state so a row does not animate from the wrong state on first appearance.
     */
    public float availability(Object key, boolean available, long nowNanos) {
        float target = available ? 1 : 0;
        UiTransition track = tracks.computeIfAbsent(key, ignored -> new UiTransition(1, target));
        track.set(target, duration(mode, AVAILABILITY_DURATION_MILLIS, false) * 1_000_000L, nowNanos);
        return track.value(nowNanos);
    }
    public void reset(Object key, float value) { tracks.computeIfAbsent(key, ignored -> new UiTransition(1, value)).snap(value); }
    public boolean isSettled(Object key, long now) { UiTransition t = tracks.get(key); return t == null || t.isSettled(now); }
    public void retainKeys(Set<?> keys) { tracks.keySet().retainAll(keys); }
    public void clear() { tracks.clear(); }
    public static int alpha(int color, float amount) {
        return (color & 0xffffff) | Math.round((color >>> 24) * Math.max(0, Math.min(1, amount))) << 24;
    }
}
