package myau.render.model.preview;

import static org.junit.Assert.*;

import org.junit.Test;

/** Phase 1 gate: interactive time stepping is explicit, not wall-clock based. */
public class ModelPreviewAnimationTest {
    @Test public void pausePlayAndFixedStepsAreIndependentOfOrbit() {
        ModelPreviewAnimation animation = new ModelPreviewAnimation(2f, 0f);
        assertTrue(animation.playing());
        assertEquals(0f, animation.timeSeconds(), 0f);
        animation.advanceFrame();
        assertEquals(ModelPreviewAnimation.STEP_SECONDS, animation.timeSeconds(), 1e-6f);
        animation.pause();
        assertFalse(animation.playing());
        animation.advanceFrame();
        assertEquals(ModelPreviewAnimation.STEP_SECONDS, animation.timeSeconds(), 1e-6f);
        animation.stepForward();
        assertEquals(2 * ModelPreviewAnimation.STEP_SECONDS, animation.timeSeconds(), 1e-6f);
        animation.stepBackward();
        assertEquals(ModelPreviewAnimation.STEP_SECONDS, animation.timeSeconds(), 1e-6f);
        animation.toggle();
        assertTrue(animation.playing());
        animation.reset();
        assertEquals(0f, animation.timeSeconds(), 0f);
        assertTrue(animation.playing());
    }

    @Test public void stepsWrapAtTheDurationAndSeekWraps() {
        ModelPreviewAnimation animation = new ModelPreviewAnimation(1f, 1f - ModelPreviewAnimation.STEP_SECONDS);
        animation.stepForward();
        assertEquals(0f, animation.timeSeconds(), 1e-6f);
        animation.stepBackward();
        assertEquals(1f - ModelPreviewAnimation.STEP_SECONDS, animation.timeSeconds(), 1e-6f);
        animation.seek(2.5f);
        assertEquals(0.5f, animation.timeSeconds(), 1e-6f);
        animation.seek(-0.25f);
        assertEquals(0.75f, animation.timeSeconds(), 1e-6f);
    }

    @Test public void oneElapsedSecondAdvancesOneAnimationSecondAtAnyCadence() {
        // Interactive pacing: seconds must mean seconds regardless of
        // how many rendered updates happen per real second. The old
        // one-step-per-frame playback ran a 4 s track in ~2 s at the
        // viewer's Display.sync(60).
        for (int fps : new int[] {30, 60, 120}) {
            ModelPreviewAnimation animation = new ModelPreviewAnimation(4f, 0f);
            for (int i = 0; i < fps; i++) animation.advanceElapsed(1f / fps);
            assertEquals("fps=" + fps, 1f, animation.timeSeconds(), 2e-3f);
        }
        // Half a second at 120 fps is half an animation second, and a
        // full 4 s track loops back to neutral after 4 real seconds.
        ModelPreviewAnimation animation = new ModelPreviewAnimation(4f, 0f);
        for (int i = 0; i < 60; i++) animation.advanceElapsed(1f / 120f);
        assertEquals(0.5f, animation.timeSeconds(), 2e-3f);
        for (int i = 0; i < 420; i++) animation.advanceElapsed(1f / 120f);
        assertEquals(0f, animation.timeSeconds(), 2e-3f);
    }

    @Test public void accumulatorCarriesFractionalSteps() {
        ModelPreviewAnimation animation = new ModelPreviewAnimation(2f, 0f);
        animation.advanceElapsed(0f);
        assertEquals(0f, animation.timeSeconds(), 0f);
        animation.advanceElapsed(1f / 60f);
        assertEquals("half a step has not elapsed yet", 0f, animation.timeSeconds(), 0f);
        animation.advanceElapsed(1f / 60f);
        assertEquals(ModelPreviewAnimation.STEP_SECONDS, animation.timeSeconds(), 1e-6f);
        animation.advanceElapsed(1f);
        assertEquals(ModelPreviewAnimation.STEP_SECONDS + 1f, animation.timeSeconds(), 2e-3f);
    }

    @Test public void pausedElapsedTimeIsDiscardedAndStepsStayExact() {
        ModelPreviewAnimation animation = new ModelPreviewAnimation(1f, 0f);
        animation.pause();
        animation.advanceElapsed(1f);
        assertEquals(0f, animation.timeSeconds(), 0f);
        animation.play();
        animation.advanceElapsed(ModelPreviewAnimation.STEP_SECONDS);
        assertEquals(ModelPreviewAnimation.STEP_SECONDS, animation.timeSeconds(), 1e-6f);
        // Explicit single-frame steps are unaffected by the accumulator.
        animation.pause();
        animation.stepForward();
        assertEquals(2 * ModelPreviewAnimation.STEP_SECONDS, animation.timeSeconds(), 1e-6f);
        animation.stepBackward();
        assertEquals(ModelPreviewAnimation.STEP_SECONDS, animation.timeSeconds(), 1e-6f);
        animation.seek(1f - ModelPreviewAnimation.STEP_SECONDS);
        animation.play();
        animation.advanceElapsed(ModelPreviewAnimation.STEP_SECONDS);
        assertEquals(0f, animation.timeSeconds(), 1e-6f);
        assertThrows(IllegalArgumentException.class, () -> animation.advanceElapsed(-0.1f));
        assertThrows(IllegalArgumentException.class, () -> animation.advanceElapsed(Float.NaN));
    }

    @Test public void rejectsNonfiniteTimeAndBadDurations() {
        assertThrows(IllegalArgumentException.class, () -> new ModelPreviewAnimation(Float.NaN, 0));
        assertThrows(IllegalArgumentException.class, () -> new ModelPreviewAnimation(0, 0));
        ModelPreviewAnimation animation = new ModelPreviewAnimation(2f, 0f);
        assertThrows(IllegalArgumentException.class, () -> animation.seek(Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> animation.setDuration(-1));
    }
}
