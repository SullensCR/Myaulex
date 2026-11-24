package myau.network;

import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.connection.UserConnectionImpl;
import com.viaversion.viaversion.protocol.ProtocolPipelineImpl;
import de.florianmichael.vialoadingbase.ViaLoadingBase;
import de.florianmichael.viamcp.MCPVLBPipeline;
import io.netty.channel.Channel;
import java.nio.file.Path;

/** UI-independent ViaMCP entry point. Native 1.8 remains the default target. */
public final class ViaMCP {
    public static final int NATIVE_VERSION = 47;
    private static volatile boolean initialized;

    private ViaMCP() {}

    public static synchronized void initialize(Path directory) {
        if (initialized) return;
        ViaLoadingBase.ViaLoadingBaseBuilder.create()
                .runDirectory(directory.toFile()).nativeVersion(NATIVE_VERSION).build();
        initialized = true;
    }

    public static java.util.List<com.viaversion.viaversion.api.protocol.version.ProtocolVersion> availableVersions() {
        return com.viaversion.viaversion.api.protocol.version.ProtocolVersion.getProtocols().stream()
                .filter(v -> v.getVersion() >= 5 && !v.getName().toLowerCase(java.util.Locale.ROOT).contains("snapshot"))
                .toList();
    }
    public static int supportedProtocol(int id) {
        return availableVersions().stream().anyMatch(v -> v.getVersion()==id) ? id : NATIVE_VERSION;
    }
    public static synchronized void selectProtocol(int id) {
        int target=supportedProtocol(id);
        if (initialized) ViaLoadingBase.getInstance().reload(com.viaversion.viaversion.api.protocol.version.ProtocolVersion.getProtocol(target));
        else if (target!=NATIVE_VERSION) throw new IllegalStateException("ViaMCP is not initialized");
    }

    public static void inject(Channel channel) {
        if (!initialized || ViaLoadingBase.getInstance().getTargetVersion().getVersion() == NATIVE_VERSION) return;
        UserConnection user = new UserConnectionImpl(channel, true);
        new ProtocolPipelineImpl(user);
        channel.pipeline().addLast("via-mcp", new MCPVLBPipeline(user));
    }

    public static synchronized void shutdown() {
        if (initialized) {
            ((com.viaversion.viaversion.ViaManagerImpl) Via.getManager()).destroy();
            initialized = false;
        }
    }
}
