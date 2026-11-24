package myau.module.modules.utilities;

import static org.junit.Assert.*;

import java.util.HashSet;
import java.util.Set;
import myau.module.modules.utilities.bridge.BridgeAssistState;
import myau.util.math.RotationMath;
import myau.util.math.RotationRandom;
import net.minecraft.util.*;
import org.junit.Test;

public class BridgeAssistStateTest {
    private static RotationRandom random() { return new RotationRandom(1, 2, 3, 4); }
    private static BridgeAssistState.Settings settings() {
        var settings = new BridgeAssistState.Settings(); settings.edge = .2F; settings.unsneak = 3;
        settings.select = 1; return settings;
    }
    private static class Input implements BridgeAssistState.Input {
        boolean ready = true, physical, sneak, ground = true, block = true;
        boolean back, forwardKey, left, right;
        int restores; float pitch = 70, yaw, forward;
        double vertical;
        AxisAlignedBB box = new AxisAlignedBB(.7, 1, .7, 1.3, 2.8, 1.3);
        final Set<BlockPos> supported = new HashSet<>(), checked = new HashSet<>();
        MovingObjectPosition hit;
        @Override public boolean ready() { return ready; }
        @Override public boolean physicalSneak() { return physical; }
        @Override public boolean sneak() { return sneak; }
        @Override public boolean ground() { return ground; }
        @Override public boolean block() { return block; }
        @Override public float pitch() { return pitch; }
        @Override public float yaw() { return yaw; }
        @Override public float forward() { return forward; }
        @Override public double vertical() { return vertical; }
        @Override public AxisAlignedBB box() { return box; }
        @Override public double[] velocity() { return new double[] {0, vertical, 0}; }
        @Override public boolean backward() { return back; }
        @Override public boolean forwardKey() { return forwardKey; }
        @Override public boolean left() { return left; }
        @Override public boolean right() { return right; }
        @Override public float speed() { return 0; }
        @Override public boolean air(int x, int y, int z) { var pos = new BlockPos(x, y, z); checked.add(pos); return !supported.contains(pos); }
        @Override public void sneak(boolean value) { sneak = value; }
        @Override public void restore() { restores++; sneak = physical; }
        @Override public MovingObjectPosition hit() { return hit; }
        @Override public Vec3 position() { return new Vec3(.5, 1, .5); }
    }

    @Test public void footprintRequiresAllFourCornersAirAndFloorsNegativePositions() {
        var state = new BridgeAssistState.State(); var input = new Input(); var settings = settings();
        assertTrue(state.footprintAir(input, settings, random(), 100));
        assertEquals(Set.of(new BlockPos(0, 0, 0), new BlockPos(0, 0, 1), new BlockPos(1, 0, 0), new BlockPos(1, 0, 1)), input.checked);
        input.supported.add(new BlockPos(1, 0, 1));
        assertFalse(state.footprintAir(input, settings, random(), 100));
        input.box = input.box.offset(-2, 0, -2); input.checked.clear();
        assertTrue(state.footprintAir(input, settings, random(), 100));
        assertTrue(input.checked.contains(new BlockPos(-2, 0, -2)));
    }

    @Test public void edgeSneaksThenSupportedGroundReleasesWithFractionalDelay() {
        var state = new BridgeAssistState.State(); var input = new Input(); var settings = settings();
        settings.unsneak = 2.5F;
        state.update(input, settings, random(), 100); assertTrue(input.sneak);
        input.supported.add(new BlockPos(0, 0, 0));
        state.update(input, settings, random(), 100.05); assertFalse(input.sneak);
        assertEquals(1.5F, state.countdown, 0);
        input.supported.clear();
        state.update(input, settings, random(), 100.1); assertTrue(input.sneak);
        input.supported.add(new BlockPos(0, 0, 0));
        state.update(input, settings, random(), 100.15); assertTrue(input.sneak);
        state.update(input, settings, random(), 100.2); assertFalse(input.sneak);
    }

    @Test public void physicalSneakEqualityAndHoldingGracePreserveActionGateOrdering() {
        var state = new BridgeAssistState.State(); var input = new Input(); var settings = settings();
        state.update(input, settings, random(), 100); assertTrue(state.owned);
        input.physical = true;
        state.update(input, settings, random(), 100); assertFalse(state.owned); assertEquals(1, input.restores);
        input.physical = false; settings.requireSneak = true;
        state.update(input, settings, random(), 100); assertFalse(state.owned);
        input.physical = true;
        state.update(input, settings, random(), 100); assertTrue(state.owned);
        settings.requireSneak = false; input.physical = false; settings.holding = true;
        state.update(input, settings, random(), 100); assertEquals(2, state.grace);
        input.block = false;
        for (int i = 0; i < 3; i++) state.update(input, settings, random(), 100);
        assertFalse(state.owned); assertTrue("selection remains eligible to replace an empty hand", state.actionGate);
    }

    @Test public void pitchForwardAndJumpGatesMatchSource() {
        var state = new BridgeAssistState.State(); var input = new Input(); var settings = settings();
        settings.down = true; input.pitch = 64;
        state.update(input, settings, random(), 100); assertFalse(state.owned);
        input.pitch = 65; settings.notForward = true; input.forward = 1;
        state.update(input, settings, random(), 100); assertFalse(state.owned);
        input.forward = 0; input.ground = false; input.vertical = .2;
        state.update(input, settings, random(), 100); assertFalse(input.sneak);
        settings.jump = true;
        state.update(input, settings, random(), 100); assertTrue(input.sneak);
        input.vertical = -.2;
        state.update(input, settings, random(), 100); assertFalse(input.sneak);
    }

    @Test public void placementFilterHasDiagonalGeometryAndTwentyTickCooldown() {
        var state = new BridgeAssistState.State(); var input = new Input();
        input.forwardKey = true; input.yaw = 45;
        input.hit = new MovingObjectPosition(new Vec3(1, .5, .5), EnumFacing.EAST, BlockPos.ORIGIN);
        state.inputGate = true;
        assertTrue(state.filter(input)); assertEquals(0, state.cooldown);
        input.yaw = 0;
        assertFalse(state.filter(input)); assertEquals(20, state.cooldown);
        input.yaw = 45;
        assertFalse(state.filter(input));
        state.cooldown = 19;
        assertTrue(state.filter(input));
        state.inputGate = false; state.cooldown = 0;
        assertFalse(state.filter(input)); assertEquals(20, state.cooldown);
    }

    @Test public void seededRandomizationRepeatsAndClearRestoresOnlyOwnedState() {
        var first = new BridgeAssistState.State(); var second = new BridgeAssistState.State();
        var one = new Input(); var two = new Input(); var a = random(); var b = random(); var settings = settings();
        settings.randomize = true;
        for (int i = 0; i < 40; i++) {
            if (i % 2 == 0) { one.supported.clear(); two.supported.clear(); }
            else { one.supported.add(BlockPos.ORIGIN); two.supported.add(BlockPos.ORIGIN); }
            first.update(one, settings, a, 100 + i * .05); second.update(two, settings, b, 100 + i * .05);
            assertEquals(one.sneak, two.sneak); assertEquals(first.countdown, second.countdown, 0);
        }
        first.clear(one); assertFalse(first.owned); assertFalse(first.actionGate); assertFalse(first.inputGate);
        assertEquals(0, first.countdown, 0); assertEquals(0, first.cooldown);
    }

    @Test public void movementEstimatorKeepsSourceFloatSteps() {
        assertArrayEquals(new double[] {0, 0}, RotationMath.movement(0, 0, 0, .1F), 0);
        double[] movement = RotationMath.movement(0, 1, 0, .1F);
        assertEquals(0, movement[0], 0); assertEquals(.098, movement[1], 1e-7);
    }
}
