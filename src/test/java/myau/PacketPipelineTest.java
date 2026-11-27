package myau;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.google.common.util.concurrent.SettableFuture;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import myau.event.EventManager;
import myau.event.EventTarget;
import myau.events.PacketArrivalEvent;
import myau.events.PacketEvent;
import myau.network.PacketPipeline;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.PacketThreadUtil;
import net.minecraft.network.ThreadQuickExitException;
import net.minecraft.network.play.INetHandlerPlayClient;
import net.minecraft.network.play.server.S3FPacketCustomPayload;
import net.minecraft.util.IThreadListener;
import net.minecraft.network.play.client.C00PacketKeepAlive;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.server.S00PacketKeepAlive;
import net.minecraft.network.play.server.S03PacketTimeUpdate;
import net.minecraft.network.play.server.S12PacketEntityVelocity;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class PacketPipelineTest {
    @Before
    public void setup() {
        EventManager.clear();
    }

    @After
    public void cleanup() {
        EventManager.clear();
    }

    @Test
    public void blinkOwnsFifoAndReplayRunsOnlyOnce() {
        PacketPipeline pipeline = new PacketPipeline(Runnable::run);
        Object owner = new Object();
        List<Integer> sent = new ArrayList<>();
        AtomicInteger events = new AtomicInteger();
        EventManager.register(new Object() {
            @EventTarget
            public void packet(PacketEvent e) {
                events.incrementAndGet();
            }
        });
        assertTrue(pipeline.blink.acquire(owner));
        assertFalse(pipeline.blink.acquire(new Object()));
        pipeline.send(new C03PacketPlayer(), PacketPipeline.SendMode.NORMAL, () -> sent.add(1), e -> fail());
        pipeline.send(new C03PacketPlayer(), PacketPipeline.SendMode.NORMAL, () -> sent.add(2), e -> fail());
        assertTrue(sent.isEmpty());
        assertFalse(pipeline.blink.release(new Object(), true));
        assertTrue(pipeline.blink.release(owner, true));
        assertEquals(List.of(1, 2), sent);
        assertEquals(2, events.get());
        assertEquals(0, pipeline.blink.size());
    }

    @Test
    public void inboundBlinkHoldsUntilReplayAndBypassesKeepAlive() {
        PacketPipeline pipeline = new PacketPipeline(Runnable::run);
        Object owner = new Object();
        AtomicInteger delivered = new AtomicInteger();
        assertTrue(pipeline.blinkIncoming.acquire(owner));
        assertFalse(pipeline.blinkIncoming.acquire(new Object()));
        pipeline.receive(new S03PacketTimeUpdate(), delivered::incrementAndGet);
        assertEquals(1, pipeline.blinkIncoming.size());
        assertEquals(0, delivered.get());
        pipeline.receive(new S00PacketKeepAlive(), delivered::incrementAndGet);
        assertEquals(1, delivered.get());
        assertEquals(1, pipeline.blinkIncoming.size());
        assertTrue(pipeline.blinkIncoming.release(owner, true));
        assertEquals(2, delivered.get());
        assertEquals(0, pipeline.blinkIncoming.size());
    }

    @Test
    public void resetDiscardsInboundBlinkPackets() {
        PacketPipeline pipeline = new PacketPipeline(Runnable::run);
        Object owner = new Object();
        pipeline.blinkIncoming.acquire(owner);
        pipeline.receive(new S03PacketTimeUpdate(), () -> fail("stale inbound blink packet"));
        assertEquals(1, pipeline.blinkIncoming.size());
        pipeline.reset();
        assertEquals(0, pipeline.blinkIncoming.size());
    }

    @Test
    public void resetRejectsQueuedWritesAndDropsScheduledReceives() {
        List<Runnable> tasks = new ArrayList<>();
        PacketPipeline pipeline = new PacketPipeline(tasks::add);
        Object owner = new Object();
        AtomicInteger reject = new AtomicInteger();
        AtomicInteger received = new AtomicInteger();
        pipeline.blink.acquire(owner);
        pipeline.send(new C03PacketPlayer(), PacketPipeline.SendMode.NORMAL,
                () -> fail(), e -> reject.incrementAndGet());
        pipeline.delay.acquire(owner, -1);
        pipeline.receive(new S03PacketTimeUpdate(), received::incrementAndGet);
        pipeline.delay.release(owner, true);
        assertEquals(1, tasks.size());
        pipeline.reset();
        tasks.get(0).run();
        assertEquals(0, received.get());
        assertEquals(1, reject.get());
    }

    @Test
    public void lagReleaseUsesTicksAndExemptsKeepAlive() {
        PacketPipeline pipeline = new PacketPipeline(Runnable::run);
        Object owner = new Object();
        List<Integer> sent = new ArrayList<>();
        pipeline.lag.acquire(owner, 1);
        pipeline.send(new C03PacketPlayer(), PacketPipeline.SendMode.NORMAL, () -> sent.add(1), e -> fail());
        pipeline.send(
                new C00PacketKeepAlive(), PacketPipeline.SendMode.NORMAL, () -> sent.add(0), e -> fail());
        assertEquals(List.of(0), sent);
        pipeline.tick();
        assertEquals(List.of(0), sent);
        pipeline.tick();
        assertEquals(List.of(0, 1), sent);
    }

    @Test
    public void inboundExclusionsAndCancellationUseTheSamePipeline() {
        PacketPipeline pipeline = new PacketPipeline(Runnable::run);
        pipeline.delay.acquire(this, -1);
        AtomicInteger delivered = new AtomicInteger();
        pipeline.receive(new S00PacketKeepAlive(), delivered::incrementAndGet);
        assertEquals(1, delivered.get());
        pipeline.receive(new S03PacketTimeUpdate(), delivered::incrementAndGet);
        assertEquals(1, pipeline.delay.size());
        EventManager.register(new Object() {
            @EventTarget
            public void packet(PacketEvent e) {
                e.setCancelled(true);
            }
        });
        pipeline.delay.release(this, true);
        assertEquals(1, delivered.get());
    }

    @Test
    public void explicitBypassSkipsEventsButPreservesQueueOwnership() {
        PacketPipeline pipeline = new PacketPipeline(Runnable::run);
        AtomicInteger sent = new AtomicInteger();
        AtomicInteger failed = new AtomicInteger();
        EventManager.register(new Object() {
            @EventTarget
            public void packet(PacketEvent e) {
                e.setCancelled(true);
            }
        });
        pipeline.send(new C03PacketPlayer(), PacketPipeline.SendMode.NORMAL, sent::incrementAndGet,
                e -> failed.incrementAndGet());
        pipeline.blink.acquire(this);
        pipeline.send(new C03PacketPlayer(), PacketPipeline.SendMode.BYPASS_EVENTS, sent::incrementAndGet,
                e -> failed.incrementAndGet());
        assertEquals(1, failed.get());
        assertEquals(0, sent.get());
        pipeline.blink.release(this, true);
        assertEquals(1, sent.get());
    }

    @Test
    public void replacedConnectionsCannotEnterTheNewPipeline() {
        PacketPipeline pipeline = new PacketPipeline(Runnable::run);
        Object old = new Object();
        Object next = new Object();
        pipeline.bind(old);
        pipeline.bind(next);
        AtomicInteger failures = new AtomicInteger();
        pipeline.send(old, new C03PacketPlayer(), PacketPipeline.SendMode.NORMAL,
                generation -> fail(), e -> failures.incrementAndGet());
        pipeline.receive(old, new S03PacketTimeUpdate(), () -> fail());
        assertEquals(1, failures.get());
        assertFalse(pipeline.disconnect(old));
        assertTrue(pipeline.matches(next));
    }

    @Test
    public void discardedOrStaleCustomPayloadReceivesReleaseTheirOwnedBuffers() throws Exception {
        Object connection = new Object();
        PacketPipeline delayed = new PacketPipeline(Runnable::run);
        delayed.bind(connection);
        delayed.delay.acquire(this, -1);
        S3FPacketCustomPayload discarded = payload();
        delayed.receive(connection, discarded, () -> fail());
        assertEquals(1, discarded.getBufferData().refCnt());
        delayed.reset();
        assertEquals(0, discarded.getBufferData().refCnt());

        List<Runnable> tasks = new ArrayList<>();
        PacketPipeline scheduled = new PacketPipeline(tasks::add);
        scheduled.bind(connection);
        scheduled.delay.acquire(this, -1);
        S3FPacketCustomPayload stale = payload();
        scheduled.receive(connection, stale, () -> fail());
        scheduled.delay.release(this, true);
        scheduled.reset();
        tasks.get(0).run();
        assertEquals(0, stale.getBufferData().refCnt());
    }

    @Test
    public void canceledCustomPayloadReceiveReleasesItsOwnedBuffer() throws Exception {
        PacketPipeline pipeline = new PacketPipeline(Runnable::run);
        Object connection = new Object();
        pipeline.bind(connection);
        EventManager.register(new Object() {
            @EventTarget
            public void packet(PacketEvent e) {
                e.setCancelled(true);
            }
        });
        S3FPacketCustomPayload packet = payload();
        pipeline.receive(connection, packet, () -> fail());
        assertEquals(0, packet.getBufferData().refCnt());
    }

    @Test
    public void canceledClientThreadHandoffReleasesItsOwnedBuffer() throws Exception {
        List<Runnable> tasks = new ArrayList<>();
        SettableFuture<Object> future = SettableFuture.create();
        IThreadListener listener = new IThreadListener() {
            public com.google.common.util.concurrent.ListenableFuture<Object> addScheduledTask(Runnable task) {
                tasks.add(task);
                return future;
            }

            public boolean isCallingFromMinecraftThread() {
                return false;
            }
        };
        S3FPacketCustomPayload packet = payload();
        assertThrows(ThreadQuickExitException.class,
                () -> PacketThreadUtil.checkThreadAndEnqueue(packet, null, listener));
        assertEquals(1, packet.getBufferData().refCnt());
        future.cancel(false);
        assertEquals(0, packet.getBufferData().refCnt());
        assertEquals(1, tasks.size());
        tasks.get(0).run();
        assertEquals(0, packet.getBufferData().refCnt());
    }

    @Test
    public void rejectedClientTaskSubmissionReleasesItsOwnedBuffer() throws Exception {
        IThreadListener listener = new IThreadListener() {
            public com.google.common.util.concurrent.ListenableFuture<Object> addScheduledTask(Runnable task) {
                throw new java.util.concurrent.RejectedExecutionException();
            }

            public boolean isCallingFromMinecraftThread() {
                return false;
            }
        };
        S3FPacketCustomPayload packet = payload();
        assertThrows(java.util.concurrent.RejectedExecutionException.class,
                () -> PacketThreadUtil.checkThreadAndEnqueue(packet, null, listener));
        assertEquals(0, packet.getBufferData().refCnt());
    }

    @Test
    public void runningClientTaskRetainsPayloadEvenWhenFutureCancelSucceeds() throws Exception {
        List<Runnable> tasks = new ArrayList<>();
        SettableFuture<Object> future = SettableFuture.create();
        IThreadListener listener = new IThreadListener() {
            public com.google.common.util.concurrent.ListenableFuture<Object> addScheduledTask(Runnable task) {
                tasks.add(task);
                return future;
            }

            public boolean isCallingFromMinecraftThread() {
                return false;
            }
        };
        S3FPacketCustomPayload packet = payload();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        AtomicInteger refCountDuringHandler = new AtomicInteger();
        INetHandlerPlayClient handler = (INetHandlerPlayClient) java.lang.reflect.Proxy.newProxyInstance(
                INetHandlerPlayClient.class.getClassLoader(), new Class<?>[] {INetHandlerPlayClient.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("handleCustomPayload")) {
                        refCountDuringHandler.set(packet.getBufferData().refCnt());
                        entered.countDown();
                        if (!finish.await(3, TimeUnit.SECONDS)) {
                            throw new AssertionError("Timed out waiting to finish custom payload handling");
                        }
                    }
                    return null;
                });
        assertThrows(ThreadQuickExitException.class,
                () -> PacketThreadUtil.checkThreadAndEnqueue(packet, handler, listener));
        Thread worker = new Thread(tasks.get(0));
        worker.start();
        assertTrue(entered.await(3, TimeUnit.SECONDS));
        assertTrue(future.cancel(false));
        assertEquals(1, packet.getBufferData().refCnt());
        finish.countDown();
        worker.join(3000);
        assertFalse(worker.isAlive());
        assertEquals(1, refCountDuringHandler.get());
        assertEquals(0, packet.getBufferData().refCnt());
    }

    @Test
    public void synchronousDelayedHandoffTransfersBufferToScheduledTask() throws Exception {
        Object connection = new Object();
        PacketPipeline pipeline = new PacketPipeline(Runnable::run);
        pipeline.bind(connection);
        pipeline.delay.acquire(this, -1);
        List<Runnable> tasks = new ArrayList<>();
        SettableFuture<Object> future = SettableFuture.create();
        IThreadListener listener = new IThreadListener() {
            public com.google.common.util.concurrent.ListenableFuture<Object> addScheduledTask(Runnable task) {
                tasks.add(task);
                return future;
            }

            public boolean isCallingFromMinecraftThread() {
                return false;
            }
        };
        S3FPacketCustomPayload packet = payload();
        pipeline.receive(connection, packet, () -> PacketThreadUtil.checkThreadAndEnqueue(packet, null, listener));
        pipeline.delay.release(this, true);
        assertEquals(1, packet.getBufferData().refCnt());
        assertEquals(1, tasks.size());
        future.cancel(false);
        assertEquals(0, packet.getBufferData().refCnt());
    }

    @Test
    public void rejectedClientExecutorAndConcurrentReleaseStillFreePayloadOnce() throws Exception {
        PacketPipeline pipeline = new PacketPipeline(task -> {
            throw new java.util.concurrent.RejectedExecutionException();
        });
        Object connection = new Object();
        pipeline.bind(connection);
        pipeline.delay.acquire(this, -1);
        S3FPacketCustomPayload packet = payload();
        pipeline.receive(connection, packet, () -> fail());
        pipeline.delay.release(this, true);
        assertEquals(0, packet.getBufferData().refCnt());

        S3FPacketCustomPayload concurrent = payload();
        var executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            var first = executor.submit(() -> { start.await(); concurrent.releaseData(); return null; });
            var second = executor.submit(() -> { start.await(); concurrent.releaseData(); return null; });
            start.countDown();
            first.get();
            second.get();
            assertEquals(0, concurrent.getBufferData().refCnt());
        } finally {
            executor.shutdownNow();
        }
    }

    private static S3FPacketCustomPayload payload() throws Exception {
        PacketBuffer bytes = new PacketBuffer(Unpooled.buffer());
        bytes.writeString("MC|Brand");
        bytes.writeString("test");
        S3FPacketCustomPayload packet = new S3FPacketCustomPayload();
        try {
            packet.readPacketData(bytes);
        } finally {
            bytes.release();
        }
        return packet;
    }

    @Test
    public void arrivalNotificationIsNotRepeatedDuringDelayedReplay() {
        PacketPipeline pipeline = new PacketPipeline(Runnable::run);
        AtomicInteger arrivals = new AtomicInteger();
        AtomicInteger deliveries = new AtomicInteger();
        EventManager.register(new Object() {
            @EventTarget
            public void arrival(PacketArrivalEvent e) {
                arrivals.incrementAndGet();
            }
        });
        pipeline.delay.acquire(this, -1);
        pipeline.receive(new S12PacketEntityVelocity(), deliveries::incrementAndGet);
        assertEquals(1, arrivals.get());
        assertEquals(0, deliveries.get());
        pipeline.delay.release(this, true);
        assertEquals(1, arrivals.get());
        assertEquals(1, deliveries.get());
    }
}
