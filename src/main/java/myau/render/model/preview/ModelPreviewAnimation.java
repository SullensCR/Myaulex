package myau.render.model.preview;

import myau.render.model.AnimationSampler;

/**
 * Timed pose state for the hidden preview, independent of the orbit
 * camera in {@link ModelPreviewView}. Interactive playback advances
 * by <em>elapsed real seconds</em> through a fixed-step accumulator
 * ({@link #advanceElapsed(float)}): the animation moves in fixed
 * 1/30 s steps, but how many steps elapse depends on how much real
 * time passed, so one real second always advances one animation
 * second regardless of the render cadence (30/60/120 fps all agree).
 * Captures and the explicit {@code ,}/{@code .} single-frame steps
 * use explicit times/steps only and never depend on wall-clock
 * delays. The orbit sequence (--sequence) does not use this state.
 */
public final class ModelPreviewAnimation {
    /** Fixed playback step (seconds of animation per step). */
    public static final float STEP_SECONDS = 1f / 30f;
    public static final float DEFAULT_DURATION_SECONDS = AnimationSampler.FOUR_FRAME_DURATION_SECONDS;
    /** Double step for accumulator math; the float step is 5e-8 too large for exact 1 s accounting. */
    private static final double STEP_DOUBLE = 1.0 / 30.0;

    private float durationSeconds;
    private double timeSeconds;
    private boolean playing = true;
    /** Fractional-step carry, in seconds; kept in double to avoid drift. */
    private double accumulator;

    public ModelPreviewAnimation(float durationSeconds, float timeSeconds) {
        AnimationSampler.requireDuration(durationSeconds);
        if (!Float.isFinite(timeSeconds)) throw new IllegalArgumentException("Animation time must be a finite number");
        this.durationSeconds = durationSeconds;
        this.timeSeconds = wrapDouble(timeSeconds);
    }

    private double wrapDouble(double time) {
        double duration = durationSeconds;
        double wrapped = time % duration;
        if (wrapped < 0) wrapped += duration;
        if (wrapped >= duration || duration - wrapped < 1e-6) wrapped = 0;
        return wrapped;
    }

    public float durationSeconds() {
        return durationSeconds;
    }

    public float timeSeconds() {
        return (float) timeSeconds;
    }

    public float progress() {
        return AnimationSampler.progressAt((float) timeSeconds, durationSeconds);
    }

    public boolean playing() {
        return playing;
    }

    public void pause() {
        playing = false;
    }

    public void play() {
        playing = true;
    }

    public void toggle() {
        playing = !playing;
    }

    /** Advance one fixed step; wraps at the duration. */
    public void stepForward() {
        accumulator = 0;
        timeSeconds = wrapDouble(timeSeconds + STEP_DOUBLE);
    }

    /** Step back one fixed step; wraps at the duration. */
    public void stepBackward() {
        accumulator = 0;
        timeSeconds = wrapDouble(timeSeconds - STEP_DOUBLE);
    }

    /**
     * Advance one fixed step when playing. This is an explicit
     * single-frame step, <em>not</em> per-render-frame pacing: callers
     * that render at a variable cadence must use
     * {@link #advanceElapsed(float)} so seconds mean seconds.
     */
    public void advanceFrame() {
        if (playing) stepForward();
    }

    /**
     * Advance playback by {@code elapsedSeconds} of real time, in
     * whole fixed steps, carrying any fractional remainder to the
     * next call. While paused the elapsed time is discarded, so
     * resume does not jump. Nonfinite or negative elapsed values are
     * rejected.
     */
    public void advanceElapsed(float elapsedSeconds) {
        if (!Float.isFinite(elapsedSeconds) || elapsedSeconds < 0f) {
            throw new IllegalArgumentException("Elapsed animation time must be a finite, non-negative number");
        }
        if (!playing) return;
        accumulator += elapsedSeconds;
        if (accumulator < STEP_DOUBLE) return;
        long steps = (long) Math.floor(accumulator / STEP_DOUBLE);
        if (steps <= 0) return;
        accumulator -= steps * STEP_DOUBLE;
        // Clamp round-off at the carry boundary; floor() already
        // guarantees the remainder is in [0, STEP_DOUBLE).
        if (accumulator < 0) accumulator = 0;
        timeSeconds = wrapDouble(timeSeconds + steps * STEP_DOUBLE);
    }

    public void seek(float timeSeconds) {
        if (!Float.isFinite(timeSeconds)) throw new IllegalArgumentException("Animation time must be a finite number");
        accumulator = 0;
        this.timeSeconds = wrapDouble(timeSeconds);
    }

    public void setDuration(float durationSeconds) {
        AnimationSampler.requireDuration(durationSeconds);
        this.durationSeconds = durationSeconds;
        accumulator = 0;
        this.timeSeconds = wrapDouble(timeSeconds);
    }

    public void reset() {
        accumulator = 0;
        timeSeconds = 0;
        playing = true;
    }
}
