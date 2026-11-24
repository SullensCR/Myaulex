package myau.management;

import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.network.play.client.C0APacketAnimation;

public class PlayerStateManager {
    private static final Object MIXED_OWNERS = new Object();
    private record OwnedPacket(Object owner, Packet<?> packet) {}
    private final ThreadLocal<OwnedPacket> sending = new ThreadLocal<>();
    private volatile Object diggingOwner;
    private volatile Object placingOwner;

    /** Attributes only this packet; nested sends and completion callbacks do not inherit its owner. */
    public void sendOwned(Object owner, Packet<?> packet, Consumer<Packet<?>> sender) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(packet, "packet");
        OwnedPacket previous = sending.get();
        sending.set(new OwnedPacket(owner, packet));
        try {
            sender.accept(packet);
        } finally {
            if (previous == null)
                sending.remove();
            else
                sending.set(previous);
        }
    }

    /** Observed dig/place intents from another owner remain conflicting until the next C03. */
    public boolean conflictsWith(Object owner) {
        return digging && (owner == null || diggingOwner != owner)
                || placing && (owner == null || placingOwner != owner);
    }

    public volatile boolean attacking = false;
    public volatile boolean digging = false;
    public volatile boolean placing = false;
    public volatile boolean swapping = false;
    public volatile boolean swinging = false;

    public void reset() {
        attacking = digging = placing = swapping = swinging = false;
        diggingOwner = placingOwner = null;
    }

    public void handlePacket(Packet<?> packet) {
        Object owner = null;
        if (packet instanceof C07PacketPlayerDigging || packet instanceof C08PacketPlayerBlockPlacement) {
            OwnedPacket intent = sending.get();
            owner = intent != null && intent.packet() == packet ? intent.owner() : null;
        }
        if (packet instanceof C02PacketUseEntity) {
            this.attacking = true;
        }
        if (packet instanceof C07PacketPlayerDigging) {
            diggingOwner = !digging ? owner : diggingOwner == owner ? owner : MIXED_OWNERS;
            this.digging = true;
        }
        if (packet instanceof C08PacketPlayerBlockPlacement) {
            placingOwner = !placing ? owner : placingOwner == owner ? owner : MIXED_OWNERS;
            this.placing = true;
        }
        if (packet instanceof C09PacketHeldItemChange) {
            this.swapping = true;
        }
        if (packet instanceof C0APacketAnimation) {
            this.swinging = true;
        }
        if (packet instanceof C03PacketPlayer) {
            this.attacking = false;
            this.digging = false;
            this.placing = false;
            this.swapping = false;
            this.swinging = false;
            diggingOwner = placingOwner = null;
        }
    }
}
