package myau.module.modules.movement;

import myau.events.MoveEvent;
import org.junit.Test;
import static org.junit.Assert.*;

public class SpeedTest {
    @Test public void sigmaStagesPotionsAndCorrectionSlowdown() {
        assertEquals(0.64, Speed.hypixelSpeed(0, 0, false, false, false), 1e-12);
        assertEquals(0.4145, Speed.hypixelSpeed(1, 0, false, false, false), 1e-12);
        assertEquals(0.4065, Speed.hypixelSpeed(2, 0, false, false, false), 1e-12);
        assertEquals(0.2873, Speed.hypixelSpeed(100, 0, false, false, false), 1e-12);
        assertEquals(0.777752, Speed.hypixelSpeed(0, 1, false, false, false), 1e-12);
        assertEquals(0, Speed.hypixelSpeed(0, 0, true, true, false), 0);
        assertEquals(0.2, Speed.hypixelSpeed(3, 0, true, true, false), 0);
        assertEquals(0.2873, Speed.hypixelSpeed(3, 0, false, false, true), 1e-12);
    }

    @Test public void sigmaDirectionKeepsDiagonalMagnitudeAndVerticalMotion() {
        var move = new MoveEvent(9, 0.407, 9);
        Speed.setMotion(move, 0.5, 1, 1, 0);
        assertEquals(0.5, Math.hypot(move.x, move.z), 1e-12);
        assertEquals(Math.sqrt(0.125), move.x, 1e-12);
        assertEquals(Math.sqrt(0.125), move.z, 1e-12);
        assertEquals(0.407, move.y, 0);
        Speed.setMotion(move, 0.5, -1, 0, 90);
        assertEquals(0.5, move.x, 1e-12);
        Speed.setMotion(move, 0.5, 0, 0, 0);
        assertEquals(0, move.x, 0);
        assertEquals(0, move.z, 0);
    }

    @Test public void moduleDefaultsToHypixelAndDisabled() {
        var speed = new Speed();
        assertFalse(speed.isEnabled());
        assertFalse(speed.lagBack.getValue());
        assertEquals("Hypixel", speed.mode.getModeString());
    }
}
