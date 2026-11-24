package myau.account;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import myau.account.AuthApi.AuthSession;
import myau.account.AuthApi.DeviceStart;
import myau.account.AuthApi.PollResult;
import myau.config.ClientSettings;
import myau.config.Config;
import myau.platform.DesktopIntegration;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class AccountManager implements AutoCloseable {
    public enum Status { RESTORING, SIGNED_OUT, WAITING, SIGNED_IN, OFFLINE, GUEST, RESTRICTED, ERROR }

    public record Snapshot(Status status, String username, String message, String userId, String avatarUrl) {}

    public interface Background {
        void execute(Runnable task);

        Cancellable schedule(Runnable task, long delayMillis);

        void close();

        interface Cancellable {
            void cancel();
        }
    }

    public interface Browser {
        boolean open(String url);
    }

    private static final Logger LOG = LogManager.getLogger("Myaulex-Auth");
    private static final String CLIENT_LABEL = "Myaulex V2";

    private final AuthApi api;
    private final TokenStore tokens;
    private final ClientSettings settings;
    private final Consumer<Runnable> clientScheduler;
    private final Background background;
    private final Browser browser;
    private final Runnable persist;
    private final AtomicLong generation = new AtomicLong();
    private volatile Snapshot snapshot;
    private volatile String accessToken;
    private volatile String refreshToken;
    private boolean started;
    private boolean probePending;
    private boolean wasInWorld;
    private boolean gameplayVerified;
    private boolean restrictionNotified;
    private boolean restrictionApplied;
    private volatile boolean checkPending;
    private volatile long nextCheck;
    private static final long CHECK_INTERVAL = TimeUnit.SECONDS.toNanos(60);
    private volatile boolean closed;

    public AccountManager(
            AuthApi api,
            TokenStore tokens,
            ClientSettings settings,
            Consumer<Runnable> clientScheduler,
            Background background,
            Browser browser) {
        this(api, tokens, settings, clientScheduler, background, browser, Config::savePersistent);
    }

    public AccountManager(
            AuthApi api,
            TokenStore tokens,
            ClientSettings settings,
            Consumer<Runnable> clientScheduler,
            Background background,
            Browser browser,
            Runnable persist) {
        this.api = Objects.requireNonNull(api, "api");
        this.tokens = Objects.requireNonNull(tokens, "tokens");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.clientScheduler = Objects.requireNonNull(clientScheduler, "clientScheduler");
        this.background = Objects.requireNonNull(background, "background");
        this.browser = Objects.requireNonNull(browser, "browser");
        this.persist = Objects.requireNonNull(persist, "persist");
        this.snapshot = new Snapshot(
                Status.RESTORING,
                settings.username(),
                "Checking saved sign-in...",
                settings.accountUserId(),
                settings.accountAvatarUrl());
    }

    public static AccountManager system(ClientSettings settings, Consumer<Runnable> clientScheduler) {
        return new AccountManager(
                new HttpAuthApi(),
                TokenStores.system(),
                settings,
                clientScheduler,
                threaded(),
                DesktopIntegration::openURL);
    }

    public static Background inline() {
        return new Background() {
            @Override
            public void execute(Runnable task) {
                task.run();
            }

            @Override
            public Cancellable schedule(Runnable task, long delayMillis) {
                task.run();
                return () -> { };
            }

            @Override
            public void close() { }
        };
    }

    public static Background threaded() {
        ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "Myaulex-Auth");
            thread.setDaemon(true);
            return thread;
        });
        return new Background() {
            @Override
            public void execute(Runnable task) {
                worker.execute(task);
            }

            @Override
            public Cancellable schedule(Runnable task, long delayMillis) {
                ScheduledFuture<?> future = worker.schedule(
                        task, Math.max(0, delayMillis), TimeUnit.MILLISECONDS);
                return () -> future.cancel(false);
            }

            @Override
            public void close() {
                worker.shutdownNow();
            }
        };
    }

    public void start() {
        if (started) {
            return;
        }
        started = true;
        if (closed) {
            return;
        }
        if (settings.guestMode()) {
            settings.setWelcomeCompleted(true);
            snapshot = new Snapshot(Status.GUEST, "MyaulexUser", null, null, null);
            return;
        }
        if (!settings.welcomeCompleted()) {
            probePending = true;
            snapshot = new Snapshot(Status.SIGNED_OUT, settings.username(), null, null, null);
            background.execute(this::clearStored);
            return;
        }
        long current = generation.get();
        background.execute(() -> restore(current, true));
    }

    public Snapshot snapshot() {
        return snapshot;
    }

    public String username() {
        String name = snapshot.username();
        return name == null || name.isBlank() ? settings.username() : name;
    }

    public String accessToken() {
        return accessToken;
    }

    public boolean isSignedIn() {
        return snapshot.status() == Status.SIGNED_IN;
    }

    public boolean isSignedOut() {
        return snapshot.status() == Status.SIGNED_OUT;
    }

    public boolean isWaiting() {
        return snapshot.status() == Status.WAITING;
    }

    public boolean isRestoring() {
        return snapshot.status() == Status.RESTORING;
    }

    public void login() {
        if (closed || snapshot.status() == Status.SIGNED_IN || snapshot.status() == Status.WAITING) {
            return;
        }
        long current = generation.incrementAndGet();
        snapshot = new Snapshot(
                Status.WAITING,
                settings.username(),
                "Check your browser to finish signing in.",
                null,
                null);
        background.execute(() -> beginLogin(current));
    }

    public void cancelLogin() {
        if (snapshot.status() != Status.WAITING) {
            return;
        }
        generation.incrementAndGet();
        snapshot = new Snapshot(
                Status.SIGNED_OUT,
                settings.username(),
                null,
                settings.accountUserId(),
                settings.accountAvatarUrl());
    }

    public void logout() {
        if (closed) {
            return;
        }
        long current = generation.incrementAndGet();
        String token = accessToken;
        String refresh = refreshToken;
        probePending = false;
        accessToken = null;
        refreshToken = null;
        scheduleClient(() -> {
            if (current != generation.get()) {
                return;
            }
            settings.clearAccount();
            settings.setWelcomeCompleted(false);
            persist.run();
            snapshot = new Snapshot(Status.SIGNED_OUT, settings.username(), null, null, null);
        });
        background.execute(() -> {
            clearStored();
            if (token != null || refresh != null) {
                try {
                    api.logout(token, refresh);
                } catch (AuthException failure) {
                    LOG.debug("Sign-out request was rejected: {}", failure.getMessage());
                } catch (IOException failure) {
                    LOG.warn("Could not reach the auth server while signing out", failure);
                }
            }
        });
    }

    private void restore(long current, boolean welcome) {
        if (current != generation.get() || closed) {
            return;
        }
        if (!welcome) {
            clearStored();
            setSignedOut(current, null);
            return;
        }
        String stored;
        try {
            stored = tokens.load();
        } catch (IOException failure) {
            LOG.warn("Could not read the saved sign-in", failure);
            setSignedOut(current, null);
            return;
        }
        if (current != generation.get() || closed) {
            return;
        }
        if (stored == null || stored.isBlank()) {
            setSignedOut(current, null);
            return;
        }
        refreshToken = stored;
        try {
            AuthSession session = api.refresh(stored);
            if (current != generation.get() || closed) {
                return;
            }
            persistRefresh(session.refreshToken());
            applySession(current, session);
        } catch (AuthException failure) {
            if (failure.status() == 401 || failure.status() == 403) {
                clearStored();
                signOut(current, failure.status() == 403 ? "Your account is suspended." : "Your saved sign-in expired. Log in again.");
            } else if (failure.status() >= 500 || failure.status() == 429) {
                keepSavedSession(current);
            } else {
                setSignedOut(current, "Could not restore this sign-in. Log in again.");
            }
        } catch (IOException failure) {
            LOG.warn("Could not reach the auth server while restoring sign-in", failure);
            keepSavedSession(current);
        }
    }

    private void beginLogin(long current) {
        try {
            DeviceStart device = api.startDevice(CLIENT_LABEL);
            if (current != generation.get() || closed) {
                return;
            }
            scheduleClient(() -> {
                if (current != generation.get() || closed) {
                    return;
                }
                if (!browser.open(device.verificationUri())) {
                    failAndCancel(current, "Could not open your browser. Try again.");
                }
            });
            poll(current, device, System.nanoTime() + Math.max(1, device.expiresIn()) * 1_000_000_000L);
        } catch (AuthException failure) {
            fail(current, failure.getMessage());
        } catch (IOException failure) {
            LOG.warn("Could not start sign-in", failure);
            fail(current, "Could not reach the auth server.");
        }
    }

    private void poll(long current, DeviceStart device, long deadline) {
        if (current != generation.get() || closed) {
            return;
        }
        if (System.nanoTime() >= deadline) {
            fail(current, "Login expired. Try again.");
            return;
        }
        try {
            PollResult result = api.poll(device.pollToken());
            if (current != generation.get() || closed) {
                return;
            }
            switch (result.status()) {
                case "approved" -> {
                    if (result.session() == null) {
                        fail(current, "Login response was incomplete.");
                        return;
                    }
                    persistRefresh(result.session().refreshToken());
                    applySession(current, result.session());
                }
                case "pending" -> schedulePoll(current, device, deadline, device.interval());
                case "slow_down" -> schedulePoll(current, device, deadline, Math.max(1, result.interval()));
                case "expired", "consumed", "denied" -> fail(current, "Login expired. Try again.");
                default -> fail(current, "Unexpected login response.");
            }
        } catch (AuthException failure) {
            fail(current, failure.getMessage());
        } catch (IOException failure) {
            LOG.warn("Sign-in poll failed; retrying", failure);
            schedulePoll(current, device, deadline, device.interval());
        }
    }

    private void schedulePoll(long current, DeviceStart device, long deadline, int seconds) {
        background.schedule(
                () -> poll(current, device, deadline),
                Math.max(1, seconds) * 1000L);
    }

    private void applySession(long current, AuthSession session) {
        scheduleClient(() -> {
            if (current != generation.get() || closed) {
                return;
            }
            accessToken = session.accessToken();
            refreshToken = session.refreshToken();
            settings.setGuestMode(false);
            restrictionNotified = false;
            restrictionApplied = false;
            probePending = false;
            nextCheck = System.nanoTime() + CHECK_INTERVAL;
            settings.setAccount(session.username(), session.userId(), session.avatarUrl());
            settings.setWelcomeCompleted(true);
            persist.run();
            snapshot = new Snapshot(
                    Status.SIGNED_IN,
                    session.username(),
                    null,
                    session.userId(),
                    session.avatarUrl());
        });
    }

    private void signOut(long current, String message) {
        scheduleClient(() -> {
            if (current != generation.get() || closed) {
                return;
            }
            accessToken = null;
            refreshToken = null;
            settings.clearAccount();
            settings.setWelcomeCompleted(false);
            persist.run();
            snapshot = new Snapshot(Status.SIGNED_OUT, settings.username(), message, null, null);
        });
    }

    private void keepSavedSession(long current) {
        offline(current);
    }

    private void offline(long current) {
        scheduleClient(() -> {
            if (current != generation.get() || closed || settings.guestMode()) return;
            settings.setWelcomeCompleted(true);
            snapshot = new Snapshot(Status.OFFLINE, "MyaulexUser", "Account service is offline. This session is unverified.", null, null);
        });
    }

    public boolean isVerified() { return snapshot.status() == Status.SIGNED_IN && accessToken != null; }
    public boolean gameplaySessionVerified() { return gameplayVerified && isVerified(); }
    public boolean isGuest() { return snapshot.status() == Status.GUEST; }
    public boolean isOffline() { return snapshot.status() == Status.OFFLINE; }

    public void useGuest() {
        logout();
        long current = generation.get();
        scheduleClient(() -> {
            if (current != generation.get() || closed) return;
            settings.setGuestMode(true);
            settings.setWelcomeCompleted(true);
            persist.run();
            snapshot = new Snapshot(Status.GUEST, "MyaulexUser", null, null, null);
        });
    }

    public void openLogin() {
        if (closed) return;
        generation.incrementAndGet();
        probePending = false;
        settings.setWelcomeCompleted(false);
        persist.run();
        snapshot = new Snapshot(Status.SIGNED_OUT, "MyaulexUser", null, null, null);
    }

    /** Called on the client thread; the current world may finish before a restriction changes navigation. */
    public boolean tick(boolean inWorld, long now, Consumer<String> notify) {
        if (closed) return false;
        if (inWorld && !wasInWorld) gameplayVerified = isVerified();
        if (!inWorld || !isVerified()) gameplayVerified = false;
        wasInWorld = inWorld;
        if (snapshot.status() == Status.RESTRICTED) {
            if (!restrictionNotified) {
                restrictionNotified = true;
                if (inWorld) notify.accept(snapshot.message() + " You can finish this world; sign-in is required afterward.");
            }
            if (!inWorld && !restrictionApplied) {
                restrictionApplied = true;
                settings.clearAccount(); settings.setWelcomeCompleted(false); persist.run();
                return true;
            }
            return false;
        }
        boolean retry = snapshot.status() == Status.OFFLINE && refreshToken != null;
        if (!checkPending && now >= nextCheck && (probePending || isVerified() || retry)) {
            checkPending = true;
            nextCheck = now + CHECK_INTERVAL;
            long current = generation.get();
            background.execute(() -> {
                try { check(current); } finally { checkPending = false; }
            });
        }
        return false;
    }

    private void check(long current) {
        if (closed || current != generation.get() || settings.guestMode()) return;
        try {
            if (probePending) {
                probePending = false;
                api.health();
                return;
            }
            if (snapshot.status() == Status.OFFLINE) {
                AuthSession session = api.refresh(refreshToken);
                if (current != generation.get() || closed) return;
                persistRefresh(session.refreshToken()); applySession(current, session);
                return;
            }
            try { api.verify(accessToken); }
            catch (AuthException failure) {
                if (!"access_expired".equals(failure.code()) || refreshToken == null) throw failure;
                AuthSession session = api.refresh(refreshToken);
                if (current != generation.get() || closed) return;
                persistRefresh(session.refreshToken()); applySession(current, session);
            }
        } catch (AuthException failure) {
            if (failure.status() == 401 || failure.status() == 403) restrict(current, failure.status() == 403 ? "Your account is suspended." : "Your account session ended. Sign in again.");
            else if (failure.status() >= 500 || failure.status() == 429) offline(current);
            else LOG.warn("Account check rejected: {}", failure.code());
        } catch (IOException failure) {
            offline(current);
        }
    }

    private void restrict(long current, String message) {
        if (closed || current != generation.get()) return;
        clearStored();
        scheduleClient(() -> {
            if (closed || current != generation.get()) return;
            accessToken = null; refreshToken = null;
            snapshot = new Snapshot(Status.RESTRICTED, settings.username(), message, null, null);
        });
    }

    private void setSignedOut(long current, String message) {
        scheduleClient(() -> {
            if (current != generation.get() || closed) {
                return;
            }
            settings.clearAccount();
            persist.run();
            snapshot = new Snapshot(Status.SIGNED_OUT, settings.username(), message, null, null);
        });
    }

    private void fail(long current, String message) {
        failAndCancel(current, message);
    }

    private void failAndCancel(long current, String message) {
        long stopped = generation.incrementAndGet();
        scheduleClient(() -> {
            if (closed || generation.get() != stopped) {
                return;
            }
            snapshot = new Snapshot(
                    Status.ERROR,
                    settings.username(),
                    message == null || message.isBlank() ? "Sign-in failed. Try again." : message,
                    null,
                    null);
        });
    }

    private void persistRefresh(String token) {
        try {
            tokens.save(token);
        } catch (IOException failure) {
            LOG.warn("Could not save the refresh token", failure);
        }
    }

    private void clearStored() {
        try {
            tokens.clear();
        } catch (IOException failure) {
            LOG.warn("Could not clear the saved refresh token", failure);
        }
    }

    private void scheduleClient(Runnable task) {
        try {
            clientScheduler.accept(task);
        } catch (RuntimeException failure) {
            LOG.warn("Could not schedule an auth UI update", failure);
        }
    }

    @Override
    public void close() {
        closed = true;
        generation.incrementAndGet();
        background.close();
    }
}
