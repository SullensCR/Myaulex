package myau.network;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import net.minecraft.network.Packet;

/** Shared owner-aware FIFO. All access is serialized by PacketPipeline's monitor. */
public abstract class PacketQueue {
    public record Delivery(Packet<?> packet, Runnable deliver, Consumer<Throwable> reject) {}

    /** Queues sharing a group are mutually exclusive, including while releasing a batch. */
    public static final class ExclusiveGroup {
        private PacketQueue queue;
    }

    private record Held(Delivery delivery, long due) {}

    private final Deque<Held> held = new ArrayDeque<>();
    protected final Object lock;
    private final ExclusiveGroup group;
    private boolean draining;
    private boolean replaying;

    protected PacketQueue(Object lock) {
        this(lock, null);
    }

    protected PacketQueue(Object lock, ExclusiveGroup group) {
        this.lock = lock;
        this.group = group;
    }

    private Object owner;
    private int delayTicks;

    public boolean acquire(Object claimant, int ticks) {
        synchronized (lock) {
            Objects.requireNonNull(claimant, "owner");
            if (ticks < -1)
                throw new IllegalArgumentException("Delay must be -1 (manual) or nonnegative");
            if (draining || group != null && group.queue != null && group.queue != this
                    || owner != null && owner != claimant)
                return false;
            if (group != null) group.queue = this;
            owner = claimant;
            delayTicks = ticks;
            return true;
        }
    }

    public boolean offer(Delivery delivery, long tick) {
        synchronized (lock) {
            if (owner == null && !(draining && replaying) || immediate(delivery.packet, held.isEmpty()))
                return false;
            held.addLast(new Held(delivery, deadline(tick)));
            return true;
        }
    }

    protected long deadline(long tick) {
        return delayTicks < 0 ? Long.MAX_VALUE : tick + delayTicks + 1;
    }

    protected long queueClock(long tick) { return tick; }

    protected abstract boolean immediate(Packet<?> packet, boolean empty);

    public boolean release(Object claimant, boolean replay) {
        synchronized (lock) {
            if (owner != claimant || owner == null)
                return false;
            drain(replay);
            return true;
        }
    }

    public void tick(long tick) {
        synchronized (lock) {
            while (!held.isEmpty() && held.peekFirst().due <= queueClock(tick)) finish(held.removeFirst().delivery, true);
        }
    }

    public void clear() {
        synchronized (lock) {
            drain(false);
        }
    }

    private void drain(boolean replay) {
        owner = null;
        if (draining) {
            if (!replay) replaying = false;
            return;
        }
        draining = true;
        replaying = replay;
        RuntimeException failure = null;
        try {
            // A completion callback may send again; keep that packet behind the existing tail.
            while (!held.isEmpty()) {
                try {
                    finish(held.removeFirst().delivery, replaying);
                } catch (RuntimeException callbackFailure) {
                    if (failure == null) failure = callbackFailure;
                    else if (failure != callbackFailure) failure.addSuppressed(callbackFailure);
                }
            }
        } finally {
            draining = replaying = false;
            if (group != null && group.queue == this) group.queue = null;
        }
        if (failure != null) throw failure;
    }

    public boolean ownedBy(Object claimant) {
        synchronized (lock) {
            return owner != null && owner == claimant;
        }
    }

    private void finish(Delivery delivery, boolean replay) {
        if (replay) {
            try {
                delivery.deliver.run();
            } catch (RuntimeException failure) {
                delivery.reject.accept(failure);
            }
        } else
            delivery.reject.accept(new CancellationException("Packet queue discarded"));
    }

    public int size() {
        synchronized (lock) {
            return held.size();
        }
    }

    public boolean active() {
        synchronized (lock) {
            return owner != null;
        }
    }
}
