package myau.render.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Deterministic animation-time sampling for the hidden model preview.
 *
 * <p>Pure and rendering-free: every method maps explicit times to
 * progress values in {@code [0,1)} without sampling the wall clock,
 * sleeping, or allocating beyond the returned sample list. The same
 * inputs always yield the same outputs, so captures and tests are
 * reproducible. The {@code --sequence} viewer mode steps camera yaw
 * and is not animation capture; timed animation captures use the
 * {@code --animation-sequence}/{@code --animation-time} options with
 * a fixed camera and this sampler's times.
 */
public final class AnimationSampler {
    /** One timed pose sample: an explicit time and its wrapped progress. */
    public record Sample(float timeSeconds, float progress) { }

    /** Default duration for the reproducible four-frame sample. */
    public static final float FOUR_FRAME_DURATION_SECONDS = 2.0f;
    public static final int FOUR_FRAME_COUNT = 4;
    public static final float MAX_DURATION_SECONDS = 60f;
    public static final int MAX_FRAMES = 120;

    private AnimationSampler() { }

    /** Reproducible four frames at 0%, 25%, 50% and 75% progress. */
    public static List<Sample> fourFrames(float durationSeconds) {
        return evenFrames(durationSeconds, FOUR_FRAME_COUNT);
    }

    /**
     * {@code count} evenly spaced samples across {@code durationSeconds}
     * with progress {@code i/count} for frame {@code i}; the endpoint
     * {@code 1.0} is excluded so loops return to the start without a
     * duplicate frame. Times are in strictly increasing order.
     */
    public static List<Sample> evenFrames(float durationSeconds, int count) {
        requireDuration(durationSeconds);
        requireCount(count);
        List<Sample> samples = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            float progress = i / (float) count;
            samples.add(new Sample(durationSeconds * progress, progress));
        }
        return List.copyOf(samples);
    }

    /** Wrapped progress of a time in {@code [0,1)}; time may exceed the duration. */
    public static float progressAt(float timeSeconds, float durationSeconds) {
        if (!Float.isFinite(timeSeconds)) throw new IllegalArgumentException("Animation time must be a finite number");
        requireDuration(durationSeconds);
        float wrapped = timeSeconds % durationSeconds;
        if (wrapped < 0) wrapped += durationSeconds;
        // Guard the modulo round-off at the wrap point.
        if (wrapped >= durationSeconds) wrapped = 0f;
        return wrapped / durationSeconds;
    }

    /** Wrapped time in {@code [0,duration)} for an explicit time. */
    public static float wrapTime(float timeSeconds, float durationSeconds) {
        if (!Float.isFinite(timeSeconds)) throw new IllegalArgumentException("Animation time must be a finite number");
        requireDuration(durationSeconds);
        float wrapped = timeSeconds % durationSeconds;
        if (wrapped < 0) wrapped += durationSeconds;
        if (wrapped >= durationSeconds) wrapped = 0f;
        return wrapped;
    }

    /**
     * Minimal diagnostic pose track for sampler/viewer plumbing only:
     * a gentle yaw sway peaking 30 degrees at mid-duration. It exists
     * so timed capture can be proven to move a pose deterministically
     * before Milestone B's head/neck track; it is not a production
     * head-look curve.
     */
    public static float diagnosticYawDegrees(float timeSeconds, float durationSeconds) {
        float progress = progressAt(timeSeconds, durationSeconds);
        return (float) (30.0 * Math.sin(progress * 2.0 * Math.PI));
    }

    public static void requireDuration(float durationSeconds) {
        if (!Float.isFinite(durationSeconds) || durationSeconds <= 0f || durationSeconds > MAX_DURATION_SECONDS) {
            throw new IllegalArgumentException("Animation duration must be a finite number from 0 to 60 seconds");
        }
    }

    public static void requireCount(int count) {
        if (count < 1 || count > MAX_FRAMES) {
            throw new IllegalArgumentException("Animation frames must be between 1 and " + MAX_FRAMES);
        }
    }
}
