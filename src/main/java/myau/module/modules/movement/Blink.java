package myau.module.modules.movement;

import myau.Myau;
import myau.event.EventTarget;
import myau.event.types.EventType;
import myau.event.types.Priority;
import myau.events.FrameEvent;
import myau.events.PacketArrivalEvent;
import myau.events.PacketEvent;
import myau.module.Module;
import myau.network.PacketQueue;
import myau.property.properties.BooleanProperty;
import myau.property.properties.IntProperty;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.server.S06PacketUpdateHealth;
import net.minecraft.network.play.server.S19PacketEntityStatus;

/** Holds inbound and/or outbound traffic, flushing on a pulse or a safety trigger. */
public final class Blink extends Module {
    public final BooleanProperty inbound = new BooleanProperty("inbound", false);
    public final BooleanProperty inboundPulse = new BooleanProperty("inbound-pulse", false);
    public final IntProperty inboundDuration = new IntProperty(
            "inbound-duration", 100, 25, 500, () -> this.inboundPulse.getValue());
    public final BooleanProperty outbound = new BooleanProperty("outbound", true);
    public final BooleanProperty outboundPulse = new BooleanProperty("outbound-pulse", false);
    public final IntProperty outboundDuration = new IntProperty(
            "outbound-duration", 100, 25, 500, () -> this.outboundPulse.getValue());
    public final BooleanProperty disableOnInteraction = new BooleanProperty("disable-on-interaction", true);
    public final BooleanProperty disableOnHit = new BooleanProperty("disable-on-hit", true);

    private volatile int selfId = Integer.MIN_VALUE;
    private volatile float lastHealth = Float.NaN;
    private double inboundElapsed;
    private double outboundElapsed;

    public Blink() {
        super("Blink", false);
        inbound.setDisplayName("Inbound");
        inboundPulse.setDisplayName("Pulse");
        inboundDuration.setDisplayName("Duration");
        outbound.setDisplayName("Outbound");
        outboundPulse.setDisplayName("Pulse");
        outboundDuration.setDisplayName("Duration");
        disableOnInteraction.setDisplayName("Disable on interaction");
        disableOnHit.setDisplayName("Disable when hit");
        inboundPulse.childOf(inbound);
        inboundDuration.childOf(inboundPulse);
        outboundPulse.childOf(outbound);
        outboundDuration.childOf(outboundPulse);
    }

    @Override
    public void onEnabled() {
        resetTransient();
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft != null && minecraft.thePlayer != null) {
            selfId = minecraft.thePlayer.getEntityId();
            lastHealth = minecraft.thePlayer.getHealth();
        }
        syncQueues();
    }

    @Override
    public void onDisabled() {
        releaseAll();
        resetTransient();
    }

    @Override
    public void resetSession() {
        try {
            super.resetSession();
        } finally {
            resetTransient();
        }
    }

    @EventTarget
    public void onFrame(FrameEvent event) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (!isOperational() || !Myau.gameplayAllowed(this) || minecraft == null
                || minecraft.thePlayer == null || minecraft.theWorld == null || minecraft.thePlayer.isDead) {
            releaseAll();
            return;
        }
        selfId = minecraft.thePlayer.getEntityId();
        lastHealth = minecraft.thePlayer.getHealth();
        syncQueues();
        inboundElapsed = pulse(inboundElapsed, inbound.getValue(), inboundPulse.getValue(),
                inboundDuration.getValue(), event.elapsedSeconds(), true);
        outboundElapsed = pulse(outboundElapsed, outbound.getValue(), outboundPulse.getValue(),
                outboundDuration.getValue(), event.elapsedSeconds(), false);
    }

    /** Interaction packets must leave immediately so the server and client do not disagree. */
    @EventTarget(Priority.LOWEST)
    public void onPacket(PacketEvent event) {
        if (event.getType() != EventType.SEND || event.isCancelled() || !isOperational()
                || !disableOnInteraction.getValue() || !isInteraction(event.getPacket())) {
            return;
        }
        setEnabled(false);
    }

    /** PacketArrivalEvent runs on Netty; only schedule client-thread state changes from it. */
    @EventTarget(Priority.HIGHEST)
    public void onArrival(PacketArrivalEvent event) {
        if (!isOperational() || !disableOnHit.getValue()) {
            return;
        }
        if (isDamage(event.getPacket(), selfId, lastHealth)) {
            disableSoon();
        }
    }

    static boolean isInteraction(Packet<?> packet) {
        if (packet instanceof C02PacketUseEntity || packet instanceof C08PacketPlayerBlockPlacement) {
            return true;
        }
        if (packet instanceof C07PacketPlayerDigging digging) {
            return digging.getStatus() == C07PacketPlayerDigging.Action.START_DESTROY_BLOCK
                    || digging.getStatus() == C07PacketPlayerDigging.Action.STOP_DESTROY_BLOCK
                    || digging.getStatus() == C07PacketPlayerDigging.Action.ABORT_DESTROY_BLOCK;
        }
        return false;
    }

    static boolean isDamage(Packet<?> packet, int selfId, float previousHealth) {
        if (packet instanceof S19PacketEntityStatus status) {
            return status.myauEntityId() == selfId && status.getOpCode() == 2;
        }
        return packet instanceof S06PacketUpdateHealth health
                && Float.isFinite(previousHealth) && health.getHealth() < previousHealth - 0.01F;
    }

    private double pulse(double elapsed, boolean direction, boolean pulse, int durationMillis,
            double frameSeconds, boolean incoming) {
        if (!direction || !pulse) {
            return 0.0D;
        }
        double next = elapsed + Math.max(0.0D, frameSeconds);
        if (next * 1000.0D < durationMillis) {
            return next;
        }
        if (incoming) {
            flushInbound();
        } else {
            flushOutbound();
        }
        return 0.0D;
    }

    private void syncQueues() {
        var packets = Myau.packets();
        if (packets == null) {
            return;
        }
        synchronized (packets) {
            sync(packets.blinkIncoming, inbound.getValue());
            sync(packets.blink, outbound.getValue());
        }
    }

    private void sync(PacketQueue queue, boolean wanted) {
        if (wanted) {
            if (!queue.ownedBy(this)) {
                // A competing owner keeps the queue until it releases; retry next frame.
                queue.acquire(this, -1);
            }
        } else if (queue.ownedBy(this)) {
            queue.release(this, true);
        }
    }

    private void flushInbound() {
        var packets = Myau.packets();
        if (packets == null) {
            return;
        }
        synchronized (packets) {
            if (packets.blinkIncoming.ownedBy(this)) {
                packets.blinkIncoming.release(this, true);
                packets.blinkIncoming.acquire(this);
            }
        }
    }

    private void flushOutbound() {
        var packets = Myau.packets();
        if (packets == null) {
            return;
        }
        synchronized (packets) {
            if (packets.blink.ownedBy(this)) {
                packets.blink.release(this, true);
                packets.blink.acquire(this);
            }
        }
    }

    private void releaseAll() {
        var packets = Myau.packets();
        if (packets == null) {
            return;
        }
        synchronized (packets) {
            packets.blinkIncoming.release(this, true);
            packets.blink.release(this, true);
        }
        inboundElapsed = 0.0D;
        outboundElapsed = 0.0D;
    }

    private void disableSoon() {
        var packets = Myau.packets();
        if (packets == null) {
            return;
        }
        packets.executeClient(() -> {
            if (isOperational() && disableOnHit.getValue()) {
                setEnabled(false);
            }
        });
    }

    private void resetTransient() {
        inboundElapsed = 0.0D;
        outboundElapsed = 0.0D;
        selfId = Integer.MIN_VALUE;
        lastHealth = Float.NaN;
    }

    @Override
    public String[] getSuffix() {
        boolean in = inbound.getValue();
        boolean out = outbound.getValue();
        if (!in && !out) {
            return new String[]{"off"};
        }
        return new String[]{in ? out ? "in+out" : "in" : "out"};
    }
}
