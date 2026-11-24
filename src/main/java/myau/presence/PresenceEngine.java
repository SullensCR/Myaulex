package myau.presence;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Rich Presence state machine. Every method runs on the presence worker, never on the client thread.
 *
 * <p>Updates are coalesced by comparing the produced activity, so an unchanged view sends nothing.
 * A favicon URL is cached by image content, refreshed before Uguu's three-hour expiry, and replaced
 * by the Discord-hosted default icon whenever the upload is missing, pending, expired or failed.</p>
 */
public final class PresenceEngine implements AutoCloseable {
    public interface Uploader {
        String upload(byte[] png) throws IOException;
    }

    public interface Clock {
        long millis();
    }

    /** Discord-hosted application asset name for the default Myaulex icon. */
    static final String DEFAULT_ICON = "myaulex";
    static final String ADVERTISEMENT = "https://myaulex.sullens.cloud";
    static final String STATE = "Myaulex V2";
    static final long ICON_LIFETIME_MILLIS = TimeUnit.HOURS.toMillis(3);
    static final long ICON_REFRESH_MILLIS = ICON_LIFETIME_MILLIS - TimeUnit.MINUTES.toMillis(15);
    private static final long FIRST_CONNECT_RETRY_MILLIS = TimeUnit.SECONDS.toMillis(5);
    private static final long FIRST_UPLOAD_RETRY_MILLIS = TimeUnit.SECONDS.toMillis(30);
    private static final long MAX_RETRY_MILLIS = TimeUnit.MINUTES.toMillis(10);
    private static final long IDLE_MILLIS = TimeUnit.SECONDS.toMillis(60);
    private static final int MAX_TEXT = 128;
    private static final int MAX_CACHED_ICONS = 8;

    private record Uploaded(String url, long uploadedAt) {
    }

    private final DiscordIpc.Factory factory;
    private final Uploader uploader;
    private final Clock clock;
    private final String defaultIcon;
    private final Map<String, Uploaded> icons = new LinkedHashMap<>(MAX_CACHED_ICONS, .75F, true);

    private DiscordIpc.Transport transport;
    private String published;
    private long nextConnectAt;
    private long nextUploadAt;
    private int connectFailures;
    private int uploadFailures;
    private boolean closed;

    public PresenceEngine(DiscordIpc.Factory factory, Uploader uploader, Clock clock) {
        this(factory, uploader, clock, DEFAULT_ICON);
    }

    public PresenceEngine(DiscordIpc.Factory factory, Uploader uploader, Clock clock, String defaultIcon) {
        this.factory = factory;
        this.uploader = uploader;
        this.clock = clock;
        this.defaultIcon = defaultIcon;
    }

    /**
     * Applies one snapshot.
     *
     * @return milliseconds until the same snapshot should be applied again for refresh or retry
     */
    public synchronized long apply(PresenceView view) {
        if (this.closed) return IDLE_MILLIS;
        if (view == null || !view.enabled()) return clear();

        String icon = icon(view);
        JsonObject activity = activity(view, icon);
        String payload = activity.toString();
        if (this.transport != null && payload.equals(this.published)) return nextDeadline(view);
        if (!connect()) return Math.max(1_000, this.nextConnectAt - this.clock.millis());

        try {
            this.transport.send(frame(activity).toString());
            this.published = payload;
            return nextDeadline(view);
        } catch (IOException | RuntimeException failure) {
            // A closed pipe, a timed-out write or a rejected payload all need a fresh connection.
            disconnect();
            return retryDelay();
        }
    }

    /**
     * Keeps the local Discord connection ready while no activity should be published.
     *
     * @return milliseconds until the next attempt or check
     */
    public synchronized long standby() {
        if (this.closed) return IDLE_MILLIS;
        if (this.transport == null)
            return connect() ? IDLE_MILLIS : Math.max(1_000, this.nextConnectAt - this.clock.millis());
        return this.published == null ? IDLE_MILLIS : clear();
    }

    @Override
    public synchronized void close() {
        if (this.closed) return;
        clear();
        this.closed = true;
    }

    private long clear() {
        this.published = null;
        if (this.transport == null) return IDLE_MILLIS;
        try {
            this.transport.send(frame(null).toString());
        } catch (IOException | RuntimeException ignored) {
        } finally {
            disconnect();
        }
        return IDLE_MILLIS;
    }

    private boolean connect() {
        if (this.transport != null) return true;
        long now = this.clock.millis();
        if (now < this.nextConnectAt) return false;
        try {
            this.transport = this.factory.connect();
            this.connectFailures = 0;
            this.nextConnectAt = 0;
            return true;
        } catch (IOException | RuntimeException unavailable) {
            this.connectFailures++;
            this.nextConnectAt = now + retry(this.connectFailures, FIRST_CONNECT_RETRY_MILLIS);
            return false;
        }
    }

    private void disconnect() {
        this.published = null;
        if (this.transport == null) return;
        try {
            this.transport.close();
        } catch (RuntimeException ignored) {
        } finally {
            this.transport = null;
        }
    }

    private long retryDelay() {
        this.connectFailures++;
        this.nextConnectAt = this.clock.millis() + retry(this.connectFailures, FIRST_CONNECT_RETRY_MILLIS);
        return Math.max(1_000, this.nextConnectAt - this.clock.millis());
    }

    private static long retry(int failures, long first) {
        long delay = first;
        for (int i = 1; i < failures && delay < MAX_RETRY_MILLIS; i++) delay *= 2;
        return Math.min(delay, MAX_RETRY_MILLIS);
    }

    private String icon(PresenceView view) {
        byte[] png = view.faviconPng();
        if (!iconEffective(view) || png == null || png.length == 0) return defaultIcon;

        String hash = sha256(png);
        long now = this.clock.millis();
        Uploaded cached = this.icons.get(hash);
        boolean usable = cached != null && now - cached.uploadedAt() < ICON_LIFETIME_MILLIS;
        if (usable && now - cached.uploadedAt() < ICON_REFRESH_MILLIS) return cached.url();
        if (now < this.nextUploadAt) return usable ? cached.url() : defaultIcon;

        try {
            String url = this.uploader.upload(png);
            if (!secure(url)) throw new IOException("Uguu returned a non-HTTPS image URL");
            this.icons.put(hash, new Uploaded(url, now));
            this.uploadFailures = 0;
            this.nextUploadAt = 0;
            while (this.icons.size() > MAX_CACHED_ICONS)
                this.icons.remove(this.icons.keySet().iterator().next());
            return url;
        } catch (IOException | RuntimeException failure) {
            this.uploadFailures++;
            this.nextUploadAt = now + retry(this.uploadFailures, FIRST_UPLOAD_RETRY_MILLIS);
            return usable ? cached.url() : defaultIcon;
        }
    }

    private long nextDeadline(PresenceView view) {
        byte[] png = view.faviconPng();
        if (!iconEffective(view) || png == null || png.length == 0) return IDLE_MILLIS;
        long now = this.clock.millis();
        Uploaded cached = this.icons.get(sha256(png));
        if (cached != null && now - cached.uploadedAt() < ICON_REFRESH_MILLIS)
            return Math.max(1_000, cached.uploadedAt() + ICON_REFRESH_MILLIS - now);
        if (this.nextUploadAt > now) return this.nextUploadAt - now;
        return IDLE_MILLIS;
    }

    private static boolean iconEffective(PresenceView view) {
        return view.showIcon() && view.shareServer() && view.screen() == PresenceView.Screen.SERVER;
    }

    static JsonObject activity(PresenceView view, String icon) {
        JsonObject activity = new JsonObject();
        activity.addProperty("details", details(view));
        // No "state": Rich Presence shows a single text line, never a second "Myaulex V2" one.
        JsonObject assets = new JsonObject();
        assets.addProperty("large_image", icon);
        assets.addProperty("large_text", STATE);
        activity.add("assets", assets);
        if (view.advertise()) {
            JsonObject button = new JsonObject();
            button.addProperty("label", "Myaulex");
            button.addProperty("url", ADVERTISEMENT);
            JsonArray buttons = new JsonArray();
            buttons.add(button);
            activity.add("buttons", buttons);
        }
        return activity;
    }

    static JsonObject frame(JsonObject activity) {
        JsonObject args = new JsonObject();
        args.addProperty("pid", ProcessHandle.current().pid());
        args.add("activity", activity);
        JsonObject frame = new JsonObject();
        frame.addProperty("cmd", "SET_ACTIVITY");
        frame.addProperty("nonce", UUID.randomUUID().toString());
        frame.add("args", args);
        return frame;
    }

    /** Server text never appears while sharing is off, and menu text never names a world or path. */
    static String details(PresenceView view) {
        if (view.screen() == PresenceView.Screen.SERVER && view.shareServer()) {
            String address = text(view.serverAddress(), MAX_TEXT - "Playing on ".length());
            if (!address.isEmpty()) return "Playing on " + address;
        }
        return switch (view.screen()) {
            case SERVER -> "Playing Minecraft";
            case SINGLEPLAYER -> "Singleplayer";
            case MENU -> "In the menus";
        };
    }

    private static String text(String value, int max) {
        if (value == null) return "";
        StringBuilder result = new StringBuilder(Math.min(value.length(), max));
        value.codePoints()
                .filter(codepoint -> !Character.isISOControl(codepoint))
                .limit(max)
                .forEach(result::appendCodePoint);
        return result.toString().trim();
    }

    static boolean secure(String url) {
        if (url == null || url.isBlank()) return false;
        try {
            URI uri = URI.create(url);
            return "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getHost() != null && !uri.getHost().isBlank();
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is unavailable", missing);
        }
    }
}
