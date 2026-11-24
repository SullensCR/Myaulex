package myau.accounts;

import static org.junit.Assert.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.util.Session;
import org.junit.Test;

public class AccountQueueTest {
    static final UUID ALPHA = UUID.fromString("11111111-1111-1111-1111-111111111111");
    static final UUID BETA = UUID.fromString("22222222-2222-2222-2222-222222222222");
    static final class Sessions implements AccountService.Sessions {
        Session current = new Session("Original", ALPHA.toString(), "original", "mojang");
        public Session current() { return current; }
        public void set(Session value) { current = value; }
    }
    static final class Provider implements MicrosoftAccounts {
        final List<AccountOperation<Profile>> requests = new ArrayList<>();
        final List<Credentials> credentials = new ArrayList<>();
        final List<Observer> observers = new ArrayList<>();
        public boolean available() { return true; }
        public String unavailableReason() { return ""; }
        public MicrosoftRegistration deviceRegistration() { return MicrosoftRegistration.V1_BROWSER; }
        public AccountOperation<Profile> refresh(Credentials value, Observer observer) {
            assertTrue(requests.isEmpty() || !requests.getLast().running());
            credentials.add(value); observers.add(observer);
            var request = new AccountOperation<Profile>(); requests.add(request); return request;
        }
        public AccountOperation<Profile> loginWithAccessToken(String token, Observer observer) { return refresh(new Credentials(token,null,null),observer); }
        public AccountOperation<Profile> loginWithRefreshToken(String token, MicrosoftRegistration registration, Observer observer) { return refresh(new Credentials(null,token,registration),observer); }
        public AccountOperation<Profile> signIn(Observer observer) { return refresh(new Credentials(null,null,null),observer); }
        public AccountOperation<Long> nameChangeAvailableAt(String token) { return AccountOperation.completed(0L); }
        public AccountOperation<Void> changeName(String token,String name) { return AccountOperation.completed(null); }
        public void close() { }
        void fail(String reason) { requests.getLast().fail(new AccountException(reason)); }
        void succeed(String name,UUID id,long expiry) { requests.getLast().succeed(new Profile(name,id,"access-"+name,"refresh-"+name,deviceRegistration(),expiry)); }
    }
    static AccountService service(Provider provider, Sessions sessions) throws Exception {
        Path file=Files.createTempDirectory("account-queue-test").resolve("accounts.json");
        Files.writeString(file,"""
            {"version":2,"accounts":[
              {"id":"11111111-1111-1111-1111-111111111111","minecraftId":"11111111-1111-1111-1111-111111111111","type":"MICROSOFT","name":"Alpha","createdAt":1,"accessToken":"access","refreshToken":"first"},
              {"id":"22222222-2222-2222-2222-222222222222","minecraftId":"22222222-2222-2222-2222-222222222222","type":"MICROSOFT","name":"Beta","createdAt":2,"accessToken":"access","refreshToken":"second"}]}
            """);
        return new AccountService(file,provider,new MemoryMinecraftTokenStore(),Runnable::run,AccountService.inline(),sessions);
    }
    @Test public void serialRetriesThenReadySessionSwitchDoesNotAuthenticateAgain() throws Exception {
        Provider provider=new Provider();Sessions sessions=new Sessions();Session original=sessions.current;
        try(var service=service(provider,sessions)) {
            Account alpha=service.accounts().get(0),beta=service.accounts().get(1);
            assertEquals(1,provider.requests.size());
            assertEquals(AccountService.LoginStatus.LOGGING,service.loginState(beta).status());
            provider.observers.getFirst().refreshToken("rotated",provider.deviceRegistration());
            provider.fail("Invalid refresh token");
            long now=System.currentTimeMillis();service.tick(now+1000);assertEquals(1,provider.requests.size());
            service.tick(now+2100);assertEquals(2,provider.requests.size());assertEquals("rotated",provider.credentials.getLast().refreshToken());
            provider.fail("Timeout while logging in");service.tick(System.currentTimeMillis()+2100);assertEquals(3,provider.requests.size());
            provider.succeed("Alpha",ALPHA,System.currentTimeMillis()+600_000);
            assertEquals(4,provider.requests.size());assertSame(original,sessions.current);
            assertEquals(AccountService.LoginStatus.READY,service.loginState(alpha).status());
            assertTrue(service.login(alpha).result().isDone());assertEquals("Alpha",sessions.current.getUsername());
            assertEquals(4,provider.requests.size());
            provider.fail("The refresh token expired");service.tick(System.currentTimeMillis()+2100);
            provider.fail("The refresh token expired");service.tick(System.currentTimeMillis()+2100);
            provider.fail("The refresh token expired");
            assertEquals(AccountService.LoginStatus.FAILED,service.loginState(beta).status());
            assertEquals("Invalid Microsoft refresh token",service.loginState(beta).message());
            assertEquals(6,provider.requests.size());service.tick(System.currentTimeMillis()+30_000);assertEquals(6,provider.requests.size());
            service.login(beta);assertEquals(7,provider.requests.size());assertEquals("Alpha",sessions.current.getUsername());
        }
    }
    @Test public void deletionAndShutdownCancelPendingWorkWithoutRevivingIt() throws Exception {
        Provider provider=new Provider();Sessions sessions=new Sessions();var service=service(provider,sessions);
        var first=provider.requests.getFirst();service.delete(service.accounts().getFirst());
        assertTrue(first.result().isCancelled());assertEquals(2,provider.requests.size());
        service.close();assertTrue(provider.requests.getLast().result().isCancelled());
        service.tick(Long.MAX_VALUE);assertEquals(2,provider.requests.size());
    }
    @Test public void expiryQueuesRefreshAndOfflineSessionNeedsNoAuthentication() throws Exception {
        Provider provider=new Provider();Sessions sessions=new Sessions();
        try(var service=service(provider,sessions)) {
            long now=System.currentTimeMillis();provider.succeed("Alpha",ALPHA,now+120_000);provider.succeed("Beta",BETA,now+600_000);
            service.tick(now+61_000);assertEquals(3,provider.requests.size());
            assertEquals(AccountService.LoginStatus.LOGGING,service.loginState(service.accounts().getFirst()).status());
            var offline=service.addOffline("LocalPlayer");service.login(offline);
            assertEquals("LocalPlayer",sessions.current.getUsername());assertEquals(3,provider.requests.size());
            provider.succeed("Alpha",ALPHA,now+600_000);assertEquals("LocalPlayer",sessions.current.getUsername());
        }
    }
}
