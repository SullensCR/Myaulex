package myau.render.model;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlayerModelGaitTest {
    private final Object player = new Object(), world = new Object();

    private float sample(PlayerModelGait gait, int tick, float partial, double distance) {
        return gait.sample(player, world, tick, partial, 0, distance, 0, true, false, false, 1.24f);
    }

    @Test public void distanceControlsCadenceBeyondVanillaCap() {
        float slow = sample(new PlayerModelGait(), 1, 1, .2);
        float fast = sample(new PlayerModelGait(), 1, 1, .6);
        assertEquals(slow * 3, fast, 1e-6);
        assertEquals(-slow, sample(new PlayerModelGait(), 1, 1, -.2), 1e-6);
    }

    @Test public void repeatedFramesAndPartialTicksDoNotAdvanceClock() {
        PlayerModelGait gait = new PlayerModelGait();
        float half = sample(gait, 1, .5f, .2);
        assertEquals(half, sample(gait, 1, .5f, .2), 0);
        assertEquals(half * 2, sample(gait, 1, 1, .2), 1e-6);
        assertEquals(half * 3, sample(gait, 2, .5f, .2), 1e-6);
        assertEquals(half * 4, sample(gait, 3, 1, 0), 1e-6);
        assertEquals(0, gait.amount(), 0);
    }

    @Test public void steadyTravelHasSamePhaseWhenFramesSkipTicks() {
        PlayerModelGait dense = new PlayerModelGait(), sparse = new PlayerModelGait();
        sample(dense, 1, 1, .2); sample(sparse, 1, 1, .2);
        sample(dense, 2, 1, .2);
        assertEquals(sample(dense, 3, .5f, .2), sample(sparse, 3, .5f, .2), 1e-6);
    }

    @Test public void relocationAirAndSessionResetDoNotCreateSteps() {
        PlayerModelGait gait = new PlayerModelGait();
        assertEquals(0, sample(gait, 1, 1, 10), 0);
        assertEquals(0, gait.sample(player, world, 2, 1, 0, .2, 0, false, false, false, 1.24f), 0);
        sample(gait, 3, 1, .2);
        assertEquals(0, gait.sample(new Object(), world, 4, 1, 0, 0, 0, true, false, false, 1.24f), 0);
        sample(gait, 5, 1, .2);
        assertEquals(0, sample(gait, 30, 1, 0), 0);
    }

    @Test public void facingWrapsAcrossNorthWithoutTurningTowardTravel() {
        assertEquals(180, PlayerModelGait.facing(179, -179, .5f), 0);
        assertEquals(25, PlayerModelGait.facing(25, 25, .5f), 0);
        PlayerModelGait gait = new PlayerModelGait();
        assertTrue(gait.sample(player, world, 1, 1, .2, 0, 90, true, false, false, 1.24f) < 0);
    }
}
