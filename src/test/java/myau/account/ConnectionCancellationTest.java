package myau.account;
import static org.junit.Assert.*;
import java.lang.reflect.Field;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.client.multiplayer.GuiConnecting;
import net.minecraft.network.EnumPacketDirection;
import net.minecraft.network.NetworkManager;
import org.junit.Test;
public class ConnectionCancellationTest {
    @Test public void restrictionCanAbortAPendingConnectionWithoutConstructingAWindow() throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true);
        GuiConnecting connecting = (GuiConnecting)((sun.misc.Unsafe)field.get(null)).allocateInstance(GuiConnecting.class);
        NetworkManager network = new NetworkManager(EnumPacketDirection.CLIENTBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(network);
        Field pending = GuiConnecting.class.getDeclaredField("networkManager"); pending.setAccessible(true); pending.set(connecting, network);
        connecting.abort();
        assertFalse(channel.isOpen());
        Field cancelled = GuiConnecting.class.getDeclaredField("cancel"); cancelled.setAccessible(true); assertTrue(cancelled.getBoolean(connecting));
        channel.finishAndReleaseAll();
    }
}
