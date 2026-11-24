package myau.module.modules.combat;

import org.junit.Test;
import static org.junit.Assert.*;

public class VelocityTest {
    @Test public void defaultsAndIntegerPercentageLimits() {
        var velocity = new Velocity();
        assertFalse(velocity.isEnabled());
        assertEquals("MOTION", velocity.mode.getModeString());
        assertTrue(velocity.allowExplosionVelocity.getValue());
        for (var slider : new myau.property.properties.PercentProperty[]{velocity.vertical, velocity.horizontal}) {
            assertEquals(Integer.valueOf(100), slider.getValue());
            assertEquals(Integer.valueOf(0), slider.getMinimum());
            assertEquals(Integer.valueOf(100), slider.getMaximum());
            assertTrue(slider.setValue(0));
            assertTrue(slider.setValue(100));
            assertFalse(slider.setValue(-1));
            assertFalse(slider.setValue(101));
            assertThrows(NumberFormatException.class, () -> slider.parseString("50.5"));
        }
        assertTrue(velocity.mode.parseString("REVERSE_MOTION"));
    }
}
