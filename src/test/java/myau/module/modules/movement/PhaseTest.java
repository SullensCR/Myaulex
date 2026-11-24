package myau.module.modules.movement;

import myau.management.MovementManager;
import org.junit.Test;
import static org.junit.Assert.*;

public class PhaseTest {
    @Test public void defaultsAndExclusivePhysicsPolicy() {
        var phase = new Phase();
        assertFalse(phase.isEnabled());
        assertEquals("NCP", phase.mode.getModeString());
        var movement = new MovementManager();
        Object other = new Object();
        assertTrue(movement.claim(other));
        movement.phase(phase, true);
        assertFalse(movement.phase());
        movement.releaseOwner(phase);
        assertTrue(movement.owns(other));
        movement.releaseOwner(other);
        assertTrue(movement.claim(phase));
        movement.phase(phase, true);
        assertTrue(movement.phaseFlight());
        movement.reset();
        assertFalse(movement.phase());
        assertFalse(movement.phaseFlight());
    }
}
