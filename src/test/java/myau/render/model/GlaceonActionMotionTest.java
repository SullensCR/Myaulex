package myau.render.model;

import static org.junit.Assert.*;

import org.junit.Test;

/** Deterministic action tracks: endpoints, coverage, repeatability. */
public class GlaceonActionMotionTest {
    @Test public void allActionTracksSampleByProgress() {
        for (String track : new String[] {"swing", "break", "place", "throw", "bowrelease", "bow", "block", "eat", "drink"}) {
            assertTrue(track, GlaceonActionMotion.isActionTrack(track));
            GlaceonActionMotion.Pose start = GlaceonActionMotion.sampleProgress(track, 0f);
            GlaceonActionMotion.Pose end = GlaceonActionMotion.sampleProgress(track, 1f);
            assertNotNull(track, start.kind());
            assertEquals(track + " start", 0f, start.progress(), 1e-6f);
            if (!"block".equals(track) && !"bow".equals(track)) {
                assertEquals(track + " end", 1f, end.progress(), 1e-6f);
            }
        }
    }

    @Test public void bowTrackRampsThenHolds() {
        assertEquals(0f, GlaceonActionMotion.sampleProgress("bow", 0f).progress(), 1e-6f);
        assertEquals(0.5f, GlaceonActionMotion.sampleProgress("bow", 0.4f).progress(), 1e-4f);
        assertEquals(1f, GlaceonActionMotion.sampleProgress("bow", 0.8f).progress(), 1e-6f);
        assertEquals(1f, GlaceonActionMotion.sampleProgress("bow", 1f).progress(), 1e-6f);
    }

    @Test public void timeSamplingIsDeterministic() {
        for (int i = 0; i < 16; i++) {
            float time = i * 0.5f / 16f;
            assertEquals(GlaceonActionMotion.sample("throw", time, 0.5f),
                    GlaceonActionMotion.sample("throw", time, 0.5f));
            assertEquals(GlaceonActionMotion.sample("bow", time, 2f).progress(),
                    GlaceonActionMotion.sample("bow", time + 2f, 2f).progress(), 0f);
        }
        assertEquals(GlaceonAction.Kind.THROW, GlaceonActionMotion.sample("throw", 0f, 0.7f).kind());
        assertEquals(GlaceonAction.Kind.BOW_DRAW, GlaceonActionMotion.sample("bow", 0f, 2f).kind());
    }

    @Test public void defaultDurationsArePositiveAndValid() {
        for (String track : new String[] {"swing", "break", "place", "throw", "bowrelease", "bow", "block", "eat", "drink"}) {
            float duration = GlaceonActionMotion.defaultDuration(track);
            assertTrue(track + " duration", duration > 0f);
            AnimationSampler.requireDuration(duration);
        }
    }

    @Test public void invalidInputsAreRejected() {
        assertFalse(GlaceonActionMotion.isActionTrack("look"));
        assertFalse(GlaceonActionMotion.isActionTrack("diagnostic"));
        assertThrows(IllegalArgumentException.class, () -> GlaceonActionMotion.sample("look", 0f, 2f));
        assertThrows(IllegalArgumentException.class, () -> GlaceonActionMotion.sample("unknown", 0f, 2f));
        assertThrows(IllegalArgumentException.class, () -> GlaceonActionMotion.sample(null, 0f, 2f));
        assertThrows(IllegalArgumentException.class, () -> GlaceonActionMotion.sample("swing", Float.NaN, 2f));
        assertThrows(IllegalArgumentException.class, () -> GlaceonActionMotion.sampleProgress("swing", Float.NaN));
    }
}
