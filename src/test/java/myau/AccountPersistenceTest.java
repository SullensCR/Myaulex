package myau;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;
import myau.account.AccountManager;
import myau.account.MemoryTokenStore;
import myau.account.TestAccountServices;
import myau.config.Config;
import org.junit.After;
import org.junit.Test;

public class AccountPersistenceTest {
    @After
    public void cleanup() {
        Myau.shutdown();
    }

    @Test
    public void accountFieldsRoundTripAndUnknownFieldsRemain() throws Exception {
        Path path = Files.createTempDirectory("myau-account-roundtrip-");
        Files.writeString(path.resolve("client.json"),
                "{\"future\":7,\"client\":{\"welcome-completed\":true}}\n");
        TestAccountServices.FakeApi api = new TestAccountServices.FakeApi();
        MemoryTokenStore store = new MemoryTokenStore();
        store.save("refresh-token");

        initialize(path, api, store);

        assertEquals("Sullens", Myau.settings().username());
        assertEquals("user-1", Myau.settings().accountUserId());
        assertEquals("https://cdn.test/avatar.png", Myau.settings().accountAvatarUrl());
        JsonObject saved = Config.readObject(path.resolve("client.json"));
        assertEquals(7, saved.get("future").getAsInt());
        JsonObject client = saved.getAsJsonObject("client");
        assertEquals("Sullens", client.get("account-username").getAsString());
        assertEquals("user-1", client.get("account-user-id").getAsString());
        assertEquals("https://cdn.test/avatar.png", client.get("account-avatar-url").getAsString());

        Myau.shutdown();
        initialize(path, api, store);

        assertEquals("Sullens", Myau.settings().username());
        assertEquals("user-1", Myau.settings().accountUserId());
        assertEquals(2, api.refreshCalls);
        assertEquals(7, Config.readObject(path.resolve("client.json")).get("future").getAsInt());
    }

    @Test
    public void invalidStoredAccountFieldsAreCleared() throws Exception {
        Path path = Files.createTempDirectory("myau-account-invalid-");
        Files.writeString(path.resolve("client.json"), """
                {"client":{"welcome-completed":true,"account-username":"Stale",
                "account-user-id":"user-1","account-avatar-url":"not a url"}}
                """);
        TestAccountServices.FakeApi api = new TestAccountServices.FakeApi();
        api.session = new myau.account.AuthApi.AuthSession(
                "access", "refresh", "Fresh", "user-2", null);
        MemoryTokenStore store = new MemoryTokenStore();
        store.save("refresh-token");

        initialize(path, api, store);

        assertEquals("Fresh", Myau.settings().username());
        assertEquals("user-2", Myau.settings().accountUserId());
        assertNull(Myau.settings().accountAvatarUrl());
        assertFalse(Config.readObject(path.resolve("client.json"))
                .getAsJsonObject("client").has("account-avatar-url"));
    }

    @Test
    public void deliberateGuestPreferenceSurvivesRestartWithoutBackendCalls() throws Exception {
        Path path = Files.createTempDirectory("myau-guest-roundtrip-");
        Files.writeString(path.resolve("client.json"), "{\"client\":{\"account-guest\":true},\"future\":7}");
        TestAccountServices.FakeApi api = new TestAccountServices.FakeApi();
        MemoryTokenStore store = new MemoryTokenStore();
        initialize(path, api, store);
        org.junit.Assert.assertTrue(Myau.account().isGuest());
        Config.savePersistent(); Myau.shutdown(); initialize(path, api, store);
        org.junit.Assert.assertTrue(Myau.account().isGuest());
        org.junit.Assert.assertTrue(Myau.settings().guestMode());
        assertEquals(0, api.startCalls + api.refreshCalls + api.healthCalls + api.verifyCalls);
        assertEquals(7, Config.readObject(path.resolve("client.json")).get("future").getAsInt());
    }

    private static void initialize(Path path, TestAccountServices.FakeApi api, MemoryTokenStore store)
            throws Exception {
        Myau.initializeServices(
                path, Runnable::run, api, store, AccountManager.inline(), url -> true);
    }
}
