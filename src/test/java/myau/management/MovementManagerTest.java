package myau.management;

import static org.junit.Assert.*;

import org.junit.Test;

public class MovementManagerTest {
    @Test
    public void attackPositionReportsNeedTheMovementOwnersPermissionAndExpireWithItsClaim() {
        var movement = new MovementManager();
        Object owner = new Object(), competitor = new Object();
        assertTrue(movement.allowsAttackPositionReports());
        movement.allowAttackPositionReports(competitor);
        assertTrue(movement.claim(owner));
        assertFalse(movement.allowsAttackPositionReports());
        movement.allowAttackPositionReports(competitor);
        assertFalse(movement.allowsAttackPositionReports());
        movement.allowAttackPositionReports(owner);
        assertTrue(movement.allowsAttackPositionReports());
        assertFalse(movement.claim(competitor));
        assertSame(owner, movement.owner());
        movement.releaseOwner(competitor);
        assertTrue(movement.allowsAttackPositionReports());
        movement.releaseOwner(owner);
        assertTrue(movement.claim(competitor));
        assertFalse(movement.allowsAttackPositionReports());
        movement.allowAttackPositionReports(competitor);
        movement.reset();
        assertTrue(movement.claim(owner));
        assertFalse(movement.allowsAttackPositionReports());
    }

    @Test
    public void walkingGroundOverrideRequiresOwnershipAndExpiresOnReleaseOrReset() {
        var movement = new MovementManager();
        Object owner = new Object(), competitor = new Object();
        assertTrue(movement.walkingOnGround(true));
        assertFalse(movement.walkingOnGround(false));
        movement.walkingOnGround(owner, false);
        assertTrue(movement.walkingOnGround(true));

        assertTrue(movement.claim(owner));
        movement.walkingOnGround(competitor, false);
        assertTrue(movement.walkingOnGround(true));
        movement.walkingOnGround(owner, false);
        assertFalse(movement.walkingOnGround(true));
        movement.releaseOwner(competitor);
        assertFalse(movement.walkingOnGround(true));
        movement.releaseOwner(owner);
        assertTrue(movement.walkingOnGround(true));
        assertFalse(movement.walkingOnGround(false));

        assertTrue(movement.claim(competitor));
        movement.walkingOnGround(competitor, true);
        assertTrue(movement.walkingOnGround(false));
        movement.reset();
        assertFalse(movement.walkingOnGround(false));
    }
}
