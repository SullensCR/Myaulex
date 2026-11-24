package myau.management;

import myau.network.PacketQueue;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C00PacketKeepAlive;
import net.minecraft.network.play.client.C01PacketChatMessage;
import net.minecraft.network.play.client.C0FPacketConfirmTransaction;

public final class BlinkManager extends PacketQueue {
    public BlinkManager(Object lock) {
        super(lock);
    }

    public BlinkManager(Object lock, ExclusiveGroup group) {
        super(lock, group);
    }

    public boolean acquire(Object owner) {
        return acquire(owner, -1);
    }

    @Override
    protected boolean immediate(Packet<?> packet, boolean empty) {
        return packet instanceof C00PacketKeepAlive || packet instanceof C01PacketChatMessage
                || (empty && packet instanceof C0FPacketConfirmTransaction);
    }
}
