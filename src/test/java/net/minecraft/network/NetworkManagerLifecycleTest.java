package net.minecraft.network;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.concurrent.Future;
import io.netty.util.concurrent.GenericFutureListener;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.network.status.client.C01PacketPing;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ITickable;
import org.junit.Test;

public class NetworkManagerLifecycleTest {
    @Test
    public void uuidNullExceptionGetsHelpfulDisconnectReason() throws Exception {
        assertDisconnectReason(new NullPointerException("Cannot invoke \"java.util.UUID.toString()\" because \"value\" is null"),
                "UUID is null, did you sign into a Minecraft account?");
        assertDisconnectReason(new NullPointerException("another error"),
                "Internal Exception: java.lang.NullPointerException: another error");
    }

    private void assertDisconnectReason(Throwable error, String expected) throws Exception {
        NetworkManager manager = new NetworkManager(EnumPacketDirection.CLIENTBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(manager);
        try {
            manager.exceptionCaught(null, error);
            assertEquals(expected, ((ChatComponentTranslation) manager.getExitMessage()).getFormatArgs()[0]);
        } finally {
            channel.finishAndReleaseAll();
        }
    }

    @Test
    public void tickBeforeChannelActivationKeepsQueuedPacketAndCompletionListener() {
        NetworkManager manager = new NetworkManager(EnumPacketDirection.CLIENTBOUND);
        TickHandler handler = new TickHandler();
        manager.setNetHandler(handler);
        C01PacketPing packet = new C01PacketPing(123456789L);
        AtomicInteger completed = new AtomicInteger();
        manager.sendPacket(packet, (GenericFutureListener<Future<? super Void>>) future -> {
            assertTrue(future.isSuccess());
            completed.incrementAndGet();
        });
        EmbeddedChannel channel = null;
        try {
            assertTrue(manager.hasNoChannel());
            manager.processReceivedPackets();
            assertEquals(1, handler.ticks);
            assertEquals(0, completed.get());
            assertTrue(manager.hasNoChannel());

            channel = new EmbeddedChannel(manager);
            assertFalse(manager.hasNoChannel());
            assertTrue(manager.isChannelOpen());
            assertEquals(0, completed.get());
            manager.processReceivedPackets();
            channel.runPendingTasks();
            assertSame(packet, channel.readOutbound());
            assertNull(channel.readOutbound());
            assertEquals(1, completed.get());
            assertEquals(2, handler.ticks);
        } finally {
            if (channel != null) channel.finishAndReleaseAll();
        }
    }

    private static final class TickHandler implements INetHandler, ITickable {
        private int ticks;
        @Override public void update() { ticks++; }
        @Override public void onDisconnect(IChatComponent reason) { }
    }
}
