package myau.presence;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

/** Phase 5: opt-in, coalescing, icon fallback/expiry and stale favicon results. */
public class PresenceEngineTest {
    private static final byte[] PNG_A = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};
    private static final byte[] PNG_B = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 4, 5, 6};

    private static final class FakeClock implements PresenceEngine.Clock {
        private long now = 1_000_000;

        @Override
        public long millis() {
            return this.now;
        }

        void advance(long millis) {
            this.now += millis;
        }
    }

    private static final class FakeTransport implements DiscordIpc.Transport {
        private final List<String> sent = new ArrayList<>();
        private boolean closed;

        @Override
        public void send(String json) {
            this.sent.add(json);
        }

        @Override
        public void close() {
            this.closed = true;
        }
    }

    private static final class FakeIpc implements DiscordIpc.Factory {
        private final List<FakeTransport> transports = new ArrayList<>();
        private int connects;
        private boolean unavailable;

        @Override
        public DiscordIpc.Transport connect() throws IOException {
            this.connects++;
            if (this.unavailable) throw new IOException("Discord is not running");
            FakeTransport transport = new FakeTransport();
            this.transports.add(transport);
            return transport;
        }

        FakeTransport last() {
            return this.transports.get(this.transports.size() - 1);
        }
    }

    private static final class FakeUploader implements PresenceEngine.Uploader {
        private final List<byte[]> uploads = new ArrayList<>();
        private String url = "https://uguu.se/myaulex.png";
        private boolean failing;

        @Override
        public String upload(byte[] png) throws IOException {
            this.uploads.add(png.clone());
            if (this.failing) throw new IOException("Uguu is offline");
            return this.url;
        }
    }

    private final FakeClock clock = new FakeClock();
    private final FakeIpc ipc = new FakeIpc();
    private final FakeUploader uploader = new FakeUploader();
    private final PresenceEngine engine = new PresenceEngine(this.ipc, this.uploader, this.clock);

    private static PresenceView view(boolean advertise, boolean share, boolean icon,
                                     PresenceView.Screen screen, String address, byte[] favicon) {
        return new PresenceView(true, advertise, share, icon, screen, address, favicon);
    }

    private static JsonElement activity(String frame) {
        JsonObject root = JsonParser.parseString(frame).getAsJsonObject();
        assertEquals("SET_ACTIVITY", root.get("cmd").getAsString());
        return root.getAsJsonObject("args").get("activity");
    }

    private static JsonObject object(String frame) {
        return activity(frame).getAsJsonObject();
    }

    @Test
    public void disabledPresenceNeverConnectsOrPublishes() {
        this.engine.apply(PresenceView.DISABLED);
        assertEquals(0, this.ipc.connects);
        assertTrue(this.ipc.transports.isEmpty());
    }

    @Test
    public void standbyConnectsAtStartupWithoutPublishingActivity() {
        assertEquals("A ready connection idles until the next check", TimeUnit.SECONDS.toMillis(60),
                this.engine.standby());
        assertEquals(1, this.ipc.connects);
        assertTrue("No activity is published before presence is enabled", this.ipc.last().sent.isEmpty());

        this.engine.standby();
        assertEquals("A ready connection is reused", 1, this.ipc.connects);
    }

    @Test
    public void standbyRetriesAnAbsentDiscordAndClearsAnEnabledActivity() {
        this.ipc.unavailable = true;
        assertEquals("An absent Discord retries after five seconds", TimeUnit.SECONDS.toMillis(5),
                this.engine.standby());
        assertEquals(1, this.ipc.connects);

        this.engine.standby();
        assertEquals("The retry window suppresses repeated connects", 1, this.ipc.connects);

        this.ipc.unavailable = false;
        this.clock.advance(TimeUnit.SECONDS.toMillis(6));
        this.engine.standby();
        assertEquals(2, this.ipc.connects);

        this.engine.apply(view(true, false, false, PresenceView.Screen.MENU, "", null));
        FakeTransport transport = this.ipc.last();
        assertEquals(1, transport.sent.size());

        this.engine.standby();
        assertTrue("Standing by clears a previously published activity", activity(transport.sent.get(1)).isJsonNull());
        assertTrue(transport.closed);
    }

    @Test
    public void enabledPresencePublishesOnceAndClearsWhenDisabled() {
        PresenceView menu = view(true, false, false, PresenceView.Screen.MENU, "", null);
        this.engine.apply(menu);
        assertEquals(1, this.ipc.connects);
        FakeTransport transport = this.ipc.last();
        assertEquals(1, transport.sent.size());
        JsonObject activity = object(transport.sent.get(0));
        assertEquals("In the menus", activity.get("details").getAsString());
        assertFalse("Rich Presence has no second text line", activity.has("state"));
        assertEquals("Myaulex V2", activity.getAsJsonObject("assets").get("large_text").getAsString());
        assertEquals("myaulex", activity.getAsJsonObject("assets").get("large_image").getAsString());
        assertEquals("https://myaulex.sullens.cloud",
                activity.getAsJsonArray("buttons").get(0).getAsJsonObject().get("url").getAsString());

        this.engine.apply(menu);
        assertEquals("An unchanged view sends nothing", 1, transport.sent.size());

        this.engine.apply(PresenceView.DISABLED);
        assertEquals(2, transport.sent.size());
        assertTrue(activity(transport.sent.get(1)).isJsonNull());
        assertTrue(transport.closed);
    }

    @Test
    public void advertisementAndServerSharingFollowTheirToggles() {
        PresenceView shared = view(false, true, false, PresenceView.Screen.SERVER, "play.example.com", null);
        this.engine.apply(shared);
        JsonObject sharedActivity = object(this.ipc.last().sent.get(0));
        assertEquals("Playing on play.example.com", sharedActivity.get("details").getAsString());
        assertNull("Advertisement is off", sharedActivity.get("buttons"));

        this.engine.apply(view(false, false, false, PresenceView.Screen.SERVER, "play.example.com", null));
        JsonObject hidden = object(this.ipc.last().sent.get(1));
        assertEquals("Server text is cleared without sharing", "Playing Minecraft", hidden.get("details").getAsString());
        assertFalse(hidden.get("details").getAsString().contains("play.example.com"));
    }

    @Test
    public void faviconUploadsOncePerContentAndRefreshesBeforeExpiry() {
        PresenceView server = view(true, true, true, PresenceView.Screen.SERVER, "play.example.com", PNG_A);
        this.engine.apply(server);
        assertEquals(1, this.uploader.uploads.size());
        assertEquals("https://uguu.se/myaulex.png",
                object(this.ipc.last().sent.get(0)).getAsJsonObject("assets").get("large_image").getAsString());

        this.clock.advance(TimeUnit.HOURS.toMillis(2) + TimeUnit.MINUTES.toMillis(44));
        this.engine.apply(server);
        assertEquals("A cached URL is reused until refresh", 1, this.uploader.uploads.size());

        this.clock.advance(TimeUnit.MINUTES.toMillis(2));
        this.engine.apply(server);
        assertEquals("The icon refreshes before Uguu's three-hour expiry", 2, this.uploader.uploads.size());
    }

    @Test
    public void failedUploadFallsBackAndRetriesWithBackoff() {
        this.uploader.failing = true;
        PresenceView server = view(true, true, true, PresenceView.Screen.SERVER, "play.example.com", PNG_A);
        this.engine.apply(server);
        assertEquals(1, this.uploader.uploads.size());
        assertEquals("myaulex",
                object(this.ipc.last().sent.get(0)).getAsJsonObject("assets").get("large_image").getAsString());

        this.clock.advance(TimeUnit.SECONDS.toMillis(10));
        this.engine.apply(server);
        assertEquals("A failed upload backs off", 1, this.uploader.uploads.size());

        this.clock.advance(TimeUnit.SECONDS.toMillis(21));
        this.engine.apply(server);
        assertEquals(2, this.uploader.uploads.size());
    }

    @Test
    public void unusableUploadUrlsFallBackAndExpiredUrlsAreDropped() {
        this.uploader.url = "http://uguu.se/insecure.png";
        PresenceView server = view(true, true, true, PresenceView.Screen.SERVER, "play.example.com", PNG_A);
        this.engine.apply(server);
        assertEquals("myaulex",
                object(this.ipc.last().sent.get(0)).getAsJsonObject("assets").get("large_image").getAsString());

        this.uploader.failing = false;
        this.uploader.url = "https://uguu.se/myaulex.png";
        this.clock.advance(TimeUnit.MINUTES.toMillis(11));
        this.engine.apply(server);
        assertEquals("https://uguu.se/myaulex.png",
                object(this.ipc.last().sent.get(1)).getAsJsonObject("assets").get("large_image").getAsString());

        this.uploader.failing = true;
        this.clock.advance(TimeUnit.HOURS.toMillis(3) + TimeUnit.MINUTES.toMillis(1));
        this.engine.apply(server);
        assertEquals("An expired URL is never published again", "myaulex",
                object(this.ipc.last().sent.get(2)).getAsJsonObject("assets").get("large_image").getAsString());
    }

    @Test
    public void disablingSharingDropsTheImageAndDoesNotUploadTheOldFavicon() {
        PresenceView server = view(true, true, true, PresenceView.Screen.SERVER, "a.example.com", PNG_A);
        this.engine.apply(server);
        assertEquals(1, this.uploader.uploads.size());

        PresenceView other = view(true, true, true, PresenceView.Screen.SERVER, "b.example.com", PNG_B);
        this.engine.apply(other);
        assertEquals(2, this.uploader.uploads.size());

        this.engine.apply(view(true, false, false, PresenceView.Screen.SERVER, "", PNG_A));
        JsonObject hidden = object(this.ipc.last().sent.get(2));
        assertEquals("myaulex", hidden.getAsJsonObject("assets").get("large_image").getAsString());

        this.engine.apply(view(true, true, true, PresenceView.Screen.SERVER, "b.example.com", PNG_B));
        assertEquals("A cached favicon for the new server is reused", 2, this.uploader.uploads.size());
        assertEquals("https://uguu.se/myaulex.png",
                object(this.ipc.last().sent.get(3)).getAsJsonObject("assets").get("large_image").getAsString());
    }

    @Test
    public void singleplayerAndMenuTextNeverDiscloseAWorldOrPath() {
        this.engine.apply(view(true, true, true, PresenceView.Screen.SINGLEPLAYER, "", PNG_A));
        assertEquals("Singleplayer", object(this.ipc.last().sent.get(0)).get("details").getAsString());
        assertEquals("myaulex",
                object(this.ipc.last().sent.get(0)).getAsJsonObject("assets").get("large_image").getAsString());

        this.engine.apply(view(true, true, true, PresenceView.Screen.SERVER, "play.example.com\u0000", null));
        String details = object(this.ipc.last().sent.get(1)).get("details").getAsString();
        assertFalse("Control characters are stripped", details.contains("\u0000"));
        assertEquals("Playing on play.example.com", details);
    }

    @Test
    public void unavailableDiscordRetriesWithBackoffAndPublishesLater() {
        this.ipc.unavailable = true;
        PresenceView menu = view(true, false, false, PresenceView.Screen.MENU, "", null);
        this.engine.apply(menu);
        this.engine.apply(menu);
        assertEquals("A short retry window suppresses repeated connects", 1, this.ipc.connects);

        this.clock.advance(TimeUnit.SECONDS.toMillis(6));
        this.engine.apply(menu);
        assertEquals(2, this.ipc.connects);

        this.ipc.unavailable = false;
        this.clock.advance(TimeUnit.SECONDS.toMillis(11));
        this.engine.apply(menu);
        assertEquals(3, this.ipc.connects);
        assertEquals(1, this.ipc.last().sent.size());
    }
}
