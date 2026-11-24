package myau.accounts;

import static org.junit.Assert.*;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.util.UUID;
import org.junit.Test;

public class MinecraftCredentialPersistenceTest {
    private static final class Keyring implements MinecraftTokenStore {
        private final MemoryMinecraftTokenStore entries = new MemoryMinecraftTokenStore();
        boolean readable = true;
        public String load(UUID account) { return readable ? entries.load(account) : null; }
        public void save(UUID account, String token) { entries.save(account, token); }
        public void delete(UUID account) { entries.delete(account); }
        public boolean persistent() { return true; }
    }

    @Test public void oauthRefreshTokenSurvivesRestartAndRotationWithoutJsonSecrets() throws Exception {
        var file = Files.createTempDirectory("minecraft-credentials-").resolve("accounts.json");
        var keyring = new Keyring();
        var provider = new AccountQueueTest.Provider();
        UUID id;
        try (var service = new AccountService(file, provider, keyring, Runnable::run,
                AccountService.inline(), new AccountQueueTest.Sessions())) {
            var login = service.signIn(null);
            provider.succeed("Alpha", AccountQueueTest.ALPHA, System.currentTimeMillis() + 600_000);
            var account = login.result().join();
            id = account.id();
            assertTrue(account.keyringBacked());
            assertEquals("refresh-Alpha", keyring.load(id));
            var json = Files.readString(file);
            assertFalse(json.contains("refresh-Alpha"));
            assertFalse(json.contains("access-Alpha"));
            var entry = JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("accounts").get(0).getAsJsonObject();
            assertEquals("keyring", entry.get("credentialStorage").getAsString());
        }
        provider = new AccountQueueTest.Provider();
        try (var service = new AccountService(file, provider, keyring, Runnable::run,
                AccountService.inline(), new AccountQueueTest.Sessions())) {
            assertEquals(id, service.accounts().getFirst().id());
            assertEquals("refresh-Alpha", provider.credentials.getFirst().refreshToken());
            assertEquals(MicrosoftRegistration.V1_BROWSER, provider.credentials.getFirst().registration());
            provider.requests.getLast().succeed(new MicrosoftAccounts.Profile("Alpha", AccountQueueTest.ALPHA,
                    "next-access", "next-refresh", provider.deviceRegistration()));
            assertEquals("next-refresh", keyring.load(id));
            assertFalse(Files.readString(file).contains("next-refresh"));
        }
    }

    @Test public void failedKeyringReadBackDoesNotClaimCredentialsWereSaved() throws Exception {
        var file = Files.createTempDirectory("minecraft-credentials-failure-").resolve("accounts.json");
        var keyring = new Keyring();
        keyring.readable = false;
        var provider = new AccountQueueTest.Provider();
        try (var service = new AccountService(file, provider, keyring, Runnable::run,
                AccountService.inline(), new AccountQueueTest.Sessions())) {
            var login = service.signIn(null);
            provider.succeed("Alpha", AccountQueueTest.ALPHA, System.currentTimeMillis() + 600_000);
            assertFalse(login.result().join().keyringBacked());
            assertTrue(service.storageNotice().contains("session-only"));
            assertFalse(Files.readString(file).contains("refresh-Alpha"));
        }
    }
}
