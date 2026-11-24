package myau.module.modules.player;

import static org.junit.Assert.*;

import org.junit.Test;

public class ScaffoldSnapRotationTest {
    @Test
    public void placementHoldsUntilMovementConsumesItThenReturnsBeforeAnotherAim() {
        var snap = new ScaffoldSnapRotation();
        snap.initialize(0, 0);
        snap.aim(170, 75);
        assertFalse(snap.canPlace());
        snap.onMovement(true, 170, 75);
        assertTrue(snap.canPlace());
        snap.placementAttempt();
        snap.onPlacementPacket();
        assertEquals(ScaffoldSnapRotation.Phase.HOLD, snap.phase());
        snap.onMovement(false, 0, 0);
        assertEquals(ScaffoldSnapRotation.Phase.RETURN, snap.phase());
        assertFalse(snap.holdsRotation());
        snap.onMovement(true, 0, 0);
        assertEquals(ScaffoldSnapRotation.Phase.IDLE, snap.phase());
        assertFalse(snap.accepts(170, 75));
        assertTrue(snap.accepts(169, 75));
        snap.reset();
        assertEquals(ScaffoldSnapRotation.Phase.IDLE, snap.phase());
        snap.initialize(0, 0);
        assertTrue(snap.accepts(170, 75));
    }
    @Test
    public void yawWrappingAndPitchRefinementKeepTheSamePhysicsYaw() {
        var snap = new ScaffoldSnapRotation();
        snap.initialize(0, 0);
        snap.aim(170, 75);
        snap.retargetPitch(65);
        assertEquals(170, snap.yaw(), 0);
        snap.onMovement(true, -190, 65);
        assertTrue(snap.canPlace());
        assertTrue(snap.matches(530, 65));
        assertFalse(snap.matches(531, 65));
        assertFalse(snap.accepts(Float.NaN, 65));
    }
    @Test
    public void wrongLookAbortsRatherThanPlacingWithAnotherRotation() {
        var snap = new ScaffoldSnapRotation();
        snap.initialize(0, 0);
        snap.aim(170, 75);
        snap.onMovement(true, 30, 40);
        assertFalse(snap.canPlace());
        assertEquals(ScaffoldSnapRotation.Phase.RETURN, snap.phase());
    }
    @Test
    public void anUnconfirmedReportedLookIsNeverEnoughToPlace() {
        var snap = new ScaffoldSnapRotation();
        snap.initialize(170, 75);
        assertFalse(snap.accepts(170, 75));
        snap.aim(169, 75);
        snap.onMovement(false, 0, 0);
        assertFalse(snap.canPlace());
        snap.reset();
        snap.initialize(170, 75);
        assertFalse(snap.accepts(170, 75));
    }
}
