package net.minecraft.network;

import static org.junit.Assert.*;

import com.google.common.hash.Hashing;
import com.mojang.patchy.BlockedServers;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.PooledByteBufAllocator;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.DecoderException;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;
import myau.network.ServerBlocklist;
import net.minecraft.network.play.server.S02PacketChat;
import net.minecraft.network.play.server.S3FPacketCustomPayload;
import net.minecraft.util.*;
import org.junit.Test;

public class NetworkCodecCompatibilityTest {
    @Test
    public void encryptedCompressedPacketsSurviveFragmentationAndThresholdChanges() {
        NetworkManager sender = new NetworkManager(EnumPacketDirection.SERVERBOUND);
        NetworkManager receiver = new NetworkManager(EnumPacketDirection.CLIENTBOUND);
        EmbeddedChannel outbound = endpoint(sender, EnumPacketDirection.SERVERBOUND, EnumPacketDirection.CLIENTBOUND);
        EmbeddedChannel inbound = endpoint(receiver, EnumPacketDirection.CLIENTBOUND, EnumPacketDirection.SERVERBOUND);
        try {
            var key = new SecretKeySpec(new byte[16], "AES");
            sender.enableEncryption(key);
            receiver.enableEncryption(key);
            assertTrue(sender.getIsencrypted());
            assertTrue(receiver.getIsencrypted());
            for (int threshold : new int[] {256, 16, 32, -1}) {
                sender.setCompressionTreshold(threshold);
                receiver.setCompressionTreshold(threshold);
                for (String message : new String[] {"short", "long packet ".repeat(100)}) {
                    sender.sendPacket(new S02PacketChat(new ChatComponentText(message)));
                    outbound.runPendingTasks();
                    ByteBuf wire = outbound.readOutbound();
                    assertNotNull(wire);
                    try {
                        while (wire.isReadable()) inbound.writeInbound(wire.readRetainedSlice(Math.min(7, wire.readableBytes())));
                    } finally { wire.release(); }
                    S02PacketChat packet = inbound.readInbound();
                    assertNotNull(packet);
                    assertEquals(message, packet.getChatComponent().getUnformattedText());
                    assertNull(inbound.readInbound());
                }
            }
            assertNull(outbound.pipeline().get("compress"));
            assertNull(inbound.pipeline().get("decompress"));
        } finally {
            outbound.finishAndReleaseAll();
            inbound.finishAndReleaseAll();
        }
    }

    @Test
    public void packetBufferDelegatesNewApiAndKeepsRetainedViewsAlive() {
        ByteBuf raw = PooledByteBufAllocator.DEFAULT.buffer(32);
        PacketBuffer packet = new PacketBuffer(raw);
        packet.writeIntLE(0x12345678).writeLongLE(0x1122334455667788L);
        assertEquals(12, raw.writerIndex());
        assertEquals(0x12345678, packet.readIntLE());
        assertEquals(0x1122334455667788L, packet.readLongLE());
        assertEquals(12, raw.readerIndex());
        packet.clear();
        packet.writeCharSequence("ABC", StandardCharsets.UTF_8);
        assertEquals(1, packet.forEachByte(value -> value != 'B'));
        assertEquals("ABC", packet.getCharSequence(0, 3, StandardCharsets.UTF_8).toString());
        ByteBuf retained = packet.readRetainedSlice(3);
        assertEquals(2, raw.refCnt());
        packet.touch("migration check").release();
        assertEquals("ABC", retained.toString(StandardCharsets.UTF_8));
        assertTrue(retained.release());
    }

    @Test
    public void malformedFramesAndCompressionSizesAreStillRejected() {
        EmbeddedChannel frames = new EmbeddedChannel(new MessageDeserializer2());
        try {
            assertThrows(DecoderException.class,
                    () -> frames.writeInbound(Unpooled.wrappedBuffer(new byte[] {(byte) 0x80, (byte) 0x80, (byte) 0x80})));
        } finally { frames.finishAndReleaseAll(); }
        for (int size : new int[] {1, 2097153}) {
            EmbeddedChannel compressed = new EmbeddedChannel(new NettyCompressionDecoder(256));
            PacketBuffer bytes = new PacketBuffer(Unpooled.buffer());
            bytes.writeVarIntToBuffer(size);
            try {
                assertThrows(DecoderException.class, () -> compressed.writeInbound(bytes));
            } finally { compressed.finishAndReleaseAll(); }
        }
    }

    @Test
    public void mojangBlocklistStillRejectsHostnamesAndIpWildcardsBeforeConnecting() throws Exception {
        var blocked = new BlockedServers(List.of(hash("*.blocked.example"), hash("192.0.2.*")));
        assertTrue(blocked.test("sub.blocked.example"));
        assertTrue(blocked.test("_minecraft._tcp.sub.blocked.example."));
        assertTrue(blocked.test("192.0.2.9"));
        assertFalse(blocked.test("allowed.example"));
        Field predicate = ServerBlocklist.class.getDeclaredField("predicate");
        predicate.setAccessible(true);
        Object previous = predicate.get(null);
        try {
            predicate.set(null, blocked);
            InetAddress denied = InetAddress.getByAddress("sub.blocked.example", new byte[] {127, 0, 0, 1});
            assertThrows(io.netty.channel.ChannelException.class,
                    () -> NetworkManager.createNetworkManagerAndConnect(denied, 1, true));
            assertEquals("sub.blocked.example", net.minecraft.client.multiplayer.ServerAddress
                    .fromString("sub.blocked.example").getIP());
        } finally { predicate.set(null, previous); }
    }

    @Test
    public void legacyPingAcceptsPooledDirectBuffers() throws Exception {
        Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        var server = (NetworkTransportTest.NativeRequestedServer)
                ((sun.misc.Unsafe) unsafeField.get(null)).allocateInstance(NetworkTransportTest.NativeRequestedServer.class);
        EmbeddedChannel channel = new EmbeddedChannel() {
            @Override protected java.net.SocketAddress remoteAddress0() {
                return new java.net.InetSocketAddress("127.0.0.1", 25565);
            }
        };
        channel.pipeline().addLast("legacy_query", new PingResponseHandler(new NetworkSystem(server)));
        ByteBuf request = PooledByteBufAllocator.DEFAULT.directBuffer();
        request.writeByte(254).writeByte(1).writeByte(250);
        byte[] name = "MC|PingHost".getBytes(StandardCharsets.UTF_16BE);
        request.writeShort(name.length / 2).writeBytes(name);
        byte[] hostname = "localhost".getBytes(StandardCharsets.UTF_16BE);
        request.writeShort(3 + hostname.length + 4).writeByte(74);
        request.writeShort(hostname.length / 2).writeBytes(hostname).writeInt(25565);
        try {
            channel.writeInbound(request);
            ByteBuf response = channel.readOutbound();
            assertNotNull(response);
            try {
                assertEquals(255, response.readUnsignedByte());
                String text = response.readCharSequence(response.readUnsignedShort() * 2,
                        StandardCharsets.UTF_16BE).toString();
                assertEquals("\u00a71\u0000127\u00001.8.9\u0000test\u00000\u000020", text);
            } finally { response.release(); }
            assertEquals(0, request.refCnt());
        } finally { channel.finishAndReleaseAll(); }
    }

    @Test
    public void closedChannelReleasesDecodedCustomPayload() throws Exception {
        NetworkManager manager = new NetworkManager(EnumPacketDirection.CLIENTBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(manager);
        S3FPacketCustomPayload packet = decodedPayload();
        ByteBuf owned = packet.getBufferData();
        try {
            channel.close();
            manager.channelRead0(channel.pipeline().context(manager), packet);
            assertEquals(0, owned.refCnt());
        } finally {
            channel.finishAndReleaseAll();
        }
    }

    private static S3FPacketCustomPayload decodedPayload() throws Exception {
        PacketBuffer wire = new PacketBuffer(Unpooled.buffer());
        wire.writeString("MC|Brand");
        wire.writeString("test");
        S3FPacketCustomPayload packet = new S3FPacketCustomPayload();
        try {
            packet.readPacketData(wire);
        } finally {
            wire.release();
        }
        return packet;
    }

    private static String hash(String name) {
        return Hashing.sha1().hashString(name, StandardCharsets.ISO_8859_1).toString();
    }

    private static EmbeddedChannel endpoint(NetworkManager manager, EnumPacketDirection receive, EnumPacketDirection send) {
        EmbeddedChannel channel = new EmbeddedChannel(new ChannelInitializer<Channel>() {
            @Override protected void initChannel(Channel channel) {
                channel.config().setAllocator(PooledByteBufAllocator.DEFAULT);
                channel.pipeline().addLast("splitter", new MessageDeserializer2());
                channel.pipeline().addLast("decoder", new MessageDeserializer(receive));
                channel.pipeline().addLast("prepender", new MessageSerializer2());
                channel.pipeline().addLast("encoder", new MessageSerializer(send));
                channel.pipeline().addLast("packet_handler", manager);
            }
        });
        manager.setConnectionState(EnumConnectionState.PLAY);
        channel.pipeline().remove(manager);
        return channel;
    }
}
