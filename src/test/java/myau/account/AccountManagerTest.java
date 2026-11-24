package myau.account;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import myau.config.ClientSettings;
import org.junit.Test;

public class AccountManagerTest {
    private static AccountManager manager(
            TestAccountServices.FakeApi api,
            TokenStore store,
            ClientSettings settings,
            AccountManager.Background background,
            AccountManager.Browser browser) {
        return new AccountManager(
                api, store, settings, Runnable::run, background, browser, () -> { });
    }

    @Test
    public void loginApprovedStoresRefreshTokenAndPublishesSession() {
        ClientSettings settings = new ClientSettings();
        TestAccountServices.FakeApi api = new TestAccountServices.FakeApi();
        MemoryTokenStore store = new MemoryTokenStore();
        List<String> opened = TestAccountServices.openedBrowser();
        AccountManager account = manager(
                api, store, settings, AccountManager.inline(), TestAccountServices.browser(opened));

        account.start();
        assertTrue(account.isSignedOut());
        account.login();

        assertTrue(account.isSignedIn());
        assertTrue(settings.welcomeCompleted());
        assertEquals("Sullens", settings.username());
        assertEquals("user-1", settings.accountUserId());
        assertEquals("https://cdn.test/avatar.png", settings.accountAvatarUrl());
        assertEquals("access-token", account.accessToken());
        assertEquals("refresh-token", store.load());
        assertEquals(1, api.startCalls);
        assertEquals(1, api.pollCalls);
        assertEquals(List.of("https://auth.test/link"), opened);
        account.close();
    }

    @Test
    public void restoreRefreshesSavedTokenAndRotatesIt() {
        ClientSettings settings = new ClientSettings();
        settings.setWelcomeCompleted(true);
        TestAccountServices.FakeApi api = new TestAccountServices.FakeApi();
        api.session = new AuthApi.AuthSession(
                "new-access", "new-refresh", "Restored", "user-2", null);
        MemoryTokenStore store = new MemoryTokenStore();
        store.save("old-refresh");
        AccountManager account = manager(
                api, store, settings, AccountManager.inline(), url -> true);

        account.start();

        assertTrue(account.isSignedIn());
        assertEquals(1, api.refreshCalls);
        assertEquals("new-refresh", store.load());
        assertEquals("Restored", settings.username());
        assertEquals("user-2", settings.accountUserId());
        assertEquals("new-access", account.accessToken());
        account.close();
    }

    @Test
    public void invalidSavedRefreshClearsSessionAndWelcome() {
        ClientSettings settings = new ClientSettings();
        settings.setWelcomeCompleted(true);
        TestAccountServices.FakeApi api = new TestAccountServices.FakeApi();
        api.invalidRefresh = true;
        MemoryTokenStore store = new MemoryTokenStore();
        store.save("stale");
        AccountManager account = manager(
                api, store, settings, AccountManager.inline(), url -> true);

        account.start();

        assertTrue(account.isSignedOut());
        assertFalse(settings.welcomeCompleted());
        assertNull(store.load());
        assertNull(account.accessToken());
        account.close();
    }

    @Test
    public void missingTokenSignsOutWithoutCallingRefresh() {
        ClientSettings settings = new ClientSettings();
        settings.setWelcomeCompleted(true);
        TestAccountServices.FakeApi api = new TestAccountServices.FakeApi();
        MemoryTokenStore store = new MemoryTokenStore();
        AccountManager account = manager(
                api, store, settings, AccountManager.inline(), url -> true);

        account.start();

        assertTrue(account.isSignedOut());
        assertEquals(0, api.refreshCalls);
        account.close();
    }

    @Test
    public void offlineRefreshKeepsSavedSessionForLaterRetry() {
        ClientSettings settings = new ClientSettings();
        settings.setWelcomeCompleted(true);
        settings.setAccount("Cached", "user-3", null);
        TestAccountServices.FakeApi api = new TestAccountServices.FakeApi();
        api.failRefresh = true;
        MemoryTokenStore store = new MemoryTokenStore();
        store.save("saved");
        AccountManager account = manager(
                api, store, settings, AccountManager.inline(), url -> true);

        account.start();

        assertTrue(account.isOffline());
        assertEquals("MyaulexUser", account.username());
        assertEquals("saved", store.load());
        assertEquals("Cached", settings.username());
        assertEquals("user-3", settings.accountUserId());
        account.close();
    }

    @Test
    public void cancelStopsPendingPollingAndLeavesUserSignedOut() {
        ClientSettings settings = new ClientSettings();
        TestAccountServices.FakeApi api = new TestAccountServices.FakeApi();
        api.polls.add(new AuthApi.PollResult("pending", null, 1));
        MemoryTokenStore store = new MemoryTokenStore();
        TestAccountServices.QueueBackground background = new TestAccountServices.QueueBackground();
        AccountManager account = manager(
                api, store, settings, background, url -> true);

        account.start();
        account.login();
        background.runNext();
        background.runNext();
        assertTrue(account.isWaiting());
        assertEquals(1, api.pollCalls);

        account.cancelLogin();
        background.runAll();

        assertTrue(account.isSignedOut());
        assertFalse(settings.welcomeCompleted());
        assertNull(account.accessToken());
        account.close();
    }

    @Test
    public void logoutClearsLocalSessionAndCallsServer() {
        ClientSettings settings = new ClientSettings();
        TestAccountServices.FakeApi api = new TestAccountServices.FakeApi();
        MemoryTokenStore store = new MemoryTokenStore();
        AccountManager account = manager(
                api, store, settings, AccountManager.inline(), url -> true);

        account.start();
        account.login();
        account.logout();

        assertTrue(account.isSignedOut());
        assertFalse(settings.welcomeCompleted());
        assertNull(settings.accountUsername());
        assertNull(account.accessToken());
        assertNull(store.load());
        assertEquals(1, api.logoutCalls);
        account.close();
    }

    @Test
    public void browserFailureFailsLoginWithoutPolling() {
        ClientSettings settings = new ClientSettings();
        TestAccountServices.FakeApi api = new TestAccountServices.FakeApi();
        AccountManager account = manager(
                api, new MemoryTokenStore(), settings, AccountManager.inline(), url -> false);

        account.start();
        account.login();

        assertEquals(AccountManager.Status.ERROR, account.snapshot().status());
        assertEquals(0, api.pollCalls);
        assertFalse(settings.welcomeCompleted());
        account.close();
    }

    @Test
    public void restoreWithoutWelcomeClearsStoredTokenWithoutNetwork() {
        ClientSettings settings = new ClientSettings();
        TestAccountServices.FakeApi api = new TestAccountServices.FakeApi();
        MemoryTokenStore store = new MemoryTokenStore();
        store.save("saved");
        AccountManager account = manager(
                api, store, settings, AccountManager.inline(), url -> true);

        account.start();

        assertTrue(account.isSignedOut());
        assertEquals(0, api.refreshCalls);
        assertNull(store.load());
        account.close();
    }
}
