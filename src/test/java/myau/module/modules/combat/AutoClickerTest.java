package myau.module.modules.combat;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import myau.module.modules.combat.click.ClickState;
import myau.util.math.RotationRandom;
import org.junit.Test;

public class AutoClickerTest {
    @Test
    public void independentChannelsKeepV1NamesAndDefaults() {
        AutoClicker clicker = new AutoClicker();
        assertEquals("AutoClicker", clicker.getName());
        assertFalse(clicker.isEnabled());
        assertTrue(clicker.leftClicks.getValue());
        assertEquals(10.0F, clicker.leftTargetCPS.getValue(), 0.0F);
        assertTrue(clicker.rightClicks.getValue());
        assertEquals(10.0F, clicker.rightTargetCPS.getValue(), 0.0F);
        assertEquals("Jitter", clicker.leftPattern.getModeString());
        assertEquals("Jitter", clicker.rightPattern.getModeString());
        assertTrue(clicker.leftRandomize.getValue());
        assertTrue(clicker.rightRandomize.getValue());
        assertTrue(clicker.leftExhaust.getValue());
        assertTrue(clicker.rightExhaust.getValue());
        assertTrue(clicker.breakBlocks.getValue());
        assertTrue(clicker.weaponsOnly.getValue());
        assertFalse(clicker.notUsingItem.getValue());
    }

    @Test
    public void seededDownUpTraceIsStableAndCpsDoesNotDoubleAtDifferentFrameRates() {
        for (int fps : new int[] {20, 60, 144}) {
            List<Boolean> first = trace(fps, 1, 2, 3, 4);
            assertEquals(first, trace(fps, 1, 2, 3, 4));
            long downs = first.stream().filter(Boolean::booleanValue).count();
            long ups = first.stream().filter(value -> !value).count();
            assertEquals("fps=" + fps, 20L, downs);
            assertTrue("fps=" + fps + " ups=" + ups, ups >= downs - 1 && ups <= downs + 1);
        }
    }

    @Test
    public void seededRandomButterflyTraceIsRepeatableAcrossBothEdges() {
        List<Boolean> first = randomizedTrace(60);
        assertEquals(first, randomizedTrace(60));
        assertTrue(first.contains(Boolean.TRUE));
        assertTrue(first.contains(Boolean.FALSE));
    }

    @Test
    public void physicalUseAndMiningGatesReleaseWithoutClicking() {
        ClickState state = new ClickState(random());
        Settings settings = new Settings();
        FakeInput input = new FakeInput();
        input.using = true;
        settings.notUsingItem = true;
        state.advance(input, settings.value(), 0.0D, 0.0D);
        assertTrue(state.releaseRequested());
        assertTrue(input.transitions.isEmpty());

        state.reset();
        input.using = false;
        input.hit = 1;
        state.refreshHitKind(input.hit);
        settings.blockBreak = true;
        state.advance(input, settings.value(), 0.0D, 0.1D);
        assertTrue(state.releaseRequested());
        assertTrue(input.transitions.isEmpty());

        state.reset();
        input.hit = 0;
        state.refreshHitKind(0);
        input.down = false;
        state.advance(input, settings.value(), 0.0D, 0.2D);
        assertEquals(1, input.releases);
        assertEquals(1.035D, state.remaining(), 0.0D);
    }

    @Test
    public void rejectedOwnedActionDoesNotFallBackToDirectInput() {
        ClickState state = new ClickState(random());
        Settings settings = new Settings();
        settings.weapon = false;
        settings.blockBreak = false;
        settings.notUsingItem = false;
        FakeInput input = new FakeInput();
        input.accept = false;
        state.advance(input, settings.value(), 0.0D, 0.0D);
        assertTrue(state.releaseRequested());
        assertTrue(input.transitions.isEmpty());
    }

    @Test
    public void inventoryRequiresHeldShiftAndNewStackedSlot() {
        ClickState state = new ClickState(random());
        Settings settings = new Settings();
        settings.inventory = true;
        settings.inventoryRandomize = false;
        FakeInput input = new FakeInput();
        input.ready = false;
        input.menu = true;
        input.shift = true;
        input.slot = 4;
        input.stack = true;
        state.advance(input, settings.value(), 0.0D, 0.0D);
        state.advance(input, settings.value(), 0.002D, 0.1D);
        assertEquals(1, input.inventoryClicks);
        input.down = false;
        state.advance(input, settings.value(), 0.002D, 0.2D);
        input.down = true;
        state.advance(input, settings.value(), 0.002D, 0.3D);
        state.advance(input, settings.value(), 0.002D, 0.4D);
        for (int i = 0; i < 20; i++) state.advance(input, settings.value(), 0.01D, 0.5D + i * 0.01D);
        assertEquals(1, input.inventoryClicks);
    }

    @Test
    public void longPauseDropsBacklogInsteadOfEmittingAFrameBurst() {
        ClickState state = new ClickState(random());
        Settings settings = new Settings();
        FakeInput input = new FakeInput();
        state.advance(input, settings.value(), 0.0D, 0.0D);
        int transitions = input.transitions.size();
        state.advance(input, settings.value(), 10.0D, 10.0D);
        assertEquals(transitions, input.transitions.size());
        assertEquals(0.0D, state.remaining(), 0.0D);
    }

    @Test
    public void physicalReleaseUsesIdleCleanupAndPreservesPreviousInterval() {
        ClickState state = new ClickState(random());
        Settings settings = new Settings();
        settings.randomize = false;
        settings.exhaust = false;
        settings.weapon = false;
        settings.blockBreak = false;
        settings.notUsingItem = false;
        FakeInput input = new FakeInput();

        state.advance(input, settings.value(), 0.0D, 0.0D);
        double interval = state.previousInterval();
        assertEquals(0.05D, interval, 1.0e-8D);
        int transitions = input.transitions.size();
        input.down = false;
        state.advance(input, settings.value(), interval, 0.1D);

        assertFalse(state.modifier());
        assertEquals(interval, state.previousInterval(), 0.0D);
        assertEquals(transitions, input.transitions.size());
        assertEquals(1.035D, state.remaining(), 0.0D);
    }

    private static List<Boolean> trace(int fps, int a, int b, int c, int d) {
        ClickState state = new ClickState(new RotationRandom(a, b, c, d));
        Settings settings = new Settings();
        settings.cps = 10.0F;
        settings.pattern = 0;
        settings.randomize = false;
        settings.exhaust = false;
        settings.weapon = false;
        settings.blockBreak = false;
        settings.notUsingItem = false;
        FakeInput input = new FakeInput();
        for (int frame = 0; frame < fps * 2; frame++)
            state.advance(input, settings.value(), 1.0D / fps, frame / (double)fps);
        return input.transitions;
    }

    private static List<Boolean> randomizedTrace(int fps) {
        ClickState state = new ClickState(random());
        Settings settings = new Settings();
        settings.cps = 12.0F;
        settings.pattern = 1;
        settings.randomize = true;
        settings.exhaust = true;
        settings.weapon = false;
        settings.notUsingItem = false;
        FakeInput input = new FakeInput();
        for (int frame = 0; frame < fps * 2; frame++)
            state.advance(input, settings.value(), 1.0D / fps, frame / (double)fps);
        return input.transitions;
    }

    private static RotationRandom random() { return new RotationRandom(1, 2, 3, 4); }

    private static final class Settings {
        float cps = 10.0F;
        int pattern;
        boolean randomize;
        boolean exhaust;
        boolean blockBreak;
        boolean inventory;
        boolean inventoryRandomize = true;
        boolean weapon;
        boolean notUsingItem;
        ClickState.Settings value() {
            ClickState.Settings s = new ClickState.Settings();
            s.cps = cps; s.pattern = pattern; s.randomize = randomize; s.exhaust = exhaust;
            s.blockBreak = blockBreak; s.inventory = inventory; s.inventoryRandomize = inventoryRandomize;
            s.weapon = weapon; s.notUsingItem = notUsingItem;
            return s;
        }
    }

    private static final class FakeInput implements ClickState.Input {
        final List<Boolean> transitions = new ArrayList<>();
        boolean ready = true, down = true, menu, shift, stack, using, accept = true;
        int hit, slot = 4, releases, inventoryClicks;
        @Override public boolean ready() { return ready; }
        @Override public boolean hardware() { return down; }
        @Override public int hitKind() { return hit; }
        @Override public boolean menu() { return menu; }
        @Override public boolean inventoryPrimary() { return down; }
        @Override public boolean shift() { return shift; }
        @Override public int slot() { return slot; }
        @Override public boolean cursorStack() { return false; }
        @Override public boolean slotStack() { return stack; }
        @Override public boolean weapon() { return false; }
        @Override public boolean usingItem() { return using; }
        @Override public float yaw() { return 0.0F; }
        @Override public float pitch() { return 0.0F; }
        @Override public boolean target() { return false; }
        @Override public double targetDistanceSquared() { return Double.POSITIVE_INFINITY; }
        @Override public boolean emit(boolean pressed) { if (accept) transitions.add(pressed); return accept; }
        @Override public boolean inventoryClick() { inventoryClicks++; return true; }
        @Override public void release() { releases++; }
    }
}
