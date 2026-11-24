package net.minecraft.network;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.local.LocalChannel;
import io.netty.channel.local.LocalServerChannel;
import java.lang.reflect.Field;
import java.net.SocketAddress;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.network.handshake.INetHandlerHandshakeServer;
import net.minecraft.network.handshake.client.C00Handshake;
import net.minecraft.network.status.INetHandlerStatusClient;
import net.minecraft.network.status.INetHandlerStatusServer;
import net.minecraft.network.status.client.C01PacketPing;
import net.minecraft.network.status.server.S00PacketServerInfo;
import net.minecraft.network.status.server.S01PacketPong;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.IChatComponent;
import org.junit.Test;
import sun.misc.Unsafe;

public class LocalNetworkTransportTest {
    @Test(timeout = 15000)
    public void localEndpointActivatesExchangesPacketsAndCleansUp() throws Exception {
        Field unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        LocalEndpointServer server = (LocalEndpointServer)
                ((Unsafe) unsafeField.get(null)).allocateInstance(LocalEndpointServer.class);
        NetworkSystem system = new NetworkSystem(server);
        NetworkManager client = null;
        NetworkManager serverManager = null;
        try {
            SocketAddress address = system.addLocalEndpoint();
            List<ChannelFuture> endpoints = field(NetworkSystem.class, system, "endpoints");
            assertEquals(LocalServerChannel.class, endpoints.get(0).channel().getClass());

            client = NetworkManager.provideLocalClient(address);
            Channel clientChannel = awaitChannel(client);
            assertEquals(LocalChannel.class, clientChannel.getClass());
            List<NetworkManager> managers = field(NetworkSystem.class, system, "networkManagers");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while ((managers.isEmpty() || managers.get(0).hasNoChannel()) && System.nanoTime() < deadline) {
                java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
            }
            assertFalse("Local server child did not activate", managers.isEmpty());
            serverManager = managers.get(0);
            Channel serverChannel = awaitChannel(serverManager);
            assertEquals(LocalChannel.class, serverChannel.getClass());

            NetworkManager connectedServer = serverManager;
            serverChannel.eventLoop().submit(() -> connectedServer.setNetHandler(new INetHandlerHandshakeServer() {
                public void processHandshake(C00Handshake packet) {
                    connectedServer.setConnectionState(EnumConnectionState.STATUS);
                    connectedServer.setNetHandler(new INetHandlerStatusServer() {
                        public void processServerQuery(net.minecraft.network.status.client.C00PacketServerQuery packet) {
                            throw new AssertionError("Unexpected status query");
                        }
                        public void processPing(C01PacketPing packet) {
                            connectedServer.sendPacket(new S01PacketPong(packet.getClientTime()));
                        }
                        public void onDisconnect(IChatComponent reason) { }
                    });
                }
                public void onDisconnect(IChatComponent reason) { }
            })).sync();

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
            client.sendPacket(new C00Handshake(47, "local", 0, EnumConnectionState.STATUS));
            client.sendPacket(new C01PacketPing(123456789L));
            ByteBuf response = Unpooled.buffer();
            try {
                pong.get(5, TimeUnit.SECONDS).writePacketData(new PacketBuffer(response));
                assertEquals(123456789L, response.readLong());
            } finally {
                response.release();
            }
        } finally {
            if (client != null) client.closeChannel(new ChatComponentText("Test finished"));
            if (serverManager != null) serverManager.closeChannel(new ChatComponentText("Test finished"));
            system.terminateEndpoints();
        }

        assertFalse(client.isChannelOpen());
        assertFalse(serverManager.isChannelOpen());
    }

    private static Channel awaitChannel(NetworkManager manager) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        Channel channel;
        while ((channel = field(NetworkManager.class, manager, "channel")) == null
                && System.nanoTime() < deadline) {
            java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
        assertNotNull("Local channel did not activate", channel);
        return channel;
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(Class<?> type, Object target, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return (T) field.get(target);
    }

    public static final class LocalEndpointServer extends IntegratedServer {
        private LocalEndpointServer() { super((Minecraft) null); }
    }
}
