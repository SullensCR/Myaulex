package myau.module.modules.movement;

import myau.management.MovementManager;
import org.junit.Test;
import static org.junit.Assert.*;

public class FlightTest {
    @Test public void defaultsMotionSliderBoundsAndOwnership() {
        var flight = new Flight();
        assertFalse(flight.isEnabled());
        assertArrayEquals(new String[]{"ABILITY", "NCP", "MOTION"}, flight.mode.getModes());
        for (var slider : new myau.property.properties.IntProperty[]{flight.vertical, flight.horizontal}) {
            assertEquals(Integer.valueOf(0), slider.getMinimum());
            assertEquals(Integer.valueOf(30), slider.getMaximum());
            assertTrue(slider.setValue(0));
            assertTrue(slider.setValue(30));
            assertFalse(slider.setValue(-1));
            assertFalse(slider.setValue(31));
            assertThrows(NumberFormatException.class, () -> slider.parseString("1.5"));
        }
        var movement = new MovementManager();
        Object other = new Object();
        movement.claim(other);
        movement.abilityFlight(flight);
        movement.walkingYOffset(flight, 0.001);
        assertFalse(movement.abilityFlight());
        assertEquals(0, movement.walkingYOffset(), 0);
        movement.releaseOwner(other);
        movement.claim(flight);
        movement.abilityFlight(flight);
        movement.walkingYOffset(flight, 0.001);
        assertTrue(movement.abilityFlight());
        assertEquals(0.001, movement.walkingYOffset(), 0);
        movement.reset();
        assertFalse(movement.abilityFlight());
        assertEquals(0, movement.walkingYOffset(), 0);
    }
}
