package net.minecraft.network;

import static org.junit.Assert.*;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import de.florianmichael.vialoadingbase.ViaLoadingBase;
import io.netty.buffer.ByteBuf;
import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.file.Files;
import myau.network.ViaMCP;
import net.minecraft.network.handshake.client.C00Handshake;
import net.minecraft.util.*;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

public class ViaMCPIntegrationTest {
    @BeforeClass public static void start() throws Exception {
        ViaMCP.initialize(Files.createTempDirectory("myaulex-via-test"));
    }

    @AfterClass public static void stop() { ViaMCP.shutdown(); }

    @Test public void nativeTargetDoesNotInstallTranslation() {
        ViaLoadingBase.getInstance().reload(ProtocolVersion.v1_8);
        EmbeddedChannel channel = new EmbeddedChannel();
        try {
            ViaMCP.inject(channel);
            assertNull(channel.pipeline().get("via-mcp"));
        } finally { channel.finishAndReleaseAll(); }
    }

    @Test public void handshakeTranslatesAndCompressionOrderSurvivesChanges() {
        ViaLoadingBase.getInstance().reload(ProtocolVersion.v1_9);
        NetworkManager manager = new NetworkManager(EnumPacketDirection.CLIENTBOUND);
        EmbeddedChannel channel = new EmbeddedChannel();
        channel.pipeline().addLast("splitter", new MessageDeserializer2());
        channel.pipeline().addLast("decoder", new MessageDeserializer(EnumPacketDirection.CLIENTBOUND));
        channel.pipeline().addLast("prepender", new MessageSerializer2());
        channel.pipeline().addLast("encoder", new MessageSerializer(EnumPacketDirection.SERVERBOUND));
        channel.pipeline().addLast("packet_handler", manager);
        channel.pipeline().fireChannelActive();
        try {
            ViaMCP.inject(channel);
            assertNotNull(channel.pipeline().get("via-encoder"));
            channel.writeOutbound(new C00Handshake(47, "localhost", 25565, EnumConnectionState.LOGIN));
            ByteBuf wire = channel.readOutbound();
            assertNotNull(wire);
            try {
                PacketBuffer packet = new PacketBuffer(wire);
                packet.readVarIntFromBuffer(); // frame length
                assertEquals(0, packet.readVarIntFromBuffer());
                assertEquals(107, packet.readVarIntFromBuffer());
                assertEquals("localhost", packet.readStringFromBuffer(255));
                assertEquals(25565, packet.readUnsignedShort());
                assertEquals(2, packet.readVarIntFromBuffer());
                assertFalse(packet.isReadable());
            } finally { wire.release(); }
            manager.setConnectionState(EnumConnectionState.PLAY);
            channel.pipeline().remove(manager);
            var via = (de.florianmichael.viamcp.MCPVLBPipeline) channel.pipeline().get("via-mcp");
            via.getUser().getProtocolInfo().setState(com.viaversion.viaversion.api.protocol.packet.State.PLAY);
            ByteBuf keepAlive = channel.alloc().buffer();
            keepAlive.writeByte(2).writeByte(0x1f).writeByte(123);
            channel.writeInbound(keepAlive);
            net.minecraft.network.play.server.S00PacketKeepAlive translated = channel.readInbound();
            assertNotNull(translated);
            assertEquals(123, translated.func_149134_c());
            assertNull(channel.readInbound());
            for (int threshold : new int[] {256, 16, -1, 32}) {
                manager.setCompressionTreshold(threshold);
                var names = channel.pipeline().names();
                assertTrue(names.indexOf("via-decoder") < names.indexOf("decoder"));
                assertTrue(names.indexOf("via-encoder") < names.indexOf("encoder"));
                if (threshold >= 0) {
                    assertTrue(names.indexOf("decompress") < names.indexOf("via-decoder"));
                    assertTrue(names.indexOf("compress") < names.indexOf("via-encoder"));
                }
            }
        } finally {
            channel.finishAndReleaseAll();
            ViaLoadingBase.getInstance().reload(ProtocolVersion.v1_8);
        }
    }
}
