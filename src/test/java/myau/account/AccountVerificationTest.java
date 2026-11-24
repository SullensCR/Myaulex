package myau.account;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import myau.config.ClientSettings;
import org.junit.Test;

public class AccountVerificationTest {
    private AccountManager manager(TestAccountServices.FakeApi api, MemoryTokenStore store, ClientSettings settings) {
        return new AccountManager(api, store, settings, Runnable::run, AccountManager.inline(), url -> true, () -> {});
    }
    private long later() { return System.nanoTime() + TimeUnit.SECONDS.toNanos(61); }

    @Test public void outageAtFirstLaunchAllowsTemporaryOfflineUse() {
        var api = new TestAccountServices.FakeApi(); api.offlineHealth = true;
        var settings = new ClientSettings(); var account = manager(api, new MemoryTokenStore(), settings);
        account.start(); account.tick(false, later(), message -> {});
        assertTrue(account.isOffline()); assertFalse(account.isVerified());
        assertEquals("MyaulexUser", account.username()); assertTrue(settings.welcomeCompleted());
        assertFalse(settings.guestMode()); account.close();
    }
    @Test public void permanentGuestSkipsAllBackendWorkUntilManualLogin() {
        var api = new TestAccountServices.FakeApi(); var store = new MemoryTokenStore(); var settings = new ClientSettings();
        var account = manager(api, store, settings); account.start(); account.login(); account.useGuest();
        assertTrue(account.isGuest()); assertTrue(settings.guestMode()); assertNull(store.load());
        int calls = api.healthCalls + api.refreshCalls + api.verifyCalls;
        account.close();
        account = manager(api, store, settings); account.start(); account.tick(false, later(), message -> {});
        assertTrue(account.isGuest()); assertEquals(calls, api.healthCalls + api.refreshCalls + api.verifyCalls);
        account.openLogin(); assertTrue(account.isSignedOut()); assertFalse(settings.welcomeCompleted());
        account.login(); assertTrue(account.isSignedIn()); assertFalse(settings.guestMode()); account.close();
    }
    @Test public void savedAccountRecoversButOfflineGameplayStaysUnverified() {
        var api = new TestAccountServices.FakeApi(); var store = new MemoryTokenStore(); var settings = new ClientSettings();
        settings.setWelcomeCompleted(true); store.save("saved"); api.failRefresh = true;
        var account = manager(api, store, settings); account.start();
        assertTrue(account.isOffline()); assertEquals("saved", store.load());
        account.tick(true, later(), message -> {}); assertFalse(account.gameplaySessionVerified());
        api.failRefresh = false; account.tick(true, later() + TimeUnit.SECONDS.toNanos(61), message -> {});
        assertTrue(account.isSignedIn()); assertFalse(account.gameplaySessionVerified());
        account.tick(false, later(), message -> {}); account.tick(true, later(), message -> {});
        assertTrue(account.gameplaySessionVerified()); account.close();
    }
    @Test public void restrictionNotifiesOnceAndWaitsForWorldExit() {
        var api = new TestAccountServices.FakeApi(); var store = new MemoryTokenStore(); var settings = new ClientSettings();
        var account = manager(api, store, settings); account.start(); account.login();
        api.verifyFailure = new AuthException(403, "account_suspended", "Suspended");
        List<String> notices = new ArrayList<>();
        assertFalse(account.tick(true, later(), notices::add));
        assertEquals(AccountManager.Status.RESTRICTED, account.snapshot().status());
        assertTrue(settings.welcomeCompleted()); assertNull(store.load()); assertFalse(account.isVerified());
        assertFalse(account.tick(true, later(), notices::add));
        assertFalse(account.tick(true, later(), notices::add)); assertEquals(1, notices.size());
        assertTrue(account.tick(false, later(), notices::add)); assertFalse(settings.welcomeCompleted());
        assertFalse(account.tick(false, later(), notices::add)); account.close();
    }
    @Test public void revokedSessionIsNotSilentlyRefreshed() {
        var api = new TestAccountServices.FakeApi(); var settings = new ClientSettings();
        var account = manager(api, new MemoryTokenStore(), settings); account.start(); account.login();
        api.verifyFailure = new AuthException(401, "session_revoked", "Session ended");
        account.tick(false, later(), message -> {});
        assertEquals(AccountManager.Status.RESTRICTED, account.snapshot().status());
        assertEquals(0, api.refreshCalls); account.close();
    }
    @Test public void expiredAccessRefreshesOnTheBackgroundPath() {
        var api = new TestAccountServices.FakeApi(); var settings = new ClientSettings(); var store = new MemoryTokenStore();
        var account = manager(api, store, settings); account.start(); account.login();
        api.verifyFailure = new AuthException(401, "access_expired", "Expired");
        api.session = new AuthApi.AuthSession("rotated-access", "rotated-refresh", "Sullens", "user-1", null);
        account.tick(false, later(), message -> {});
        assertTrue(account.isSignedIn()); assertEquals(1, api.refreshCalls);
        assertEquals("rotated-access", account.accessToken()); assertEquals("rotated-refresh", store.load()); account.close();
    }
    @Test public void liveOutagePreservesRefreshAndRetriesWithoutSigningOut() {
        var api = new TestAccountServices.FakeApi(); var settings = new ClientSettings(); var store = new MemoryTokenStore();
        var account = manager(api, store, settings); account.start(); account.login();
        api.offlineVerify = true; account.tick(true, later(), message -> {});
        assertTrue(account.isOffline()); assertNotNull(store.load()); assertTrue(settings.welcomeCompleted());
        api.offlineVerify = false; account.tick(true, later() + TimeUnit.SECONDS.toNanos(61), message -> {});
        assertTrue(account.isVerified()); assertFalse(account.gameplaySessionVerified()); account.close();
    }
}
