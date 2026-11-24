package myau.events;

import myau.event.events.Event;
import net.minecraft.network.Packet;

/** Read-only Netty-thread observation of a successful, current play-packet channel write.
 * This is neither server acknowledgement nor permission to mutate game state. */
public record PacketWriteEvent(Packet<?> packet) implements Event {}
