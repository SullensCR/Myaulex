package myau.accounts;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Session;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Owns the account list, the active Minecraft session and the Microsoft refresh queue.
 * Mutations run on the client thread; asynchronous provider results are handed back through the
 * supplied scheduler before they touch accounts or sessions.
 */
public final class AccountService implements AutoCloseable {
    private static final Logger LOGGER = LogManager.getLogger("Myaulex-Accounts");
    private static final DateTimeFormatter EXPORT_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    public enum LoginStatus { IDLE, LOGGING, READY, FAILED }

    public record LoginState(LoginStatus status, String message) {
        public static final LoginState IDLE = new LoginState(LoginStatus.IDLE, "");
    }

    public interface Background extends AutoCloseable {
        void execute(Runnable action);
        @Override void close();
    }

    public interface Sessions {
        Session current();
        void set(Session session);
    }

    private static final Sessions GAME_SESSIONS = new Sessions() {
        @Override public Session current() {
            Minecraft minecraft = Minecraft.getMinecraft();
            return minecraft == null ? null : minecraft.getSession();
        }
        @Override public void set(Session session) {
            Minecraft minecraft = Minecraft.getMinecraft();
            if (minecraft == null) throw new AccountException("The game is not running.");
            minecraft.setSession(session);
        }
    };

    public static Background inline() {
        return new Background() {
            @Override public void execute(Runnable action) { action.run(); }
            @Override public void close() { }
        };
    }

    public static Background threaded() {
        ExecutorService executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(64), action -> {
            Thread thread = new Thread(action, "Myaulex-MinecraftCredentials");
            thread.setDaemon(true);
            return thread;
        });
        return new Background() {
            @Override public void execute(Runnable action) { executor.execute(action); }
            @Override public void close() { executor.shutdown(); }
        };
    }

    private enum SessionUse { NONE, ACTIVE }
    private record Saved(boolean keyring, String message) { }
    private record Restored(UUID id, String token, boolean keyring, String message) {
        @Override public String toString() { return "RestoredMinecraftCredentials[redacted]"; }
    }
    private static final class Authentication {
        final AccountOperation<Account> result;
        final MicrosoftAccounts.Observer observer;
        final SessionUse sessionUse;
        final Session expectedSession;
        final AtomicReference<MicrosoftAccounts.Credentials> rotated = new AtomicReference<>();
        Account account;
        boolean adding;
        int attempts;
        long retryAt;
        Function<MicrosoftAccounts.Observer, AccountOperation<MicrosoftAccounts.Profile>> begin;
        MicrosoftAccounts.Observer forwarded;
        volatile boolean valid = true;
        AccountOperation<MicrosoftAccounts.Profile> request;
        Authentication(AccountOperation<Account> result, Account account, MicrosoftAccounts.Observer observer,
                       SessionUse sessionUse, Session expectedSession) {
            this.result = result;
            this.account = account;
            this.observer = observer;
            this.sessionUse = sessionUse;
            this.expectedSession = expectedSession;
        }
    }

    private final AccountStore store;
    private final MicrosoftAccounts microsoft;
    private final MinecraftTokenStore tokens;
    private final Background background;
    private final Sessions sessions;
    private final Consumer<Runnable> scheduler;
    private final List<Account> accounts;
    private final Map<UUID, LoginState> loginStates = new HashMap<>();
    private final Map<UUID, Authentication> authentication = new HashMap<>();
    private final ArrayDeque<Authentication> loginQueue = new ArrayDeque<>();
    private final Map<UUID, Session> readySessions = new HashMap<>();
    private final Set<AccountOperation<?>> operations = new HashSet<>();
    private final AccountOperation<Void> restoration = new AccountOperation<>();
    private UUID selectedId;
    private UUID activeId;
    private Session activeSession;
    private boolean restoring;
    private volatile boolean closed;
    private String storageNotice = "";

    public AccountService(Path file) {
        this(file, new UnavailableMicrosoftAccounts(), Runnable::run);
    }

    public AccountService(Path file, MicrosoftAccounts microsoft, Consumer<Runnable> scheduler) {
        this(file, microsoft, new MemoryMinecraftTokenStore(), scheduler, inline(), GAME_SESSIONS);
    }

    public AccountService(Path file, MicrosoftAccounts microsoft, MinecraftTokenStore tokens,
                          Consumer<Runnable> scheduler, Background background) {
        this(file, microsoft, tokens, scheduler, background, GAME_SESSIONS);
    }

    public AccountService(Path file, MicrosoftAccounts microsoft, MinecraftTokenStore tokens,
                          Consumer<Runnable> scheduler, Background background, Sessions sessions) {
        this.store = new AccountStore(file);
        this.microsoft = microsoft == null ? new UnavailableMicrosoftAccounts() : microsoft;
        this.scheduler = scheduler == null ? Runnable::run : scheduler;
        this.tokens = tokens == null ? new MemoryMinecraftTokenStore() : tokens;
        this.background = background == null ? inline() : background;
        this.sessions = sessions == null ? GAME_SESSIONS : sessions;
        this.accounts = store.load();
        this.accounts.sort(Comparator.comparingLong(Account::createdAt).thenComparing(Account::name));
        restoreCredentials();
    }

    public Path file() { return store.file(); }
    public MicrosoftAccounts microsoft() { return microsoft; }
    public AccountOperation<Void> restoration() { return restoration; }
    public boolean restoring() { return restoring; }
    public String storageNotice() { return storageNotice; }

    public String credentialMessage(Account account) {
        if (account.keyringBacked()) return "Refresh token saved in the OS keyring.";
        if (store.hasLegacyCredentials(account)) return "Legacy JSON credentials are retained until keyring migration succeeds.";
        return "Credentials are session-only. Sign in again after restarting without a working keyring.";
    }

    public List<Account> accounts() { return List.copyOf(accounts); }

    public List<Account> accounts(AccountType type) {
        List<Account> out = new ArrayList<>();
        for (Account account : accounts) if (account.type() == type) out.add(account);
        out.sort(Comparator.comparingLong(Account::createdAt).thenComparing(Account::name));
        return out;
    }

    public Optional<Account> selected() {
        return accounts.stream().filter(a -> a.id().equals(selectedId)).findFirst();
    }

    public Optional<Account> active() {
        return accounts.stream().filter(a -> a.id().equals(activeId)).findFirst();
    }

    public void select(Account account) {
        if (account != null) requireMember(account);
        selectedId = account == null ? null : account.id();
    }

    public void selectFirst(AccountType type) {
        List<Account> visible = accounts(type);
        if (!visible.isEmpty()) select(visible.get(0));
    }

    public Account addOffline(String name) {
        requireOpen();
        String cleaned = name == null ? "" : name.trim();
        if (!OfflineNames.valid(cleaned)) throw new AccountException("Use 3–16 letters, digits or underscores.");
        requireUnique(cleaned, null);
        Account account = Account.offline(cleaned, System.currentTimeMillis());
        accounts.add(account);
        if (!store.save(accounts)) {
            accounts.remove(account);
            throw new AccountException("Accounts could not be saved.");
        }
        select(account);
        return account;
    }

    public void delete(Account account) {
        requireOpen();
        int index = accounts.indexOf(account);
        if (index < 0) return;
        accounts.remove(index);
        if (!store.save(accounts)) {
            accounts.add(index, account);
            throw new AccountException("Accounts could not be saved.");
        }
        if (account.id().equals(selectedId)) selectedId = null;
        if (account.id().equals(activeId)) activeId = null;
        loginStates.remove(account.id());
        readySessions.remove(account.id());
        Authentication pending = authentication.remove(account.id());
        if (pending != null) { pending.valid = false; pending.result.cancel(); }
        clearToken(account.id());
    }

    public AccountOperation<Void> rename(Account account, String name) {
        requireMember(account);
        String cleaned = name == null ? "" : name.trim();
        if (!OfflineNames.valid(cleaned)) return AccountOperation.failed("Use 3 to 16 letters, digits or underscores.");
        try {
            requireUnique(cleaned, account);
        } catch (AccountException duplicate) {
            return AccountOperation.failed(duplicate.getMessage());
        }
        if (account.type() == AccountType.OFFLINE) {
            String previous = account.name();
            account.setName(cleaned);
            if (!store.save(accounts)) {
                account.setName(previous);
                return AccountOperation.failed("Accounts could not be saved.");
            }
            if (ownsSession(account)) install(account);
            return AccountOperation.completed(null);
        }
        AccountOperation<Void> result = operation();
        AccountOperation<Void> request = microsoft.changeName(account.accessToken(), cleaned);
        result.onCancel(request::cancel);
        request.result().whenComplete((ignored, failure) -> dispatch(result, () -> {
            if (!result.running()) return;
            if (!accounts.contains(account)) { result.cancel(); return; }
            if (failure != null) { result.fail(new AccountException(AccountException.message(failure))); return; }
            try { requireUnique(cleaned, account); }
            catch (AccountException duplicate) { result.fail(duplicate); return; }
            account.setName(cleaned);
            if (readySessions.containsKey(account.id())) readySessions.put(account.id(), session(account));
            if (ownsSession(account)) install(account);
            if (!store.save(accounts)) result.fail(new AccountException("Name changed on Minecraft, but local account metadata could not be saved."));
            else result.succeed(null);
        }));
        return result;
    }

    public AccountOperation<Long> nameChangeAvailableAt(Account account) {
        requireMember(account);
        if (account.type() == AccountType.OFFLINE) return AccountOperation.completed(0L);
        AccountOperation<Long> result = operation();
        AccountOperation<Long> request = microsoft.nameChangeAvailableAt(account.accessToken());
        result.onCancel(request::cancel);
        request.result().whenComplete((value, failure) -> dispatch(result, () -> {
            if (!accounts.contains(account)) result.cancel();
            else if (failure == null) result.succeed(value);
            else result.fail(new AccountException(AccountException.message(failure)));
        }));
        return result;
    }

    /** Validates saved credentials without changing the current Minecraft session. */
    public AccountOperation<Account> prepare(Account account) {
        requireMember(account);
        if (account.type() == AccountType.OFFLINE) return AccountOperation.completed(account);
        Authentication pending = authentication.get(account.id());
        if (pending != null) return pending.result;
        readySessions.remove(account.id());
        return authenticate(account, ownsSession(account) ? SessionUse.ACTIVE : SessionUse.NONE,
                MicrosoftAccounts.Observer.NONE, observer -> microsoft.refresh(account.credentials(), observer));
    }

    /** Ready sessions switch locally; an error click queues another validation. */
    public AccountOperation<Account> login(Account account) {
        requireMember(account);
        if (account.type() != AccountType.OFFLINE && loginState(account).status() != LoginStatus.READY)
            return prepare(account);
        install(account);
        account.markLogin(System.currentTimeMillis());
        selectedId = account.id();
        store.save(accounts);
        return AccountOperation.completed(account);
    }

    public AccountOperation<Account> addWithAccessToken(String token) {
        return addWithAccessToken(token, MicrosoftAccounts.Observer.NONE);
    }

    public AccountOperation<Account> addWithAccessToken(String token, MicrosoftAccounts.Observer observer) {
        String cleaned = token == null ? "" : token.trim();
        if (cleaned.isEmpty()) return AccountOperation.failed("Paste a Minecraft access token first.");
        return authenticate(null, SessionUse.NONE, observer, listener -> microsoft.loginWithAccessToken(cleaned, listener));
    }

    public AccountOperation<Account> addWithRefreshToken(String token) {
        return addWithRefreshToken(token, MicrosoftRegistration.V1_BROWSER, MicrosoftAccounts.Observer.NONE);
    }

    public AccountOperation<Account> addWithRefreshToken(String token, MicrosoftRegistration registration,
                                                        MicrosoftAccounts.Observer observer) {
        String cleaned = token == null ? "" : token.trim();
        if (cleaned.isEmpty()) return AccountOperation.failed("Paste a Microsoft refresh token first.");
        if (registration == null) return AccountOperation.failed("Select the token's original registration first.");
        return authenticate(null, SessionUse.NONE, observer,
                listener -> microsoft.loginWithRefreshToken(cleaned, registration, listener));
    }

    public AccountOperation<Account> useSavedRefreshToken(Account account, MicrosoftRegistration registration,
                                                        MicrosoftAccounts.Observer observer) {
        requireMember(account);
        if (registration == null) return AccountOperation.failed("Select the token's original registration first.");
        String token = account.refreshToken();
        return authenticate(account, ownsSession(account) ? SessionUse.ACTIVE : SessionUse.NONE, observer,
                listener -> microsoft.loginWithRefreshToken(token, registration, listener));
    }

    public AccountOperation<Account> signIn(MicrosoftAccounts.Observer observer) {
        return authenticate(null, SessionUse.NONE, observer, microsoft::signIn);
    }

    public AccountOperation<Void> refreshMicrosoft() {
        AccountOperation<Void> result = operation();
        refreshNext(result, accounts(AccountType.MICROSOFT), 0, false);
        return result;
    }

    private void refreshNext(AccountOperation<Void> result, List<Account> targets, int index, boolean failed) {
        if (!result.running()) return;
        if (index == targets.size()) {
            if (failed) result.fail(new AccountException("Some accounts could not be refreshed. Check their status."));
            else result.succeed(null);
            return;
        }
        Account account = targets.get(index);
        if (!accounts.contains(account)) { refreshNext(result, targets, index + 1, failed); return; }
        AccountOperation<Account> request = prepare(account);
        result.onCancel(request::cancel);
        request.result().whenComplete((ignored, failure) -> dispatch(result,
                () -> refreshNext(result, targets, index + 1, failed || failure != null)));
    }

    public void tick(long nowMillis) {
        if (closed || restoring) return;
        advanceLoginQueue(nowMillis);
        if (activeId != null && active().filter(this::ownsSession).isEmpty()) {
            activeId = null; activeSession = null;
        }
        for (Account account : accounts(AccountType.MICROSOFT)) {
            if (readySessions.containsKey(account.id()) && account.accessExpiresAt() > 0
                    && account.accessExpiresAt() - nowMillis <= 60_000 && !authentication.containsKey(account.id()))
                prepare(account);
        }
    }

    private AccountOperation<Account> authenticate(Account account, SessionUse use, MicrosoftAccounts.Observer observer,
                                                   Function<MicrosoftAccounts.Observer, AccountOperation<MicrosoftAccounts.Profile>> begin) {
        if (closed) return AccountOperation.failed("The account service is closed.");
        if (restoring) return AccountOperation.failed("Saved credentials are still loading. Try again in a moment.");
        if (account != null && authentication.containsKey(account.id()))
            return AccountOperation.failed("This account already has an operation in progress.");
        AccountOperation<Account> result = operation();
        MicrosoftAccounts.Observer listener = observer == null ? MicrosoftAccounts.Observer.NONE : observer;
        Authentication job = new Authentication(result, account, listener, use, sessions.current());
        if (account != null) {
            authentication.put(account.id(), job);
            loginStates.put(account.id(), new LoginState(LoginStatus.LOGGING, ""));
        }
        MicrosoftAccounts.Observer forwarded = new MicrosoftAccounts.Observer() {
            @Override public void stage(MicrosoftAccounts.Stage stage) {
                dispatch(result, () -> result.runIfActive(() -> listener.stage(stage)));
            }
            @Override public void deviceCode(MicrosoftAccounts.DeviceCode code) {
                dispatch(result, () -> result.runIfActive(() -> listener.deviceCode(code)));
            }
            @Override public void refreshToken(String token, MicrosoftRegistration registration) {
                job.rotated.set(new MicrosoftAccounts.Credentials(null, token, registration));
            }
        };
        job.begin = begin;
        job.forwarded = forwarded;
        result.result().whenComplete((value, failure) -> dispatch(null, () -> {
            loginQueue.remove(job);
            if (job.account != null && authentication.remove(job.account.id(), job)
                    && loginStates.get(job.account.id()).status() == LoginStatus.LOGGING)
                loginStates.put(job.account.id(), new LoginState(LoginStatus.FAILED, "Login cancelled"));
            advanceLoginQueue(System.currentTimeMillis());
        }));
        loginQueue.add(job);
        advanceLoginQueue(System.currentTimeMillis());
        return result;
    }

    private void advanceLoginQueue(long nowMillis) {
        if (closed) return;
        Authentication job = loginQueue.peek();
        if (job == null || !job.result.running() || job.request != null || nowMillis < job.retryAt) return;
        job.attempts++;
        try {
            job.request = job.begin.apply(job.forwarded);
            job.result.onCancel(job.request::cancel);
            job.request.result().whenComplete((profile, failure) -> dispatch(job.result,
                    () -> finishAuthentication(job, profile, failure)));
        } catch (RuntimeException failure) { finishAuthentication(job, null, failure); }
    }

    private void finishAuthentication(Authentication job, MicrosoftAccounts.Profile profile, Throwable failure) {
        if (!valid(job)) { job.result.cancel(); return; }
        MicrosoftAccounts.Credentials rotation = job.rotated.get();
        if (job.account != null && rotation != null) {
            // A completed OAuth rotation is retained even if a later exchange fails or login is cancelled.
            job.account.setTokens(job.account.accessToken(), rotation.refreshToken());
            job.account.setRegistration(rotation.registration());
        }
        if (failure == null && job.result.running()) {
            try {
                if (profile == null || profile.id() == null || !OfflineNames.valid(profile.name()))
                    throw new AccountException("The sign-in service returned an invalid Minecraft profile.");
                if (job.account == null) {
                    for (Account existing : accounts) if (existing.type() == AccountType.MICROSOFT && profile.id().equals(existing.minecraftId())) {
                        if (authentication.containsKey(existing.id())) throw new AccountException("This account already has an operation in progress.");
                        job.account = existing;
                        authentication.put(existing.id(), job);
                        break;
                    }
                    if (job.account == null) {
                        job.account = new Account(UUID.randomUUID(), AccountType.MICROSOFT, profile.name(), profile.id(),
                                System.currentTimeMillis(), null, null, 0, null, false);
                        job.adding = true;
                    }
                }
                if (job.account.minecraftId() != null && !job.account.minecraftId().equals(profile.id()))
                    throw new AccountException("The token belongs to a different Minecraft account. Import it as a separate account.");
                requireUnique(profile.name(), job.account);
            } catch (AccountException invalid) { failure = invalid; }
        }
        if (job.account == null || (profile == null && rotation == null)) {
            finishFailure(job, failure);
            return;
        }
        final Throwable outcome = failure;
        final MicrosoftAccounts.Profile successful = failure == null ? profile : null;
        final Account account = job.account;
        final String refresh = successful != null ? successful.refreshToken() : account.refreshToken();
        if (job.result.running()) job.observer.stage(MicrosoftAccounts.Stage.SAVING);
        try {
            background.execute(() -> {
                if (!job.valid || closed || (job.adding && !job.result.running())) {
                    dispatch(job.result, () -> finishFailure(job, outcome));
                    return;
                }
                Saved saved = secure(account.id(), refresh);
                dispatch(job.result, () -> commitAuthentication(job, successful, outcome, saved));
                if (job.adding && (!job.result.running() || closed || !job.valid)) clearToken(account.id());
            });
        } catch (RuntimeException rejected) {
            commitAuthentication(job, successful, outcome, new Saved(false, "The keyring worker is unavailable. Credentials are session-only."));
        }
    }

    private void commitAuthentication(Authentication job, MicrosoftAccounts.Profile profile, Throwable failure, Saved saved) {
        if (!valid(job)) { if (job.adding) clearToken(job.account.id()); job.result.cancel(); return; }
        Account account = job.account;
        if (job.adding && !job.result.running()) { clearToken(account.id()); finishFailure(job, failure); return; }
        account.setKeyringBacked(saved.keyring());
        storageNotice = saved.message();
        if (profile != null && job.result.running()) {
            account.setName(profile.name());
            account.setMinecraftId(profile.id());
            account.setTokens(profile.accessToken(), profile.refreshToken());
            account.setRegistration(profile.registration());
            account.setAccessExpiresAt(profile.expiresAt());
            if (job.adding) accounts.add(account);
            readySessions.put(account.id(), session(account));
            try {
                if (job.sessionUse == SessionUse.ACTIVE && ownsSession(account) && sessions.current() == job.expectedSession) install(account);
                if (!store.save(accounts)) {
                    if (job.adding) {
                        accounts.remove(account);
                        readySessions.remove(account.id());
                        clearToken(account.id());
                        throw new AccountException("Account metadata could not be saved. The account was not added.");
                    }
                    storageNotice = "Signed-in credentials are in memory, but account metadata could not be saved. Legacy JSON is retained.";
                }
                if (job.adding) selectedId = account.id();
                loginStates.put(account.id(), new LoginState(LoginStatus.READY, ""));
                authentication.remove(account.id(), job);
                job.adding = false;
                job.observer.stage(MicrosoftAccounts.Stage.FINISHED);
                job.result.succeed(account);
                return;
            } catch (AccountException invalid) { failure = invalid; }
        } else store.save(accounts);
        finishFailure(job, failure);
    }

    private void finishFailure(Authentication job, Throwable failure) {
        if (job.account != null && !job.adding && failure != null && job.result.running() && job.attempts < 3) {
            job.request = null;
            job.retryAt = System.currentTimeMillis() + 2_000;
            return;
        }
        if (job.account != null && authentication.remove(job.account.id(), job)) {
            if (accounts.contains(job.account)) loginStates.put(job.account.id(), failure == null || !job.result.running()
                    ? new LoginState(LoginStatus.FAILED, "Login cancelled") : new LoginState(LoginStatus.FAILED, loginFailure(job.account, failure)));
        }
        if (job.result.running()) job.result.fail(new AccountException(AccountException.message(failure)));
    }

    private boolean valid(Authentication job) {
        return !closed && job.valid && (job.account == null || job.adding || accounts.contains(job.account));
    }

    private Saved secure(UUID id, String token) {
        if (token == null || token.isBlank()) return new Saved(false, "Access-token credentials are session-only and cannot be refreshed.");
        if (!tokens.persistent()) return new Saved(false, "OS keyring unavailable. Credentials are session-only.");
        try {
            tokens.save(id, token);
            if (!token.equals(tokens.load(id))) throw new IOException("Keyring read-back failed");
            return new Saved(true, "Refresh token saved in the OS keyring.");
        } catch (IOException | RuntimeException failure) {
            return new Saved(false, "The OS keyring could not save these credentials. They remain session-only; legacy JSON is retained.");
        }
    }

    private void restoreCredentials() {
        List<Account> targets = accounts(AccountType.MICROSOFT);
        if (targets.isEmpty()) { restoration.succeed(null); return; }
        for (Account account : targets) if (!store.hasStableId(account)) {
            if (!store.save(accounts)) { restoration.succeed(null); storageNotice = "Legacy credentials could not be assigned stable keyring references. The JSON file was retained."; return; }
            break;
        }
        restoring = true;
        try {
            background.execute(() -> {
                List<Restored> restored = new ArrayList<>();
                for (Account account : targets) {
                    String token = account.refreshToken();
                    boolean keyring = false;
                    String notice = "";
                    try {
                        String saved = tokens.load(account.id());
                        if (saved != null) {
                            token = HttpMicrosoftAccounts.secret(saved);
                            keyring = tokens.persistent();
                        } else if (token != null && tokens.persistent()) {
                            Saved migrated = secure(account.id(), token);
                            keyring = migrated.keyring();
                            notice = migrated.message();
                        }
                    } catch (IOException | RuntimeException unavailable) {
                        notice = "The OS keyring could not be read. Legacy JSON credentials were retained.";
                    }
                    restored.add(new Restored(account.id(), token, keyring, notice));
                }
                dispatch(restoration, () -> {
                    if (closed) return;
                    boolean migrated = false;
                    for (Restored restoredAccount : restored) for (Account account : accounts) if (account.id().equals(restoredAccount.id())) {
                        account.setTokens(account.accessToken(), restoredAccount.token());
                        account.setKeyringBacked(restoredAccount.keyring());
                        migrated |= restoredAccount.keyring();
                        if (!restoredAccount.message().isEmpty()) storageNotice = restoredAccount.message();
                    }
                    if (migrated && !store.save(accounts)) storageNotice = "Keyring credentials were verified, but metadata could not be saved. Legacy JSON was retained.";
                    restoring = false;
                    restoration.succeed(null);
                    for (Account account : targets) if (accounts.contains(account)) prepare(account);
                });
            });
        } catch (RuntimeException rejected) {
            restoring = false;
            storageNotice = "Saved credentials could not be loaded. Legacy JSON was retained.";
            restoration.fail(new AccountException(storageNotice));
        }
    }

    private void clearToken(UUID id) {
        try {
            background.execute(() -> {
                try { tokens.delete(id); }
                catch (IOException | RuntimeException failure) {
                    dispatch(null, () -> { if (!closed) storageNotice = "The account was removed, but its saved keyring credentials could not be cleared."; });
                }
            });
        } catch (RuntimeException unavailable) {
            if (!closed) storageNotice = "The account was removed, but its saved keyring credentials could not be cleared.";
        }
    }

    public LoginState loginState(Account account) {
        return loginStates.getOrDefault(account.id(), LoginState.IDLE);
    }

    public void setSkin(Account account, String skin) {
        requireMember(account);
        String previous = account.skin();
        account.setSkin(skin);
        if (!store.save(accounts)) {
            account.setSkin(previous);
            throw new AccountException("Accounts could not be saved.");
        }
    }

    /** Writes an explicit credential export and returns its path. */
    public Path export() {
        requireOpen();
        if (restoring) throw new AccountException("Saved credentials are still loading. Wait before exporting.");
        JsonObject root = new JsonObject();
        root.addProperty("exportedAt", LocalDateTime.now().toString());
        root.addProperty("warning", "Contains credentials for your Minecraft accounts.");
        JsonArray array = new JsonArray();
        for (Account account : accounts) {
            JsonObject entry = new JsonObject();
            entry.addProperty("type", account.type().name());
            entry.addProperty("name", account.name());
            entry.addProperty("uuid", account.minecraftId() == null ? null : account.minecraftId().toString());
            entry.addProperty("accessToken", account.accessToken());
            entry.addProperty("refreshToken", account.refreshToken());
            if (account.registration() != null) {
                JsonObject registration = new JsonObject();
                AccountStore.writeRegistration(registration, account.registration());
                entry.add("registration", registration);
            }
            entry.addProperty("lastLogin", account.lastLogin());
            entry.addProperty("createdAt", account.createdAt());
            array.add(entry);
        }
        root.add("accounts", array);
        Path directory = store.file().getParent();
        Path output = (directory == null ? Path.of(".") : directory)
                .resolve("accounts-export-" + EXPORT_STAMP.format(LocalDateTime.now()) + "-" + UUID.randomUUID().toString().substring(0, 8) + ".json");
        try {
            if (directory != null) Files.createDirectories(directory);
            if (Files.getFileStore(directory).supportsFileAttributeView("posix"))
                Files.createFile(output, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")));
            else Files.createFile(output);
            Files.writeString(output, new GsonBuilder().setPrettyPrinting().create().toJson(root), StandardCharsets.UTF_8);
            return output;
        } catch (IOException failure) {
            LOGGER.error("Account export failed");
            throw new AccountException("The export file could not be written.");
        }
    }

    /** Human label used by the card's second line. */
    public static String lastLoginLabel(Account account, long nowMillis) {
        if (account.lastLogin() <= 0) return "Long ago";
        long days = Duration.ofMillis(Math.max(0, nowMillis - account.lastLogin())).toDays();
        if (days <= 0) return "Today";
        if (days == 1) return "Yesterday";
        if (days <= 60) return days + "d";
        return "Long ago";
    }

    private void requireUnique(String name, Account except) {
        for (Account account : accounts) {
            if (account == except) continue;
            if (account.name().equalsIgnoreCase(name))
                throw new AccountException("An account named " + name + " already exists.");
        }
    }

    private static Session session(Account account) {
        if (account.minecraftId() == null) throw new AccountException("This account has no Minecraft profile.");
        String token = account.type() == AccountType.OFFLINE ? "0" : account.accessToken();
        if (token == null || token.isBlank()) throw new AccountException("This account has no session token.");
        return new Session(account.name(), account.minecraftId().toString(), token,
                account.type() == AccountType.OFFLINE ? "legacy" : "mojang");
    }

    private void install(Account account) {
        Session session = account.type() == AccountType.OFFLINE ? session(account) : readySessions.get(account.id());
        if (session == null) throw new AccountException("This account has no ready session.");
        sessions.set(session);
        activeSession = session;
        activeId = account.id();
    }

    private static String loginFailure(Account account, Throwable failure) {
        String message = AccountException.message(failure);
        String lower = message.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("timed out") || lower.contains("timeout")) return "Timeout while logging in";
        if (lower.startsWith("invalid ") && lower.endsWith("token")) return message;
        if (lower.contains("token") && (lower.contains("invalid") || lower.contains("expired") || lower.contains("revoked")))
            return account.refreshToken() == null ? "Invalid Minecraft access token" : "Invalid Microsoft refresh token";
        return message;
    }

    private boolean ownsSession(Account account) {
        return account.id().equals(activeId) && activeSession != null && sessions.current() == activeSession;
    }

    private <T> AccountOperation<T> operation() {
        AccountOperation<T> operation = new AccountOperation<>();
        if (closed) { operation.fail(new AccountException("The account service is closed.")); return operation; }
        operations.add(operation);
        operation.result().whenComplete((value, failure) -> dispatch(null, () -> operations.remove(operation)));
        return operation;
    }

    private void dispatch(AccountOperation<?> operation, Runnable runnable) {
        try {
            scheduler.accept(() -> {
                try { runnable.run(); }
                catch (RuntimeException failure) {
                    if (operation != null) operation.fail(new AccountException(AccountException.message(failure)));
                }
            });
        } catch (RuntimeException failure) {
            if (operation != null) operation.fail(new AccountException("The account update could not be scheduled."));
        }
    }

    private void requireOpen() { if (closed) throw new AccountException("The account service is closed."); }
    private void requireMember(Account account) {
        requireOpen();
        if (account == null || !accounts.contains(account)) throw new AccountException("This account is no longer in the account list.");
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        for (Authentication job : authentication.values()) job.valid = false;
        for (AccountOperation<?> operation : List.copyOf(operations)) operation.cancel();
        restoration.cancel();
        authentication.clear();
        loginQueue.clear();
        readySessions.clear();
        microsoft.close();
        background.close();
    }
}
