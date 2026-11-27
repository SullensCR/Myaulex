package myau.network;

import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import myau.event.EventManager;
import myau.event.types.EventType;
import myau.events.PacketArrivalEvent;
import myau.events.PacketEvent;
import myau.management.BlinkInboundQueue;
import myau.management.BlinkManager;
import myau.management.DelayManager;
import myau.management.LagManager;
import myau.management.PlayerStateManager;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.network.Packet;
import net.minecraft.network.ThreadQuickExitException;
import net.minecraft.network.play.server.S3FPacketCustomPayload;
import net.minecraft.network.play.server.S01PacketJoinGame;
import net.minecraft.network.play.server.S06PacketUpdateHealth;
import net.minecraft.network.play.server.S07PacketRespawn;
import net.minecraft.network.play.server.S12PacketEntityVelocity;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.network.play.server.S19PacketEntityStatus;

/** Network events execute on the caller (receive: Netty). Queued receives resume on the client thread. */
public final class PacketPipeline {
    public enum SendMode { NORMAL, BYPASS_EVENTS }

    private final PacketQueue.ExclusiveGroup outgoingTiming = new PacketQueue.ExclusiveGroup();
    public final BlinkManager blink = new BlinkManager(this, outgoingTiming);
    public final BlinkInboundQueue blinkIncoming = new BlinkInboundQueue(this);
    public final LagManager lag = new LagManager(this, outgoingTiming);
    public final DelayManager delay;
    public final PlayerStateManager playerState = new PlayerStateManager();
    private final Consumer<Runnable> clientExecutor;
    private long epoch;
    private long tick;
    private Object connection;
    private WorldClient worldIdentity;

    public PacketPipeline(Consumer<Runnable> clientExecutor) {
        this(clientExecutor, System::nanoTime);
    }

    public PacketPipeline(Consumer<Runnable> clientExecutor, java.util.function.LongSupplier nanoClock) {
        this.clientExecutor = clientExecutor;
        this.delay = new DelayManager(this, nanoClock);
    }

    /** Schedule packet-derived game work without reading mutable game objects on Netty. */
    public synchronized void executeClient(Runnable work) {
        long generation = epoch;
        Object identity = connection;
        clientExecutor.accept(() -> {
            synchronized (this) {
                if (generation == epoch && connection == identity) work.run();
            }
        });
    }

    public synchronized void updateWorld(WorldClient world, int localId) {
        worldIdentity = world;
        delay.localEntityId = localId;
    }

    public synchronized void bind(Object next) {
        reset();
        connection = next;
    }

    public synchronized boolean matches(Object candidate) {
        return connection == candidate;
    }

    public synchronized boolean current(Object identity, long generation) {
        return connection == identity && epoch == generation;
    }

    public synchronized boolean connected() {
        return connection != null;
    }

    public synchronized boolean disconnect(Object candidate) {
        if (connection != candidate) {
            return false;
        }
        reset();
        connection = null;
        return true;
    }

    public synchronized void send(Object identity, Packet<?> packet, SendMode mode, LongConsumer write,
            Consumer<Throwable> reject) {
        if (connection != identity) {
            reject.accept(new CancellationException("Stale connection"));
            return;
        }
        sendWithEpoch(packet, mode, write, reject);
    }

    public synchronized void receive(Object identity, Packet<?> packet, Runnable process) {
        if (connection != identity) {
            releaseReceivedPacket(packet);
            return;
        }
        if (packet instanceof S01PacketJoinGame || packet instanceof S07PacketRespawn) {
            reset();
        }
        receive(packet, process);
    }

    public synchronized void reset() {
        epoch++;
        try {
            blinkIncoming.clear();
        } finally {
            try {
                blink.clear();
            } finally {
                try {
                    lag.clear();
                } finally {
                    try {
                        delay.clear();
                    } finally {
                        playerState.reset();
                        delay.localEntityId = Integer.MIN_VALUE;
                        worldIdentity = null;
                        tick = 0;
                    }
                }
            }
        }
    }

    /** Client-frame polling for millisecond inbound delays; never advances tick-based queues. */
    public synchronized void pollIncoming() { delay.pollRealtime(); }

    public synchronized void tick() {
        tick++;
        blinkIncoming.tick(tick);
        lag.tick(tick);
        delay.tick(tick);
    }

    public synchronized void send(
            Packet<?> packet, SendMode mode, Runnable write, Consumer<Throwable> reject) {
        sendWithEpoch(packet, mode, ignored -> write.run(), reject);
    }

    private void sendWithEpoch(
            Packet<?> packet, SendMode mode, LongConsumer write, Consumer<Throwable> reject) {
        if (mode == SendMode.NORMAL
                && EventManager.call(new PacketEvent(EventType.SEND, packet)).isCancelled()) {
            reject.accept(new CancellationException("Packet cancelled"));
            return;
        }
        if (packet instanceof net.minecraft.network.play.client.C03PacketPlayer movement && myau.Myau.groundless())
            movement.setOnGround(false);
        playerState.handlePacket(packet);
        long generation = epoch;
        PacketQueue.Delivery delivery = new PacketQueue.Delivery(packet, () -> {
            synchronized (this) {
                if (generation == epoch) {
                    if (packet instanceof net.minecraft.network.play.client.C03PacketPlayer movement && myau.Myau.groundless())
                        movement.setOnGround(false);
                    write.accept(generation);
                } else {
                    reject.accept(new CancellationException("Stale connection/world"));
                }
            }
        }, reject);
        if (!blink.offer(delivery, tick) && !lag.offer(delivery, tick)) {
            delivery.deliver().run();
        }
    }

    /** Normal owner cleanup may replay; session teardown uses reset() to discard instead. */
    public synchronized void releaseOwner(Object owner, boolean replay) {
        try {
            blinkIncoming.release(owner, replay);
        } finally {
            try {
                blink.release(owner, replay);
            } finally {
                try {
                    lag.release(owner, replay);
                } finally {
                    delay.release(owner, replay);
                }
            }
        }
    }

    public synchronized void receive(Packet<?> packet, Runnable process) {
        long generation = epoch;
        boolean arrivalPacket =
                packet instanceof S06PacketUpdateHealth || packet instanceof S12PacketEntityVelocity
                        || packet instanceof S19PacketEntityStatus || packet instanceof S08PacketPlayerPosLook;
        if (arrivalPacket && EventManager.hasListeners(PacketArrivalEvent.class)) {
            EventManager.call(new PacketArrivalEvent(packet, worldIdentity, System.nanoTime()));
        }
        if (generation != epoch) {
            releaseReceivedPacket(packet);
            return;
        }

        DelayManager.Observer observer = delay.observerFor(packet);
        Runnable eventAndProcess = () -> {
            synchronized (this) {
                if (generation != epoch) {
                    releaseReceivedPacket(packet);
                    return;
                }

                try {
                    if (observer != null) observer.delivered(packet);
                    if (EventManager.call(new PacketEvent(EventType.RECEIVE, packet)).isCancelled()) {
                        releaseReceivedPacket(packet);
                        return;
                    }
                    process.run();
                } catch (ThreadQuickExitException handoff) {
                    throw handoff;
                } catch (RuntimeException | Error failure) {
                    releaseReceivedPacket(packet);
                    throw failure;
                }
            }
        };
        PacketQueue.Delivery delivery = new PacketQueue.Delivery(packet, () -> {
            try {
                clientExecutor.accept(eventAndProcess);
            } catch (ThreadQuickExitException handoff) {
                // PacketThreadUtil owns the payload after transferring it to the client task.
            } catch (RuntimeException | Error failure) {
                releaseReceivedPacket(packet);
                throw failure;
            }
        }, ignored -> releaseReceivedPacket(packet));
        if (!delay.offer(delivery, tick)) {
            if (delay.active() || !blinkIncoming.offer(delivery, tick)) {
                eventAndProcess.run();
            }
        }
    }

    private static void releaseReceivedPacket(Packet<?> packet) {
        if (packet instanceof S3FPacketCustomPayload payload) {
            payload.releaseData();
        }
    }
}
