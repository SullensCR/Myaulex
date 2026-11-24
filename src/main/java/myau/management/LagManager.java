package myau.management;

import myau.network.PacketQueue;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C00PacketKeepAlive;
import net.minecraft.network.play.client.C01PacketChatMessage;

public final class LagManager extends PacketQueue {
    public LagManager(Object lock) {
        super(lock);
    }

    public LagManager(Object lock, ExclusiveGroup group) {
        super(lock, group);
    }

    @Override
    protected boolean immediate(Packet<?> packet, boolean empty) {
        return packet instanceof C00PacketKeepAlive || packet instanceof C01PacketChatMessage;
    }
}
