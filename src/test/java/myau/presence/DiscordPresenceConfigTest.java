package myau.presence;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import java.io.IOException;
import org.junit.Test;

public class DiscordPresenceConfigTest {
    @Test
    public void parsesRemoteConfiguration() throws Exception {
        DiscordPresenceConfig config = DiscordPresenceConfig.load(() -> "{\"discord\":{\"application_id\":\"123456789\",\"asset_key\":\"new-icon\"}}");
        assertEquals("123456789", config.applicationId());
        assertEquals("new-icon", config.assetKey());
    }

    @Test
    public void missingRemoteConfigurationDisablesLoad() {
        assertThrows(IOException.class, () -> DiscordPresenceConfig.load(() -> {
            throw new IOException("404");
        }, 1, millis -> { }));
    }

    @Test
    public void invalidRemoteConfigurationRejected() {
        assertThrows(IOException.class, () -> DiscordPresenceConfig.load(
                () -> "{\"discord\":{\"application_id\":\"bad\",\"asset_key\":\"myaulex\"}}",
                1, millis -> { }));
    }

    @Test
    public void developmentValuesUseSameValidation() {
        DiscordPresenceConfig config = new DiscordPresenceConfig("123456789", "myaulex");
        assertEquals("myaulex", config.assetKey());
        assertThrows(IllegalArgumentException.class, () -> new DiscordPresenceConfig("123456789", "bad key"));
    }

    @Test
    public void loadRetriesUpToThreeAttempts() throws Exception {
        int[] attempts = {0};
        DiscordPresenceConfig config = DiscordPresenceConfig.load(() -> {
            if (++attempts[0] < 3) throw new IOException("backend unavailable");
            return "{\"discord\":{\"application_id\":\"123456789\",\"asset_key\":\"myaulex\"}}";
        }, 3, millis -> { });
        assertEquals(3, attempts[0]);
        assertEquals("123456789", config.applicationId());
    }

    @Test
    public void loadGivesUpAfterThreeAttempts() {
        int[] attempts = {0};
        assertThrows(IOException.class, () -> DiscordPresenceConfig.load(() -> {
            attempts[0]++;
            throw new IOException("backend unavailable");
        }, 3, millis -> { }));
        assertEquals("Presence stays disabled after the launch budget is spent", 3, attempts[0]);
    }

    @Test
    public void loadRetriesInvalidPayloadsToo() {
        int[] attempts = {0};
        assertThrows(IOException.class, () -> DiscordPresenceConfig.load(() -> {
            attempts[0]++;
            return "{}";
        }, 3, millis -> { }));
        assertEquals(3, attempts[0]);
    }
}
