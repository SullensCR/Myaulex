package myau.presence;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import myau.account.AuthConfig;
import myau.config.ClientSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Loads the public Discord configuration once per launch, then keeps the connection to the Discord
 * client running on this machine ready and publishes presence snapshots from it.
 */
public final class DiscordPresence implements AutoCloseable {
    private static final Logger LOGGER = LogManager.getLogger(DiscordPresence.class);
    static final String APPLICATION_ID_PROPERTY = "myau.discord.applicationId";
    static final String APPLICATION_ID_ENVIRONMENT = "MYAULEX_DISCORD_APP_ID";
    static final String ASSET_KEY_PROPERTY = "myau.discord.assetKey";
    static final String ASSET_KEY_ENVIRONMENT = "MYAULEX_DISCORD_ASSET_KEY";
    private static final int MAX_FAVICON = 65_536;

    /** Development overrides, or the remote endpoint that is read once per launch. */
    private record Bootstrap(DiscordPresenceConfig development, DiscordPresenceConfig.Transport remote) {
    }

    private final Object lock = new Object();
    private final DiscordPresenceConfig.Transport configTransport;
    private volatile PresenceEngine engine;
    private PresenceView latest;
    private boolean dirty;
    private boolean running;
    private boolean closed;
    private boolean warned;
    private Thread worker;
    private String faviconSource;
    private byte[] favicon;

    public DiscordPresence() {
        this(bootstrap());
    }

    private DiscordPresence(Bootstrap bootstrap) {
        this.configTransport = bootstrap.remote();
        if (bootstrap.development() == null && this.configTransport == null) {
            this.closed = true;
            return;
        }
        Thread loader = new Thread(() -> load(bootstrap.development()), "Myaulex-DiscordConfig");
        loader.setDaemon(true);
        loader.start();
    }

    /** Development-only constructor retained for local overrides and tests. */
    public DiscordPresence(String applicationId) {
        this(new Bootstrap(new DiscordPresenceConfig(applicationId, configuredAssetKey()), null));
    }

    DiscordPresence(DiscordPresenceConfig config) {
        this(new Bootstrap(config, null));
    }

    DiscordPresence(DiscordPresenceConfig.Transport transport) {
        this(new Bootstrap(null, transport));
    }

    /**
     * Development values replace the remote endpoint; a half-configured pair disables presence
     * instead of silently mixing local and remote values.
     */
    private static Bootstrap bootstrap() {
        String id = configuredApplicationId();
        String asset = configuredAssetKey();
        if (id.isEmpty() && asset.isEmpty()) {
            return new Bootstrap(null, DiscordPresenceConfig.http(AuthConfig.baseUrl()));
        }
        try {
            return new Bootstrap(new DiscordPresenceConfig(id, asset), null);
        } catch (IllegalArgumentException invalid) {
            LOGGER.warn("Discord development overrides need both {} and {}; presence disabled",
                    APPLICATION_ID_PROPERTY, ASSET_KEY_PROPERTY, invalid);
            return new Bootstrap(null, null);
        }
    }

    private void load(DiscordPresenceConfig development) {
        DiscordPresenceConfig config = development;
        try {
            if (config == null) config = DiscordPresenceConfig.load(this.configTransport);
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("Discord Rich Presence configuration unavailable; presence disabled", failure);
            return;
        }
        synchronized (this.lock) {
            if (this.closed) return;
            this.engine = engine(config);
            if (this.worker == null) start();
        }
    }

    private static PresenceEngine engine(DiscordPresenceConfig config) {
        return new PresenceEngine(DiscordIpc.factory(config.applicationId()), new UguuUploader(),
                System::currentTimeMillis, config.assetKey());
    }

    static String configuredApplicationId() {
        String value = System.getProperty(APPLICATION_ID_PROPERTY);
        if (value == null || value.isBlank()) value = System.getenv(APPLICATION_ID_ENVIRONMENT);
        return value == null ? "" : value.trim();
    }

    static String configuredAssetKey() {
        String value = System.getProperty(ASSET_KEY_PROPERTY);
        if (value == null || value.isBlank()) value = System.getenv(ASSET_KEY_ENVIRONMENT);
        return value == null ? "" : value.trim();
    }

    public void tick() {
        ClientSettings settings = myau.Myau.settings();
        if (settings == null) return;
        if (!settings.discordPresence.getValue()) {
            publish(PresenceView.DISABLED);
            return;
        }
        PresenceEngine engine = this.engine;
        if (engine == null) {
            warnOnce();
            return;
        }
        publish(new PresenceView(true, settings.discordAdvertisement.getValue(),
                settings.discordServerSharing.getValue(),
                settings.discordServerSharing.getValue() && settings.discordServerIcon.getValue(),
                screen(), address(), favicon(settings)));
    }

    private PresenceView.Screen screen() {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.theWorld == null) return PresenceView.Screen.MENU;
        return minecraft.isSingleplayer() ? PresenceView.Screen.SINGLEPLAYER : PresenceView.Screen.SERVER;
    }

    private String address() {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.theWorld == null || minecraft.isSingleplayer()) return "";
        ServerData data = minecraft.getCurrentServerData();
        return data == null || data.serverIP == null ? "" : data.serverIP;
    }

    private byte[] favicon(ClientSettings settings) {
        if (!settings.discordServerSharing.getValue() || !settings.discordServerIcon.getValue()) return null;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.theWorld == null || minecraft.isSingleplayer()) return null;
        ServerData data = minecraft.getCurrentServerData();
        return data == null ? null : favicon(data.getBase64EncodedIconData());
    }

    private byte[] favicon(String raw) {
        if (raw == null || raw.isEmpty() || raw.length() > MAX_FAVICON) {
            this.faviconSource = null;
            this.favicon = null;
            return null;
        }
        if (raw.equals(this.faviconSource)) return this.favicon;
        this.faviconSource = raw;
        this.favicon = decodeFavicon(raw);
        return this.favicon;
    }

    static byte[] decodeFavicon(String raw) {
        try {
            byte[] bytes = Base64.getDecoder().decode(raw);
            if (bytes.length < 8 || bytes.length > MAX_FAVICON) return null;
            if ((bytes[0] & 0xFF) != 0x89 || bytes[1] != 'P' || bytes[2] != 'N' || bytes[3] != 'G') return null;
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            return image == null || image.getWidth() <= 0 || image.getHeight() <= 0 ? null : bytes;
        } catch (IOException | RuntimeException invalid) {
            return null;
        }
    }

    private void publish(PresenceView view) {
        synchronized (this.lock) {
            if (!view.enabled() && this.worker == null) return;
            if (this.latest != null && this.latest.sameAs(view)) return;
            this.latest = view;
            this.dirty = true;
            if (this.worker == null && this.engine != null) start();
            this.lock.notifyAll();
        }
    }

    /** Connects to the local Discord client immediately instead of waiting for the first activity. */
    private void start() {
        this.running = true;
        this.worker = new Thread(this::run, "Myaulex-Discord");
        this.worker.setDaemon(true);
        this.worker.start();
    }

    private void run() {
        long wait = 0;
        while (true) {
            PresenceView view;
            synchronized (this.lock) {
                long deadline = wait <= 0 ? 0 : System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(wait);
                while (this.running && !this.dirty && deadline != 0) {
                    long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                    if (remaining <= 0) break;
                    try {
                        this.lock.wait(Math.max(1, remaining));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                if (!this.running) return;
                view = this.latest;
                this.dirty = false;
            }
            long next;
            try {
                next = view != null && view.enabled() ? this.engine.apply(view) : this.engine.standby();
            } catch (RuntimeException failure) {
                LOGGER.debug("Discord presence update failed", failure);
                next = 60_000;
            }
            wait = next <= 0 ? 1_000 : next;
        }
    }

    @Override public void close() {
        Thread thread;
        PresenceEngine engine;
        synchronized (this.lock) {
            this.closed = true;
            this.latest = PresenceView.DISABLED;
            this.dirty = true;
            this.running = false;
            this.lock.notifyAll();
            thread = this.worker;
            engine = this.engine;
        }
        if (thread == null) {
            if (engine != null) engine.close();
            return;
        }
        try {
            thread.join(1_500);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        if (engine != null && !thread.isAlive()) engine.close();
    }

    private void warnOnce() {
        if (this.warned) return;
        this.warned = true;
        LOGGER.warn("Discord Rich Presence configuration unavailable; presence disabled");
    }
}
