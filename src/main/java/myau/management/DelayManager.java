package myau.management;

import myau.network.PacketQueue;
import java.util.Objects;
import java.util.function.LongSupplier;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S00PacketKeepAlive;
import net.minecraft.network.play.server.S01PacketJoinGame;
import net.minecraft.network.play.server.S07PacketRespawn;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.network.play.server.S19PacketEntityStatus;
import net.minecraft.network.play.server.S21PacketChunkData;
import net.minecraft.network.play.server.S22PacketMultiBlockChange;
import net.minecraft.network.play.server.S23PacketBlockChange;
import net.minecraft.network.play.server.S26PacketMapChunkBulk;
import net.minecraft.network.play.server.S38PacketPlayerListItem;
import net.minecraft.network.play.server.S3BPacketScoreboardObjective;
import net.minecraft.network.play.server.S3CPacketUpdateScore;
import net.minecraft.network.play.server.S3DPacketDisplayScoreboard;
import net.minecraft.network.play.server.S3EPacketTeams;
import net.minecraft.network.play.server.S47PacketPlayerListHeaderFooter;

public final class DelayManager extends PacketQueue {
    /** Packet-only callbacks run under the pipeline monitor; never read mutable world state here. */
    public interface Observer {
        boolean immediate(Packet<?> packet);
        void queued(Packet<?> packet);
        void delivered(Packet<?> packet);
    }

    private final LongSupplier nanoClock;
    private Observer observer;
    private long delayNanos;
    private boolean realtime;

    public DelayManager(Object lock) { this(lock, System::nanoTime); }

    public DelayManager(Object lock, LongSupplier nanoClock) {
        super(lock);
        this.nanoClock = Objects.requireNonNull(nanoClock);
    }

    @Override
    public boolean acquire(Object owner, int ticks) {
        synchronized (lock) {
            if (realtime && size() > 0) return false;
            if (!super.acquire(owner, ticks)) return false;
            realtime = false;
            observer = null;
            return true;
        }
    }

    public boolean acquireMillis(Object owner, int milliseconds, Observer observer) {
        if (milliseconds < 0 || milliseconds > 1000) throw new IllegalArgumentException("Delay must be 0–1000 ms");
        Objects.requireNonNull(observer);
        synchronized (lock) {
            if (size() > 0 && (!realtime || this.observer != observer)) return false;
            if (!super.acquire(owner, -1)) return false;
            realtime = true;
            delayNanos = milliseconds * 1_000_000L;
            this.observer = observer;
            return true;
        }
    }

    public void pollRealtime() {
        synchronized (lock) {
            if (realtime) super.tick(0);
        }
    }

    @Override protected long deadline(long tick) {
        return realtime ? nanoClock.getAsLong() + delayNanos : super.deadline(tick);
    }

    @Override protected long queueClock(long tick) {
        return realtime ? nanoClock.getAsLong() : super.queueClock(tick);
    }

    /** Capture before queuing so a released batch keeps its original observer at actual processing. */
    public Observer observerFor(Packet<?> packet) {
        synchronized (lock) {
            return active() && !immediate(packet, size() == 0) ? observer : null;
        }
    }

    @Override public boolean offer(Delivery delivery, long tick) {
        synchronized (lock) {
            if (!super.offer(delivery, tick)) return false;
            if (observer != null) observer.queued(delivery.packet());
            return true;
        }
    }

    @Override public boolean release(Object owner, boolean replay) {
        synchronized (lock) {
            if (!ownedBy(owner)) return false;
            try { return super.release(owner, replay); }
            finally { observer = null; realtime = false; }
        }
    }

    @Override public void clear() {
        synchronized (lock) {
            try { super.clear(); }
            finally { observer = null; realtime = false; }
        }
    }

    public volatile int localEntityId = Integer.MIN_VALUE;

    @Override
    protected boolean immediate(Packet<?> packet, boolean empty) {
        return observer != null && observer.immediate(packet) || isImmediatePacket(packet)
                || packet instanceof S19PacketEntityStatus status
                && (status.myauEntityId() != localEntityId || status.getOpCode() != 2);
    }

    public static boolean isImmediatePacket(Packet<?> packet) {
        return packet instanceof S00PacketKeepAlive || packet instanceof S08PacketPlayerPosLook
                || packet instanceof S3BPacketScoreboardObjective || packet instanceof S3CPacketUpdateScore
                || packet instanceof S3DPacketDisplayScoreboard || packet instanceof S3EPacketTeams
                || packet instanceof S38PacketPlayerListItem
                || packet instanceof S47PacketPlayerListHeaderFooter || packet instanceof S21PacketChunkData
                || packet instanceof S22PacketMultiBlockChange || packet instanceof S23PacketBlockChange
                || packet instanceof S26PacketMapChunkBulk || packet instanceof S01PacketJoinGame
                || packet instanceof S07PacketRespawn;
    }
}
