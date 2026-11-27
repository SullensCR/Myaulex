package myau.management;

import myau.network.PacketQueue;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S00PacketKeepAlive;
import net.minecraft.network.play.server.S01PacketJoinGame;
import net.minecraft.network.play.server.S06PacketUpdateHealth;
import net.minecraft.network.play.server.S07PacketRespawn;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.network.play.server.S40PacketDisconnect;

/** Holds server-to-client packets without delaying connection or health state. */
public final class BlinkInboundQueue extends PacketQueue {
    public BlinkInboundQueue(Object lock) {
        super(lock);
    }

    public boolean acquire(Object owner) {
        return acquire(owner, -1);
    }

    @Override
    protected boolean immediate(Packet<?> packet, boolean empty) {
        return packet instanceof S00PacketKeepAlive || packet instanceof S01PacketJoinGame
                || packet instanceof S06PacketUpdateHealth || packet instanceof S07PacketRespawn
                || packet instanceof S08PacketPlayerPosLook || packet instanceof S40PacketDisconnect;
    }
}
