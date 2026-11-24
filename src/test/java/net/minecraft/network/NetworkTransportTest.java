package net.minecraft.network;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.epoll.Epoll;
import io.netty.channel.epoll.EpollServerSocketChannel;
import io.netty.channel.epoll.EpollSocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.network.handshake.client.C00Handshake;
import net.minecraft.network.status.INetHandlerStatusClient;
import net.minecraft.network.status.client.C01PacketPing;
import net.minecraft.network.status.server.S00PacketServerInfo;
import net.minecraft.network.status.server.S01PacketPong;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.IChatComponent;
import org.junit.Test;
import sun.misc.Unsafe;

/** Real loopback sockets and Minecraft codecs, without a game window or external server. */
public class NetworkTransportTest {
    @Test(timeout = 15000)
    public void requestedTransportExchangesPackets() throws Exception {
        Field blocklist = myau.network.ServerBlocklist.class.getDeclaredField("predicate");
        blocklist.setAccessible(true);
        Object previousBlocklist = blocklist.get(null);
        blocklist.set(null, (java.util.function.Predicate<String>) name -> false);
        Field unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        // Only the native preference and status ping handler are used; no world/server startup.
        NativeRequestedServer server = (NativeRequestedServer)
                ((Unsafe) unsafeField.get(null)).allocateInstance(NativeRequestedServer.class);
        NetworkSystem system = new NetworkSystem(server);
        boolean nativeAvailable = Epoll.isAvailable();
        try {
            InetAddress loopback = InetAddress.getLoopbackAddress();
            system.addLanEndpoint(loopback, 0);
            List<ChannelFuture> endpoints = field(NetworkSystem.class, system, "endpoints");
            Channel listener = endpoints.get(0).channel();
            assertEquals(nativeAvailable ? EpollServerSocketChannel.class : NioServerSocketChannel.class,
                    listener.getClass());
            int port = ((InetSocketAddress) listener.localAddress()).getPort();
            for (boolean requested : new boolean[] {true, false}) {
                NetworkManager client = NetworkManager.createNetworkManagerAndConnect(loopback, port, requested);
                try {
                    // The connect promise may finish before channelActive initializes the manager.
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
                    Channel channel;
                    while ((channel = field(NetworkManager.class, client, "channel")) == null
                            && System.nanoTime() < deadline) {
                        java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
                    }
                    assertNotNull("Client channel did not activate", channel);
                    channel.eventLoop().submit(() -> {}).sync();
                    assertEquals(requested && nativeAvailable ? EpollSocketChannel.class : NioSocketChannel.class,
                            channel.getClass());
                    CompletableFuture<S01PacketPong> pong = new CompletableFuture<>();
                    client.setNetHandler(new INetHandlerStatusClient() {
                        public void handleServerInfo(S00PacketServerInfo packet) {
                            pong.completeExceptionally(new AssertionError("Unexpected server info"));
                        }
                        public void handlePong(S01PacketPong packet) { pong.complete(packet); }
                        public void onDisconnect(IChatComponent reason) {
                            pong.completeExceptionally(new AssertionError(reason.getUnformattedText()));
                        }
                    });
                    client.sendPacket(new C00Handshake(47, loopback.getHostAddress(), port, EnumConnectionState.STATUS));
                    client.sendPacket(new C01PacketPing(123456789L), future -> {
                        if (!future.isSuccess()) pong.completeExceptionally(future.cause());
                    });
                    ByteBuf bytes = Unpooled.buffer();
                    try {
                        pong.get(5, TimeUnit.SECONDS).writePacketData(new PacketBuffer(bytes));
                        assertEquals(123456789L, bytes.readLong());
                    } finally { bytes.release(); }
                } finally { client.closeChannel(new ChatComponentText("Test finished")); }
            }
        } finally {
            system.terminateEndpoints();
            blocklist.set(null, previousBlocklist);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(Class<?> type, Object target, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return (T) field.get(target);
    }

    public static final class NativeRequestedServer extends IntegratedServer {
        private NativeRequestedServer() { super((Minecraft) null); }
        @Override public boolean shouldUseNativeTransport() { return true; }
        @Override public String getMOTD() { return "test"; }
        @Override public int getCurrentPlayerCount() { return 0; }
        @Override public int getMaxPlayers() { return 20; }
    }
}
