package myau;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import myau.event.EventManager;
import myau.event.EventTarget;
import myau.events.PacketEvent;
import myau.management.DelayManager;
import myau.network.PacketPipeline;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S03PacketTimeUpdate;
import net.minecraft.network.play.server.S06PacketUpdateHealth;
import org.junit.*;

public class BacktrackPacketTimingTest {
    private final AtomicLong clock = new AtomicLong();
    private final List<String> trace = new ArrayList<>();
    private final List<Runnable> tasks = new ArrayList<>();
    private PacketPipeline pipeline;
    private final DelayManager.Observer observer = new DelayManager.Observer() {
        @Override public boolean immediate(Packet<?> packet) { return packet instanceof S06PacketUpdateHealth; }
        @Override public void queued(Packet<?> packet) { trace.add("queued"); }
        @Override public void delivered(Packet<?> packet) { trace.add("delivered"); }
    };

    @Before public void setup() {
        EventManager.clear();
        pipeline = new PacketPipeline(tasks::add, clock::get);
        EventManager.register(new Object() {
            @EventTarget public void packet(PacketEvent event) { trace.add("event"); }
        });
    }
    @After public void cleanup() { EventManager.clear(); }

    @Test public void millisecondDeadlinesIgnoreTickCountAndObserveActualClientProcessingOnce() {
        assertTrue(pipeline.delay.acquireMillis(this, 100, observer));
        pipeline.receive(new S03PacketTimeUpdate(), () -> trace.add("process"));
        for (int i = 0; i < 100; i++) pipeline.tick();
        assertTrue(tasks.isEmpty());
        clock.set(99_999_999);
        pipeline.pollIncoming(); assertTrue(tasks.isEmpty());
        clock.set(100_000_000);
        pipeline.pollIncoming();
        assertEquals(1, tasks.size());
        assertEquals(List.of("queued"), trace);
        tasks.removeFirst().run();
        assertEquals(List.of("queued", "delivered", "event", "process"), trace);
        pipeline.pollIncoming();
        assertTrue(tasks.isEmpty());
    }

    @Test public void fifoHasPerPacketArrivalDeadlinesAndCapturedObserversSurviveRelease() {
        pipeline.delay.acquireMillis(this, 100, observer);
        pipeline.receive(new S03PacketTimeUpdate(), () -> trace.add("first"));
        clock.set(50_000_000);
        pipeline.receive(new S03PacketTimeUpdate(), () -> trace.add("second"));
        clock.set(100_000_000); pipeline.pollIncoming();
        assertEquals(1, pipeline.delay.size());
        pipeline.delay.release(this, true);
        assertEquals(2, tasks.size());
        tasks.removeFirst().run(); tasks.removeFirst().run();
        assertEquals(List.of("queued", "queued", "delivered", "event", "first", "delivered", "event", "second"), trace);
    }

    @Test public void cancellationStillDispatchesOnceAndResetRejectsScheduledDelivery() {
        pipeline.delay.acquireMillis(this, 100, observer);
        EventManager.register(new Object() {
            @EventTarget public void cancel(PacketEvent event) { event.setCancelled(true); }
        });
        pipeline.receive(new S03PacketTimeUpdate(), () -> fail("cancelled"));
        pipeline.delay.release(this, true);
        tasks.removeFirst().run();
        assertEquals(List.of("queued", "delivered", "event"), trace);
        trace.clear();
        pipeline.delay.acquireMillis(this, 100, observer);
        pipeline.receive(new S03PacketTimeUpdate(), () -> fail("stale"));
        pipeline.delay.release(this, true);
        pipeline.reset();
        tasks.removeFirst().run();
        assertEquals(List.of("queued"), trace);
    }

    @Test public void observerBypassDoesNotEnterQueueAndFramePollingDoesNotAdvanceTickMode() {
        pipeline.delay.acquireMillis(this, 100, observer);
        pipeline.receive(new S06PacketUpdateHealth(), () -> trace.add("health"));
        assertEquals(List.of("event", "health"), trace);
        assertEquals(0, pipeline.delay.size());
        pipeline.delay.release(this, true); trace.clear();
        pipeline.delay.acquire(this, 1);
        pipeline.receive(new S03PacketTimeUpdate(), () -> trace.add("tick"));
        clock.set(1_000_000_000);
        for (int i = 0; i < 100; i++) pipeline.pollIncoming();
        assertTrue(tasks.isEmpty());
        pipeline.tick(); assertTrue(tasks.isEmpty());
        pipeline.tick(); tasks.removeFirst().run();
        assertEquals(List.of("event", "tick"), trace);
    }

    @Test public void ownershipAndClockDomainCannotChangeUnderQueuedPackets() {
        pipeline.delay.acquire(this, -1);
        pipeline.receive(new S03PacketTimeUpdate(), () -> {});
        assertFalse(pipeline.delay.acquireMillis(this, 100, observer));
        assertFalse(pipeline.delay.acquireMillis(new Object(), 100, observer));
        pipeline.delay.release(this, false);
        pipeline.delay.acquireMillis(this, 100, observer);
        pipeline.receive(new S03PacketTimeUpdate(), () -> {});
        assertFalse(pipeline.delay.acquire(this, 1));
        assertFalse(pipeline.delay.acquireMillis(new Object(), 100, observer));
        assertTrue(pipeline.delay.ownedBy(this));
    }
}
