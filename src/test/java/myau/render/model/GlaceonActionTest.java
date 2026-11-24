package myau.render.model;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

/**
 * Milestone C resolver: priority, progress, transitions, and reset
 * behavior. Pure function tests with synthetic snapshots; the world
 * adapter feeds them live vanilla state copies in production.
 */
public class GlaceonActionTest {
    private static final Object PLAYER = new Object();
    private static final Object OTHER_PLAYER = new Object();
    private static final Object SWORD = new Object();
    private static final Object SNOWBALL = new Object();
    private static final Object STONE = new Object();
    private static final Object OTHER_SWORD_STACK = new Object();

    private static GlaceonAction.Snapshot base(boolean holding) {
        Object stack = holding ? SWORD : null;
        return new GlaceonAction.Snapshot(false, 0f, false, 0f, false, false, false, false, false,
                0f, 0f, null, 100, PLAYER, holding ? SWORD : null, holding, false, 0f, 0f, 0, stack);
    }

    private static GlaceonAction.Snapshot withSwing(boolean holding) {
        Object stack = holding ? SWORD : null;
        return new GlaceonAction.Snapshot(true, 0.4f, false, 0f, false, false, false, false, false,
                0f, 0f, null, 100, PLAYER, holding ? SWORD : null, holding, false, 0f, 0f, 0, stack);
    }

    private static GlaceonAction.Snapshot snap(boolean swingActive, float swingProgress,
            boolean hittingBlock, float breakDamage, boolean usingItem, boolean blockUse,
            boolean bowUse, boolean eatUse, boolean drinkUse, float useProgress, float bowDraw,
            GlaceonAction.Transient transient_, int ticks, Object owner, Object heldItem,
            boolean holding, boolean dead, float move, float partial, int heldSlot, Object heldStack) {
        return new GlaceonAction.Snapshot(swingActive, swingProgress, hittingBlock, breakDamage,
                usingItem, blockUse, bowUse, eatUse, drinkUse, useProgress, bowDraw, transient_,
                ticks, owner, heldItem, holding, dead, move, partial, heldSlot, heldStack);
    }

    // --- Priority ----------------------------------------------------

    @Test public void idleWhenNothingIsActive() {
        assertEquals(GlaceonAction.Kind.IDLE, GlaceonAction.resolve(base(true)).kind());
        assertEquals(GlaceonAction.Kind.IDLE, GlaceonAction.resolve(base(false)).kind());
    }

    @Test public void swingUsesInterpolatedSwingProgress() {
        GlaceonAction.Pose pose = GlaceonAction.resolve(withSwing(true));
        assertEquals(GlaceonAction.Kind.SWING, pose.kind());
        assertEquals(0.4f, pose.progress(), 1e-6f);
        assertTrue(pose.holding());
    }

    @Test public void bareSwingKeepsEmptyHolding() {
        assertFalse(GlaceonAction.resolve(withSwing(false)).holding());
    }

    @Test public void blockUseOutranksSwing() {
        GlaceonAction.Snapshot state = new GlaceonAction.Snapshot(true, 0.4f, false, 0f, true, true, false, false, false,
                0.9f, 0f, null, 100, PLAYER, SWORD, true, false, 0f, 0f, 0, SWORD);
        GlaceonAction.Pose pose = GlaceonAction.resolve(state);
        assertEquals(GlaceonAction.Kind.BLOCK, pose.kind());
        assertEquals(1f, pose.progress(), 1e-6f);
    }

    @Test public void eatOutranksThrowTransient() {
        GlaceonAction.Transient throwNow = new GlaceonAction.Transient(GlaceonAction.Kind.THROW, 99, PLAYER, 0, SNOWBALL, GlaceonAction.THROW_TICKS);
        GlaceonAction.Snapshot state = new GlaceonAction.Snapshot(false, 0f, false, 0f, true, false, false, true, false,
                0.5f, 0.3f, throwNow, 100, PLAYER, SNOWBALL, true, false, 0f, 0f, 0, SNOWBALL);
        GlaceonAction.Pose pose = GlaceonAction.resolve(state);
        assertEquals(GlaceonAction.Kind.EAT, pose.kind());
        assertFalse(GlaceonAction.extendsTransient(pose, throwNow));
    }

    @Test public void bowEatDrinkBlockResolveFromUseFlags() {
        GlaceonAction.Snapshot bow = new GlaceonAction.Snapshot(false, 0f, false, 0f, true, false, true, false, false,
                1f, 0.5f, null, 100, PLAYER, SWORD, true, false, 0f, 0f, 0, SWORD);
        assertEquals(GlaceonAction.Kind.BOW_DRAW, GlaceonAction.resolve(bow).kind());
        assertEquals(0.5f, GlaceonAction.resolve(bow).progress(), 1e-6f);
        GlaceonAction.Snapshot drink = new GlaceonAction.Snapshot(false, 0f, false, 0f, true, false, false, false, true,
                0.25f, 0f, null, 100, PLAYER, SWORD, true, false, 0f, 0f, 0, SWORD);
        assertEquals(GlaceonAction.Kind.DRINK, GlaceonAction.resolve(drink).kind());
    }

    @Test public void unrecognizedUseActionStaysIdleNotSwing() {
        GlaceonAction.Snapshot state = new GlaceonAction.Snapshot(true, 0.4f, false, 0f, true, false, false, false, false,
                0.5f, 0f, null, 100, PLAYER, SWORD, true, false, 0f, 0f, 0, SWORD);
        assertEquals(GlaceonAction.Kind.IDLE, GlaceonAction.resolve(state).kind());
    }

    // --- Swing/break/place ------------------------------------------

    @Test public void hittingBlockChopsAsBreakNotSwing() {
        GlaceonAction.Snapshot state = new GlaceonAction.Snapshot(true, 0.35f, true, 0.6f, false, false, false, false, false,
                0f, 0f, null, 100, PLAYER, STONE, true, false, 0f, 0f, 0, STONE);
        GlaceonAction.Pose pose = GlaceonAction.resolve(state);
        assertEquals(GlaceonAction.Kind.BREAK, pose.kind());
        assertEquals(0.35f, pose.progress(), 1e-6f);
    }

    @Test public void breakDamageProgressesWhenSwingIsBetweenRestarts() {
        GlaceonAction.Snapshot state = new GlaceonAction.Snapshot(false, 0f, true, 0.75f, false, false, false, false, false,
                0f, 0f, null, 100, PLAYER, STONE, true, false, 0f, 0f, 0, STONE);
        GlaceonAction.Pose pose = GlaceonAction.resolve(state);
        assertEquals(GlaceonAction.Kind.BREAK, pose.kind());
        assertEquals(0.75f, pose.progress(), 1e-6f);
    }

    @Test public void placeTransientUsesSwingProgress() {
        GlaceonAction.Transient place = new GlaceonAction.Transient(GlaceonAction.Kind.PLACE, 99, PLAYER, 0, STONE, 16);
        GlaceonAction.Snapshot state = new GlaceonAction.Snapshot(true, 0.3f, false, 0f, false, false, false, false, false,
                0f, 0f, place, 100, PLAYER, STONE, true, false, 0f, 0f, 0, STONE);
        GlaceonAction.Pose pose = GlaceonAction.resolve(state);
        assertEquals(GlaceonAction.Kind.PLACE, pose.kind());
        assertEquals(0.3f, pose.progress(), 1e-6f);
        assertTrue(GlaceonAction.extendsTransient(pose, place));
    }

    @Test public void placeEndsWhenSwingEnds() {
        GlaceonAction.Transient place = new GlaceonAction.Transient(GlaceonAction.Kind.PLACE, 99, PLAYER, 0, STONE, 16);
        GlaceonAction.Snapshot state = new GlaceonAction.Snapshot(false, 0f, false, 0f, false, false, false, false, false,
                0f, 0f, place, 100, PLAYER, STONE, true, false, 0f, 0f, 0, STONE);
        assertEquals(GlaceonAction.Kind.IDLE, GlaceonAction.resolve(state).kind());
    }

    @Test public void placeCancelsOnSlotOrStackChange() {
        GlaceonAction.Transient place = new GlaceonAction.Transient(GlaceonAction.Kind.PLACE, 99, PLAYER, 0, STONE, 16);
        GlaceonAction.Snapshot differentSlot = new GlaceonAction.Snapshot(true, 0.3f, false, 0f, false, false, false, false, false,
                0f, 0f, place, 100, PLAYER, STONE, true, false, 0f, 0f, 1, STONE);
        assertEquals(GlaceonAction.Kind.SWING, GlaceonAction.resolve(differentSlot).kind());
        GlaceonAction.Snapshot differentStack = new GlaceonAction.Snapshot(true, 0.3f, false, 0f, false, false, false, false, false,
                0f, 0f, place, 100, PLAYER, STONE, true, false, 0f, 0f, 0, OTHER_SWORD_STACK);
        assertEquals(GlaceonAction.Kind.SWING, GlaceonAction.resolve(differentStack).kind());
    }

    // --- Throw/release transients ------------------------------------

    @Test public void pendingBowReleaseExpiresWithoutWorldRendering() {
        GlaceonAction.Transient stale = new GlaceonAction.Transient(GlaceonAction.Kind.BOW_RELEASE, 100, PLAYER, 0, SWORD, 6);
        stale.awaitWorldRender();
        assertFalse(stale.expiredAt(105.5f));
        assertTrue(stale.expiredAt(106f));
        stale.startWorldRender(200f);
        assertTrue(stale.expiredAt(200f));

        GlaceonAction.Transient visible = new GlaceonAction.Transient(GlaceonAction.Kind.BOW_RELEASE, 100, PLAYER, 0, SWORD, 6);
        visible.awaitWorldRender();
        visible.startWorldRender(102.5f);
        assertEquals(0f, visible.progressAt(102.5f), 0f);
        assertFalse(visible.expiredAt(108f));
        assertTrue(visible.expiredAt(108.5f));
    }

    @Test public void throwProgressTracksTicksAndExpires() {
        GlaceonAction.Transient throwNow = new GlaceonAction.Transient(GlaceonAction.Kind.THROW, 98, PLAYER, 0, SNOWBALL, GlaceonAction.THROW_TICKS);
        GlaceonAction.Snapshot start = new GlaceonAction.Snapshot(false, 0f, false, 0f, false, false, false, false, false,
                0f, 0f, throwNow, 99, PLAYER, SNOWBALL, true, false, 0f, 0f, 0, SNOWBALL);
        GlaceonAction.Pose pose = GlaceonAction.resolve(start);
        assertEquals(GlaceonAction.Kind.THROW, pose.kind());
        assertEquals(1f / GlaceonAction.THROW_TICKS, pose.progress(), 1e-6f);
        GlaceonAction.Snapshot expired = new GlaceonAction.Snapshot(false, 0f, false, 0f, false, false, false, false, false,
                0f, 0f, throwNow, 98 + GlaceonAction.THROW_TICKS, PLAYER, SNOWBALL, true, false, 0f, 0f, 0, SNOWBALL);
        assertEquals(GlaceonAction.Kind.IDLE, GlaceonAction.resolve(expired).kind());
    }

    @Test public void throwProgressInterpolatesWithPartialTicks() {
        GlaceonAction.Transient throwNow = new GlaceonAction.Transient(GlaceonAction.Kind.THROW, 100, PLAYER, 0, SNOWBALL, GlaceonAction.THROW_TICKS);
        GlaceonAction.Snapshot atStart = new GlaceonAction.Snapshot(false, 0f, false, 0f, false, false, false, false, false,
                0f, 0f, throwNow, 101, PLAYER, SNOWBALL, true, false, 0f, 0f, 0, SNOWBALL);
        GlaceonAction.Snapshot midTick = new GlaceonAction.Snapshot(false, 0f, false, 0f, false, false, false, false, false,
                0f, 0f, throwNow, 101, PLAYER, SNOWBALL, true, false, 0f, 0.5f, 0, SNOWBALL);
        float p0 = GlaceonAction.resolve(atStart).progress();
        float pMid = GlaceonAction.resolve(midTick).progress();
        assertTrue("partial advances throw within one tick: " + p0 + " vs " + pMid, pMid > p0 + 0.05f);
        assertEquals((1f + 0.5f) / GlaceonAction.THROW_TICKS, pMid, 1e-6f);
    }

    @Test public void bowReleaseProgressInterpolatesAndCarriesStartContext() {
        GlaceonAction.Transient release = new GlaceonAction.Transient(GlaceonAction.Kind.BOW_RELEASE, 100, PLAYER, 0, SWORD,
                GlaceonAction.BOW_RELEASE_TICKS, 0.4f, 30f, -10f);
        GlaceonAction.Snapshot state = new GlaceonAction.Snapshot(false, 0f, false, 0f, false, false, false, false, false,
                0f, 0f, release, 101, PLAYER, SWORD, true, false, 0f, 0.5f, 0, SWORD);
        GlaceonAction.Pose pose = GlaceonAction.resolve(state);
        assertEquals(GlaceonAction.Kind.BOW_RELEASE, pose.kind());
        assertEquals((1f + 0.5f) / GlaceonAction.BOW_RELEASE_TICKS, pose.progress(), 1e-6f);
        assertEquals(0.4f, pose.bowStartDraw(), 1e-6f);
        assertEquals(30f, pose.bowStartYawDeg(), 1e-6f);
        assertEquals(-10f, pose.bowStartPitchDeg(), 1e-6f);
    }

    @Test public void transientCompletionBoundaryUsesFractionalTicks() {
        GlaceonAction.Transient throwNow = new GlaceonAction.Transient(GlaceonAction.Kind.THROW, 100, PLAYER, 0, SNOWBALL, GlaceonAction.THROW_TICKS);
        // One tick before expiry with partial just below the boundary: still active.
        GlaceonAction.Snapshot nearEnd = new GlaceonAction.Snapshot(false, 0f, false, 0f, false, false, false, false, false,
                0f, 0f, throwNow, 100 + GlaceonAction.THROW_TICKS - 1, PLAYER, SNOWBALL, true, false, 0f, 0.9f, 0, SNOWBALL);
        assertEquals(GlaceonAction.Kind.THROW, GlaceonAction.resolve(nearEnd).kind());
        // Next tick with any partial is expired.
        GlaceonAction.Snapshot done = new GlaceonAction.Snapshot(false, 0f, false, 0f, false, false, false, false, false,
                0f, 0f, throwNow, 100 + GlaceonAction.THROW_TICKS, PLAYER, SNOWBALL, true, false, 0f, 0f, 0, SNOWBALL);
        assertEquals(GlaceonAction.Kind.IDLE, GlaceonAction.resolve(done).kind());
    }

    @Test public void fractionalDrawAndConsumeUsePartialTicks() {
        assertEquals(0.525f, GlaceonAction.bowDraw(10.5f), 1e-6f);
        assertEquals(0.5f, GlaceonAction.consumeProgress(16f, 32f), 1e-6f);
        assertEquals(0.515625f, GlaceonAction.consumeProgress(16.5f, 32f), 1e-6f);
    }

    @Test public void switchingItemsOrPlayersCancelsThrow() {
        GlaceonAction.Transient throwNow = new GlaceonAction.Transient(GlaceonAction.Kind.THROW, 99, PLAYER, 0, SNOWBALL, GlaceonAction.THROW_TICKS);
        GlaceonAction.Snapshot switched = new GlaceonAction.Snapshot(false, 0f, false, 0f, false, false, false, false, false,
                0f, 0f, throwNow, 100, PLAYER, SWORD, true, false, 0f, 0f, 0, SWORD);
        assertEquals(GlaceonAction.Kind.IDLE, GlaceonAction.resolve(switched).kind());
        // Owner mismatch falls through to idle (the world adapter drops
        // non-owner slots before resolution; the resolver also guards).
        GlaceonAction.Snapshot other = new GlaceonAction.Snapshot(false, 0f, false, 0f, false, false, false, false, false,
                0f, 0f, throwNow, 100, OTHER_PLAYER, SNOWBALL, true, false, 0f, 0f, 0, SNOWBALL);
        assertEquals(GlaceonAction.Kind.IDLE, GlaceonAction.resolve(other).kind());
    }

    @Test public void sameItemDifferentStackCancels() {
        GlaceonAction.Transient throwNow = new GlaceonAction.Transient(GlaceonAction.Kind.THROW, 99, PLAYER, 0, SNOWBALL, GlaceonAction.THROW_TICKS);
        // Same Item type (heldItem SNOWBALL) but a different stack object
        // in the same slot cancels; same slot alone is not sufficient.
        GlaceonAction.Snapshot differentStack = new GlaceonAction.Snapshot(false, 0f, false, 0f, false, false, false, false, false,
                0f, 0f, throwNow, 100, PLAYER, SNOWBALL, true, false, 0f, 0f, 0, OTHER_SWORD_STACK);
        assertEquals(GlaceonAction.Kind.IDLE, GlaceonAction.resolve(differentStack).kind());
        // Different slot holding the same Item also cancels.
        GlaceonAction.Snapshot differentSlot = new GlaceonAction.Snapshot(false, 0f, false, 0f, false, false, false, false, false,
                0f, 0f, throwNow, 100, PLAYER, SNOWBALL, true, false, 0f, 0f, 1, SNOWBALL);
        assertEquals(GlaceonAction.Kind.IDLE, GlaceonAction.resolve(differentSlot).kind());
    }

    @Test public void consumingLastItemKeepsThrowForItsTicks() {
        GlaceonAction.Transient throwNow = new GlaceonAction.Transient(GlaceonAction.Kind.THROW, 99, PLAYER, 0, SNOWBALL, GlaceonAction.THROW_TICKS,
                1f, 0f, 0f, 0f, 0f, true);
        GlaceonAction.Snapshot state = new GlaceonAction.Snapshot(false, 0f, false, 0f, false, false, false, false, false,
                0f, 0f, throwNow, 100, PLAYER, null, false, false, 0f, 0f, 0, null);
        assertEquals(GlaceonAction.Kind.THROW, GlaceonAction.resolve(state).kind());
        assertFalse(GlaceonAction.resolve(state).holding());
    }

    @Test public void emptyHandInDifferentSlotDoesNotExtend() {
        GlaceonAction.Transient throwNow = new GlaceonAction.Transient(GlaceonAction.Kind.THROW, 99, PLAYER, 0, SNOWBALL, GlaceonAction.THROW_TICKS);
        GlaceonAction.Snapshot wrongSlot = new GlaceonAction.Snapshot(false, 0f, false, 0f, false, false, false, false, false,
                0f, 0f, throwNow, 100, PLAYER, null, false, false, 0f, 0f, 1, null);
        assertEquals(GlaceonAction.Kind.IDLE, GlaceonAction.resolve(wrongSlot).kind());
    }

    @Test public void bowReleaseIsDistinctAndExpires() {
        GlaceonAction.Transient release = new GlaceonAction.Transient(GlaceonAction.Kind.BOW_RELEASE, 100, PLAYER, 0, SWORD, GlaceonAction.BOW_RELEASE_TICKS);
        GlaceonAction.Snapshot state = new GlaceonAction.Snapshot(false, 0f, false, 0f, false, false, false, false, false,
                0f, 0f, release, 101, PLAYER, SWORD, true, false, 0f, 0f, 0, SWORD);
        assertEquals(GlaceonAction.Kind.BOW_RELEASE, GlaceonAction.resolve(state).kind());
        assertEquals(0.25f, GlaceonAction.resolve(state).progress(), 1e-6f);
        GlaceonAction.Snapshot done = new GlaceonAction.Snapshot(false, 0f, false, 0f, false, false, false, false, false,
                0f, 0f, release, 100 + GlaceonAction.BOW_RELEASE_TICKS, PLAYER, SWORD, true, false, 0f, 0f, 0, SWORD);
        assertEquals(GlaceonAction.Kind.IDLE, GlaceonAction.resolve(done).kind());
    }

    // --- Reset/death/invalid -----------------------------------------

    @Test public void deathReturnsToIdle() {
        GlaceonAction.Snapshot state = new GlaceonAction.Snapshot(true, 0.5f, false, 0f, true, false, true, false, false,
                1f, 1f, null, 100, PLAYER, SWORD, true, true, 0f, 0f, 0, SWORD);
        assertEquals(GlaceonAction.Kind.IDLE, GlaceonAction.resolve(state).kind());
    }

    @Test public void moveFactorClampsAndRejectsNonfinite() {
        GlaceonAction.Snapshot moving = new GlaceonAction.Snapshot(true, 0.5f, false, 0f, false, false, false, false, false,
                0f, 0f, null, 100, PLAYER, SWORD, true, false, 1.7f, 0f, 0, SWORD);
        assertEquals(1f, GlaceonAction.resolve(moving).moveFactor(), 1e-6f);
        assertThrows(IllegalArgumentException.class, () -> {
            GlaceonAction.Snapshot bad = new GlaceonAction.Snapshot(false, Float.NaN, false, 0f, false, false, false, false, false,
                    0f, 0f, null, 100, PLAYER, SWORD, true, false, 0f, 0f, 0, SWORD);
            GlaceonAction.resolve(bad);
        });
        assertThrows(IllegalArgumentException.class, () -> GlaceonAction.resolve(null));
        assertThrows(IllegalArgumentException.class, () -> GlaceonAction.consumeProgress(-1, 32));
        assertThrows(IllegalArgumentException.class, () -> GlaceonAction.consumeProgress(0, 0));
        assertThrows(IllegalArgumentException.class, () -> new GlaceonAction.Transient(GlaceonAction.Kind.SWING, 0, PLAYER, 0, SWORD, 6));
    }

    @Test public void bowDrawAndConsumeProgressUseExistingWindows() {
        assertEquals(0f, GlaceonAction.bowDraw(0), 1e-6f);
        assertEquals(0.5f, GlaceonAction.bowDraw(10), 1e-6f);
        assertEquals(1f, GlaceonAction.bowDraw(25), 1e-6f);
        assertEquals(0.5f, GlaceonAction.consumeProgress(16, 32), 1e-6f);
        assertEquals(0f, GlaceonAction.consumeProgress(0, 32), 1e-6f);
        assertEquals(1f, GlaceonAction.consumeProgress(32, 32), 1e-6f);
    }

    @Test public void clearingItemReturnsHoldingFalse() {
        GlaceonAction.Pose pose = GlaceonAction.resolve(base(false));
        assertEquals(GlaceonAction.Kind.IDLE, pose.kind());
        assertFalse(pose.holding());
    }
}
