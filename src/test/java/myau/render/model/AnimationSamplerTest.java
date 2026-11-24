package myau.render.model;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

/**
 * Phase 1 infrastructure gate: deterministic time sampling only.
 * These tests establish sampler order, boundaries and repeatability;
 * they do not claim Milestone B head motion.
 */
public class AnimationSamplerTest {
    @Test public void fourFramesAreQuarterProgressInOrder() {
        List<AnimationSampler.Sample> samples = AnimationSampler.fourFrames(2f);
        assertEquals(4, samples.size());
        float[] expectedProgress = {0f, 0.25f, 0.5f, 0.75f};
        float[] expectedTime = {0f, 0.5f, 1f, 1.5f};
        for (int i = 0; i < samples.size(); i++) {
            assertEquals(expectedProgress[i], samples.get(i).progress(), 1e-6f);
            assertEquals(expectedTime[i], samples.get(i).timeSeconds(), 1e-6f);
        }
        for (int i = 1; i < samples.size(); i++) {
            assertTrue(samples.get(i).timeSeconds() > samples.get(i - 1).timeSeconds());
        }
    }

    @Test public void evenFramesExcludeEndpointAndStayInUnitRange() {
        List<AnimationSampler.Sample> samples = AnimationSampler.evenFrames(4f, 12);
        assertEquals(12, samples.size());
        for (int i = 0; i < samples.size(); i++) {
            assertEquals(i / 12f, samples.get(i).progress(), 1e-6f);
            assertEquals(4f * i / 12f, samples.get(i).timeSeconds(), 1e-6f);
            assertTrue(samples.get(i).progress() >= 0f && samples.get(i).progress() < 1f);
        }
    }

    @Test public void externalOrderBoundariesAndSingleFrame() {
        assertEquals(1, AnimationSampler.evenFrames(2f, 1).size());
        assertEquals(0f, AnimationSampler.evenFrames(2f, 1).get(0).progress(), 0f);
        assertEquals(0f, AnimationSampler.fourFrames(2f).get(0).timeSeconds(), 0f);
        assertEquals(0f, AnimationSampler.progressAt(0f, 2f), 0f);
        assertEquals(0.5f, AnimationSampler.progressAt(1f, 2f), 1e-6f);
        assertEquals(0.25f, AnimationSampler.progressAt(2.5f, 2f), 1e-6f);
        assertEquals(0.75f, AnimationSampler.progressAt(-0.5f, 2f), 1e-6f);
        assertEquals(0f, AnimationSampler.progressAt(4f, 2f), 1e-6f);
    }

    @Test public void nonfiniteAndOutOfRangeInputsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> AnimationSampler.fourFrames(Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> AnimationSampler.fourFrames(Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> AnimationSampler.evenFrames(0f, 4));
        assertThrows(IllegalArgumentException.class, () -> AnimationSampler.evenFrames(-1f, 4));
        assertThrows(IllegalArgumentException.class, () -> AnimationSampler.evenFrames(61f, 4));
        assertThrows(IllegalArgumentException.class, () -> AnimationSampler.evenFrames(2f, 0));
        assertThrows(IllegalArgumentException.class, () -> AnimationSampler.evenFrames(2f, 121));
        assertThrows(IllegalArgumentException.class, () -> AnimationSampler.progressAt(Float.NaN, 2f));
        assertThrows(IllegalArgumentException.class, () -> AnimationSampler.progressAt(1f, Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> AnimationSampler.diagnosticYawDegrees(Float.POSITIVE_INFINITY, 2f));
    }

    @Test public void samplingIsRepeatableAndImmutable() {
        List<AnimationSampler.Sample> first = AnimationSampler.evenFrames(3f, 8);
        List<AnimationSampler.Sample> second = AnimationSampler.evenFrames(3f, 8);
        assertEquals(first, second);
        assertThrows(UnsupportedOperationException.class,
                () -> first.add(new AnimationSampler.Sample(0, 0)));
    }

    @Test public void diagnosticTrackIsDeterministicAndBounded() {
        assertEquals(0f, AnimationSampler.diagnosticYawDegrees(0f, 2f), 1e-5f);
        assertEquals(30f, AnimationSampler.diagnosticYawDegrees(0.5f, 2f), 1e-4f);
        assertEquals(0f, AnimationSampler.diagnosticYawDegrees(1f, 2f), 1e-5f);
        assertEquals(-30f, AnimationSampler.diagnosticYawDegrees(1.5f, 2f), 1e-4f);
        assertEquals(0f, AnimationSampler.diagnosticYawDegrees(2f, 2f), 1e-5f);
        for (int i = 0; i < 64; i++) {
            float yaw = AnimationSampler.diagnosticYawDegrees(i * 2f / 64f, 2f);
            assertTrue(Math.abs(yaw) <= 30.001f);
            assertEquals(yaw, AnimationSampler.diagnosticYawDegrees(i * 2f / 64f, 2f), 0f);
        }
    }
}
