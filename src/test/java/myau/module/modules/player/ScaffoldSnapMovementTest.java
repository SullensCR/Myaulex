package myau.module.modules.player;

import static org.junit.Assert.*;

import net.minecraft.util.MovementInput;
import org.junit.Test;

public class ScaffoldSnapMovementTest {
    @Test
    public void edgeProtectionUsesRealSneakAndVanillaInputScaling() {
        ScaffoldSnapMovement movement = new ScaffoldSnapMovement();
        MovementInput input = new MovementInput();
        input.moveForward = -1;
        input.moveStrafe = 1;
        movement.protectEdge(input, true, 170, 0, 0.2, 0.13F, (x, z) -> z > 0.25D);
        assertTrue(input.sneak);
        assertEquals(-0.3F, input.moveForward, 0);
        assertEquals(0.3F, input.moveStrafe, 0);
        assertTrue(
                "Vanilla stops sprint when the remapped forward input is below .8", input.moveForward < 0.8F);
    }

    @Test
    public void supportedTravelAndAirborneJumpKeepTheirInputs() {
        for (boolean eligible : new boolean[] {false, true}) {
            MovementInput input = new MovementInput();
            input.moveForward = 1;
            input.jump = !eligible;
            new ScaffoldSnapMovement().protectEdge(input, eligible, 0, 0, 0.2, 0.13F, (x, z) -> !eligible);
            assertFalse(input.sneak);
            assertEquals(1, input.moveForward, 0);
            assertEquals(!eligible, input.jump);
        }
        MovementInput takeoff = new MovementInput();
        takeoff.moveForward = 1;
        takeoff.jump = true;
        new ScaffoldSnapMovement().protectEdge(takeoff, true, 0, 0, 0.2, 0.13F, (x, z) -> true);
        assertFalse(takeoff.sneak);
    }

    @Test
    public void manualSneakIsNotScaledTwiceAndAutomaticSneakIsReleasedOnReset() {
        ScaffoldSnapMovement movement = new ScaffoldSnapMovement();
        PhysicalInput input = new PhysicalInput();
        input.moveForward = 0.3F;
        input.sneak = true;
        movement.protectEdge(input, true, 0, 0, 0.2, 0.13F, (x, z) -> true);
        assertEquals(0.3F, input.moveForward, 0);
        movement.reset();
        assertTrue(input.sneak); // The user owns this sneak.
        input.updatePlayerMoveState();
        movement.protectEdge(input, true, 0, 0, 0.2, 0.13F, (x, z) -> true);
        assertTrue(input.sneak);
        movement.reset();
        assertFalse(input.sneak);
        assertEquals(1, input.moveForward, 0);
    }

    private static final class PhysicalInput extends MovementInput {
        @Override
        public void updatePlayerMoveState() {
            moveForward = 1;
            moveStrafe = 0;
            sneak = false;
        }
    }
}
