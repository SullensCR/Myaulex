package myau.account;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public final class TestAccountServices {
    private TestAccountServices() {}

    public static final class FakeApi implements AuthApi {
        public DeviceStart device =
                new DeviceStart("poll-token", "https://auth.test/link", 600, 1);
        public AuthSession session = new AuthSession(
                "access-token", "refresh-token", "Sullens", "user-1", "https://cdn.test/avatar.png");
        public final Deque<PollResult> polls = new ArrayDeque<>();
        public int startCalls;
        public int pollCalls;
        public int refreshCalls;
        public int logoutCalls;
        public boolean failStart;
        public boolean offlineHealth;
        public int healthCalls;
        public int verifyCalls;
        public AuthException verifyFailure;
        public boolean offlineVerify;
        public boolean failRefresh;
        public boolean invalidRefresh;

        @Override
        public DeviceStart startDevice(String clientLabel) throws AuthException {
            startCalls++;
            if (failStart) {
                throw new AuthException(503, "unavailable", "Auth server unavailable.");
            }
            return device;
        }

        @Override
        public PollResult poll(String pollToken) {
            pollCalls++;
            if (polls.isEmpty()) {
                return new PollResult("approved", session, 1);
            }
            return polls.removeFirst();
        }

        @Override
        public AuthSession refresh(String refreshToken) throws IOException, AuthException {
            refreshCalls++;
            if (invalidRefresh) {
                throw new AuthException(401, "invalid_grant", "Saved sign-in expired.");
            }
            if (failRefresh) {
                throw new IOException("offline");
            }
            return session;
        }

        @Override
        public void health() throws IOException {
            healthCalls++;
            if (offlineHealth) throw new IOException("offline");
        }

        @Override
        public void verify(String accessToken) throws IOException, AuthException {
            verifyCalls++;
            if (offlineVerify) throw new IOException("offline");
            if (verifyFailure != null) throw verifyFailure;
        }

        @Override
        public void logout(String accessToken) {
            logoutCalls++;
        }
    }

    public static final class QueueBackground implements AccountManager.Background {
        private final Deque<Runnable> tasks = new ArrayDeque<>();

        @Override
        public void execute(Runnable task) {
            tasks.addLast(task);
        }

        @Override
        public Cancellable schedule(Runnable task, long delayMillis) {
            tasks.addLast(task);
            return () -> tasks.remove(task);
        }

        @Override
        public void close() {
            tasks.clear();
        }

        public void runNext() {
            Runnable task = tasks.pollFirst();
            if (task != null) {
                task.run();
            }
        }

        public void runAll() {
            int guard = 0;
            while (!tasks.isEmpty() && guard++ < 100) {
                runNext();
            }
        }

        public int pending() {
            return tasks.size();
        }
    }

    public static List<String> openedBrowser() {
        return new ArrayList<>();
    }

    public static AccountManager.Browser browser(List<String> opened) {
        return url -> {
            opened.add(url);
            return true;
        };
    }
}
