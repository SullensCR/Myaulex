package myau;

import static org.junit.Assert.*;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import myau.event.EventManager;
import myau.management.HotbarManager;
import myau.management.InputManager;
import myau.module.Module;
import myau.network.PacketPipeline;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.server.S03PacketTimeUpdate;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class SharedOwnershipTest {
    @Before public void setup() throws Exception {
        Myau.initializeServices(Files.createTempDirectory("ownership-"), Runnable::run);
    }

    @After public void cleanup() {
        Myau.shutdown();
        EventManager.clear();
    }

    @Test public void outgoingModesExcludeEachOtherButInboundIsIndependent() {
        var pipeline = Myau.packets();
        Object first = new Object(), second = new Object();
        assertTrue(pipeline.blink.acquire(first));
        assertFalse(pipeline.lag.acquire(first, 1));
        assertFalse(pipeline.lag.acquire(second, 1));
        assertTrue(pipeline.delay.acquire(second, 1));
        pipeline.releaseOwner(second, true);
        assertTrue(pipeline.blink.ownedBy(first));
        assertFalse(pipeline.delay.active());
        pipeline.releaseOwner(first, true);
        assertTrue(pipeline.lag.acquire(second, 1));
        assertFalse(pipeline.blink.acquire(first));
        pipeline.reset();
        assertTrue(pipeline.blink.acquire(first));
    }

    @Test public void outgoingReleaseCannotBeRebufferedOrReenteredByAnotherQueue() {
        var pipeline = Myau.packets();
        Object owner = new Object();
        List<Integer> writes = new ArrayList<>();
        assertTrue(pipeline.blink.acquire(owner));
        pipeline.send(new C03PacketPlayer(), PacketPipeline.SendMode.NORMAL, () -> {
            assertFalse(pipeline.lag.acquire(this, 1));
            writes.add(1);
            pipeline.send(new C03PacketPlayer(), PacketPipeline.SendMode.NORMAL,
                    () -> writes.add(3), failure -> fail(failure.toString()));
        }, failure -> fail(failure.toString()));
        pipeline.send(new C03PacketPlayer(), PacketPipeline.SendMode.BYPASS_EVENTS,
                () -> writes.add(2), failure -> fail(failure.toString()));
        pipeline.releaseOwner(owner, true);
        assertEquals(List.of(1, 2, 3), writes);
        assertTrue(pipeline.lag.acquire(this, 0));
        pipeline.send(new C03PacketPlayer(), PacketPipeline.SendMode.NORMAL,
                () -> writes.add(4), failure -> fail(failure.toString()));
        pipeline.tick();
        assertEquals(List.of(1, 2, 3, 4), writes);
    }

    @Test public void hotbarRejectsCompetitorsAndHonorsManualSelectionEvenOfSameSlot() {
        Object[] player = {new Object()}, world = {new Object()};
        int[] slot = {0};
        var hotbar = new HotbarManager(() -> player[0], () -> world[0], () -> slot[0], value -> slot[0] = value);
        Object tool = new Object(), scaffold = new Object();
        assertTrue(hotbar.select(tool, 2, true));
        assertFalse(hotbar.select(scaffold, 3, true));
        hotbar.releaseOwner(scaffold);
        assertEquals(2, slot[0]);
        hotbar.manualSelection();
        assertFalse(hotbar.select(tool, 4, true));
        assertFalse(hotbar.select(scaffold, 4, true));
        hotbar.releaseOwner(tool);
        assertEquals(2, slot[0]);
        assertTrue(hotbar.select(scaffold, 4, true));
        hotbar.releaseOwner(scaffold);
        assertEquals(2, slot[0]);
    }

    @Test public void renderSlotClaimIsIndependentAndExpiresWithItsOwnerOrSession() {
        Object[] player = {new Object()}, world = {new Object()};
        int[] slot = {1};
        var hotbar = new HotbarManager(() -> player[0], () -> world[0], () -> slot[0], value -> slot[0] = value);
        Object first = new Object(), second = new Object();
        assertTrue(hotbar.spoofRenderSlot(first, 4));
        assertFalse(hotbar.spoofRenderSlot(second, 5));
        assertTrue(hotbar.select(second, 2, true));
        assertEquals(4, hotbar.renderSlot());
        assertEquals(2, slot[0]);
        hotbar.releaseOwner(second);
        assertEquals(4, hotbar.renderSlot());
        world[0] = new Object();
        assertEquals(1, hotbar.renderSlot());
        assertTrue(hotbar.spoofRenderSlot(second, 5));
        hotbar.releaseOwner(second);
        assertEquals(1, hotbar.renderSlot());
    }

    @Test public void hotbarNeverRestoresIntoReplacedWorldOrPlayer() {
        Object[] player = {new Object()}, world = {new Object()};
        int[] slot = {0};
        var hotbar = new HotbarManager(() -> player[0], () -> world[0], () -> slot[0], value -> slot[0] = value);
        assertTrue(hotbar.select(this, 2, true));
        world[0] = new Object();
        hotbar.releaseOwner(this);
        assertEquals(2, slot[0]);
        assertTrue(hotbar.select(this, 3, true));
        player[0] = new Object();
        hotbar.releaseOwner(this);
        assertEquals(3, slot[0]);
        assertTrue(hotbar.select(this, 4, false));
        hotbar.releaseOwner(this);
        assertEquals(4, slot[0]);
        assertTrue(hotbar.select(this, 5, true));
        slot[0] = 7;
        assertFalse(hotbar.select(this, 6, true));
        hotbar.releaseOwner(this);
        assertEquals(7, slot[0]);
    }

    @Test public void inputIsExclusiveAndRestoresPhysicalStateOfBindingAfterRebind() {
        var input = new InputManager(code -> code == 42);
        var key = new KeyBinding("ownership-test", 41, "test");
        Object other = new Object();
        assertTrue(input.hold(this, key));
        assertFalse(input.hold(other, key));
        assertTrue(input.resolve(key, false));
        input.releaseOwner(other);
        assertTrue(key.isKeyDown());
        key.setKeyCode(42);
        assertFalse(input.resolve(key, false));
        input.releaseOwner(this);
        assertTrue(key.isKeyDown());
        key.setKeyCode(43);
        assertTrue(input.hold(this, key));
        input.releaseOwner(this);
        assertFalse(key.isKeyDown());
        assertTrue(input.hold(other, key));
        key.myauSetPressed(false);
        input.reset();
        assertFalse(key.isKeyDown());
    }

    @Test public void vanillaKeyBoundaryPreservesHoldAndFocusClearDiscardsIt() {
        var key = new KeyBinding("native-boundary-test", 242, "test");
        assertTrue(Myau.inputs().hold(this, key));
        KeyBinding.setKeyBindState(242, false);
        assertTrue(key.isKeyDown());
        KeyBinding.unPressAllKeys();
        assertFalse(key.isKeyDown());
        KeyBinding.setKeyBindState(242, false);
        assertFalse(key.isKeyDown());
    }

    @Test public void settingsRestartReleasesOldClaimsBeforeReacquisitionAndDisableReleases() {
        var module = new Module("OwnerProbe", true) {
            @Override public void onEnabled() { assertTrue(Myau.packets().blink.acquire(this)); }
            @Override public void onDisabled() { /* Base lifecycle must do the cleanup. */ }
        };
        module.start();
        AtomicInteger sent = new AtomicInteger();
        Myau.packets().send(new C03PacketPlayer(), PacketPipeline.SendMode.NORMAL,
                sent::incrementAndGet, failure -> fail(failure.toString()));
        module.verifyValue("setting");
        assertEquals(1, sent.get());
        assertTrue(Myau.packets().blink.ownedBy(module));
        module.setEnabled(false);
        assertFalse(Myau.packets().blink.active());
    }

    @Test public void sessionDiscardsBeforeCallbacksAndCleansOverriddenReset() {
        AtomicInteger discarded = new AtomicInteger();
        var module = new Module("ResetProbe", true) {
            @Override public void onEnabled() { assertTrue(Myau.packets().blink.acquire(this)); }
            @Override public void resetSession() {
                Myau.packets().releaseOwner(this, true);
                assertTrue(Myau.packets().delay.acquire(this, -1));
            }
        };
        Myau.modules().register(module);
        module.start();
        Myau.packets().send(new C03PacketPlayer(), PacketPipeline.SendMode.NORMAL,
                () -> fail("Stale session replay"), failure -> discarded.incrementAndGet());
        Myau.resetSession();
        assertEquals(1, discarded.get());
        assertTrue(module.isEnabled());
        assertFalse(Myau.packets().blink.active());
        assertFalse(Myau.packets().delay.active());
    }

    @Test public void thrownDisableStillReleasesOwnership() {
        var module = new Module("ThrowProbe", true) {
            @Override public void onEnabled() { assertTrue(Myau.packets().lag.acquire(this, 1)); }
            @Override public void onDisabled() { throw new IllegalStateException("test"); }
        };
        module.start();
        assertThrows(IllegalStateException.class, () -> module.setEnabled(false));
        assertFalse(Myau.packets().lag.active());
        assertFalse(module.isOperational());
    }
    @Test public void callbackFailureCannotStrandOtherHeldPacketsOrOwners() {
        var pipeline = Myau.packets();
        AtomicInteger rejected = new AtomicInteger();
        pipeline.blink.acquire(this);
        pipeline.delay.acquire(this, -1);
        pipeline.send(new C03PacketPlayer(), PacketPipeline.SendMode.NORMAL, () -> fail(), failure -> {
            rejected.incrementAndGet();
            throw new IllegalStateException("completion failed");
        });
        pipeline.send(new C03PacketPlayer(), PacketPipeline.SendMode.NORMAL,
                () -> fail(), failure -> rejected.incrementAndGet());
        pipeline.receive(new S03PacketTimeUpdate(), () -> fail());
        assertThrows(IllegalStateException.class, () -> pipeline.releaseOwner(this, false));
        assertEquals(2, rejected.get());
        assertFalse(pipeline.blink.active());
        assertEquals(0, pipeline.blink.size());
        assertEquals(0, pipeline.delay.size());
        assertTrue(pipeline.lag.acquire(new Object(), 1));
    }

    @Test public void resetDuringReplayDiscardsRemainingBatchAndDoesNotUnlockEarly() {
        var pipeline = Myau.packets();
        AtomicInteger sent = new AtomicInteger(), rejected = new AtomicInteger();
        pipeline.blink.acquire(this);
        pipeline.send(new C03PacketPlayer(), PacketPipeline.SendMode.NORMAL, () -> {
            sent.incrementAndGet();
            pipeline.reset();
            assertFalse(pipeline.lag.acquire(new Object(), 1));
        }, failure -> fail(failure.toString()));
        pipeline.send(new C03PacketPlayer(), PacketPipeline.SendMode.NORMAL,
                () -> fail(), failure -> rejected.incrementAndGet());
        pipeline.releaseOwner(this, true);
        assertEquals(1, sent.get());
        assertEquals(1, rejected.get());
        assertTrue(pipeline.lag.acquire(new Object(), 1));
    }

    @Test public void failedSettingsEnableReleasesNewClaimsAndStopsModule() {
        var module = new Module("SettingsFailure", true) {
            private int enables;
            @Override public void onEnabled() {
                assertTrue(Myau.packets().blink.acquire(this));
                if (++enables > 1) throw new IllegalStateException("restart failed");
            }
        };
        module.start();
        assertThrows(IllegalStateException.class, () -> module.verifyValue("setting"));
        assertFalse(module.isOperational());
        assertTrue(module.isEnabled());
        assertFalse(Myau.packets().blink.active());
    }

    @Test public void failingDiscardStillResetsInboundAndOtherModuleClaims() {
        AtomicInteger resets = new AtomicInteger();
        var module = new Module("DiscardProbe", true) {
            @Override public void resetSession() { resets.incrementAndGet(); }
        };
        Myau.modules().register(module);
        module.start();
        Myau.packets().blink.acquire(this);
        Myau.packets().delay.acquire(this, -1);
        Myau.packets().send(new C03PacketPlayer(), PacketPipeline.SendMode.NORMAL, () -> fail(), failure -> {
            throw new IllegalStateException("reject failed");
        });
        Myau.packets().receive(new S03PacketTimeUpdate(), () -> fail());
        assertThrows(IllegalStateException.class, Myau::resetSession);
        assertEquals(1, resets.get());
        assertEquals(0, Myau.packets().delay.size());
        assertFalse(Myau.packets().delay.active());
        assertFalse(Myau.packets().blink.active());
        assertTrue(Myau.packets().lag.acquire(this, 0));
    }

    @Test public void resetContinuesOtherModulesAfterCallbackFailure() {
        AtomicInteger resets = new AtomicInteger();
        var broken = new Module("BrokenReset", true) {
            @Override public void resetSession() { throw new IllegalStateException("broken reset"); }
        };
        var healthy = new Module("HealthyReset", true) {
            @Override public void resetSession() { resets.incrementAndGet(); }
        };
        Myau.modules().register(broken);
        Myau.modules().register(healthy);
        broken.start();
        healthy.start();
        assertThrows(IllegalStateException.class, Myau::resetSession);
        assertEquals(1, resets.get());
    }

    @Test public void inputSuppressionCannotBeUndoneByAnotherOwnerAndRestoresPhysicalHold() {
        var input = new InputManager(code -> true);
        var key = new KeyBinding("suppression-test", 241, "test");
        assertTrue(input.request(this, key, false));
        assertFalse(input.resolve(key, true));
        assertFalse(input.hold(new Object(), key));
        input.releaseOwner(this);
        assertTrue(key.isKeyDown());
    }

    @Test public void finalRotationOwnerIsVisibleAfterLaterHigherPriorityClaim() {
        Object aura = new Object(), scaffold = new Object();
        var event = new myau.events.UpdateEvent(myau.event.types.EventType.PRE, 0, 0, 10, 20);
        assertTrue(event.requestRotation(aura, 90, 0, 1));
        assertTrue(event.ownsRotation(aura));
        assertTrue(event.requestRotation(scaffold, 180, 10, 3));
        assertFalse(event.ownsRotation(aura));
        var state = new myau.management.RotationState();
        state.begin(10, 20, event);
        assertFalse(state.ownsRotation(aura));
        assertTrue(state.ownsRotation(scaffold));
        state.releaseOwner(aura);
        assertTrue(state.ownsRotation(scaffold));
        state.releaseOwner(scaffold);
        assertFalse(state.ownsRotation(scaffold));
        state.reset();
        assertFalse(state.ownsRotation(aura));
    }

    @Test public void hotbarSelectsByPredicateAndScoreWithoutBypassingOwnership() {
        Object[] player = {new Object()}, world = {new Object()};
        int[] slot = {0};
        int[] score = {0, 0, 5, 0, 7, 0, 0, 0, 0};
        var hotbar = new HotbarManager(() -> player[0], () -> world[0], () -> slot[0], value -> slot[0] = value);
        assertEquals(2, hotbar.selectMatching(this, candidate -> score[candidate] == 5, false, true));
        assertEquals(2, slot[0]);
        assertEquals("a foreign owner is never displaced", -1,
                hotbar.selectMatching(new Object(), candidate -> true, true, true));
        assertEquals(4, hotbar.selectBest(this, candidate -> score[candidate], true));
        assertEquals(4, slot[0]);
        hotbar.manualSelection();
        assertEquals(-1, hotbar.selectMatching(this, candidate -> true, true, true));
        assertEquals(-1, hotbar.selectBest(this, candidate -> score[candidate], true));
        assertEquals(4, slot[0]);
        hotbar.releaseOwner(this);
        assertEquals(4, slot[0]);
        assertEquals(2, hotbar.selectMatching(this, candidate -> score[candidate] == 5, true, true));
        hotbar.releaseOwner(this);
        assertEquals(4, slot[0]);
    }

    @Test public void heldClaimDefersManualSelectionInsteadOfLosingTheSlot() {
        Object[] player = {new Object()}, world = {new Object()};
        int[] slot = {0};
        var hotbar = new HotbarManager(() -> player[0], () -> world[0], () -> slot[0], value -> slot[0] = value);
        assertTrue(hotbar.hold(this, 2, true));
        assertTrue(hotbar.owns(this));
        assertFalse("a held claim swallows the physical change", hotbar.manualSelection(4));
        assertEquals(2, slot[0]);
        assertTrue("the claim survives manual input", hotbar.owns(this));
        assertEquals(2, hotbar.selectMatching(this, candidate -> candidate == 2, true, true));
        assertEquals(2, slot[0]);
        hotbar.releaseOwner(this);
        assertEquals("the deferred slot is restored on release", 4, slot[0]);

        assertTrue(hotbar.select(this, 2, true));
        hotbar.manualSelection();
        assertFalse("a plain claim still yields to manual selection", hotbar.select(this, 3, true));
        hotbar.releaseOwner(this);
        assertEquals(2, slot[0]);
    }

    @Test public void hotbarLookupWithoutMatchLeavesNoClaim() {
        Object[] player = {new Object()}, world = {new Object()};
        int[] slot = {3};
        var hotbar = new HotbarManager(() -> player[0], () -> world[0], () -> slot[0], value -> slot[0] = value);
        assertEquals(-1, hotbar.selectMatching(this, candidate -> false, true, true));
        assertFalse(hotbar.owns(this));
        assertEquals(3, hotbar.selectMatching(this, candidate -> candidate == 3, true, true));
        assertTrue(hotbar.owns(this));
        hotbar.manualSelection();
        assertEquals(-1, hotbar.selectMatching(this, candidate -> candidate == 3, true, true));
        hotbar.releaseOwner(this);
    }

}
