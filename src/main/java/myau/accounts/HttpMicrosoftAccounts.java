package myau.accounts;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.Flow;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.LongSupplier;

/** V1's AccountManager/Auth Me exchanges, adapted to V2 ownership and Java's TLS/HTTP client. */
public final class HttpMicrosoftAccounts implements MicrosoftAccounts {
    private static final URI DEVICE = URI.create("https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode");
    private static final URI CONSUMER_TOKEN = URI.create("https://login.microsoftonline.com/consumers/oauth2/v2.0/token");
    private static final URI LIVE_TOKEN = URI.create("https://login.live.com/oauth20_token.srf");
    private static final URI XBOX = URI.create("https://user.auth.xboxlive.com/user/authenticate");
    private static final URI XSTS = URI.create("https://xsts.auth.xboxlive.com/xsts/authorize");
    private static final String MINECRAFT = "https://api.minecraftservices.com";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
    static final int MAX_RESPONSE = 64 * 1024;
    private static final String SETUP = "Configure a Microsoft application ID with Minecraft API access to use device login.";

    record Response(int status, String body) {
        @Override public String toString() { return "MicrosoftResponse[body redacted]"; }
    }

    interface Transport extends AutoCloseable {
        CompletableFuture<Response> send(HttpRequest request);
        @Override default void close() { }
    }

    interface PollScheduler extends AutoCloseable {
        Future<?> schedule(Runnable action, long delayMillis);
        @Override void close();
    }

    private record Tokens(String access, String refresh, MicrosoftRegistration registration) {
        @Override public String toString() { return "MicrosoftTokens[redacted]"; }
    }

    private record XboxToken(String token, String hash) {
        @Override public String toString() { return "XboxToken[redacted]"; }
    }

    private final MicrosoftRegistration registration;
    private final Transport transport;
    private final PollScheduler polls;
    private final LongSupplier millis, nanos;
    private final Set<AccountOperation<?>> operations = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    public HttpMicrosoftAccounts() { this(MicrosoftRegistration.configured()); }

    public HttpMicrosoftAccounts(MicrosoftRegistration registration) {
        this(registration, new JavaTransport(), new Timer(), System::currentTimeMillis, System::nanoTime);
    }

    HttpMicrosoftAccounts(MicrosoftRegistration registration, Transport transport, PollScheduler polls,
                          LongSupplier millis, LongSupplier nanos) {
        this.registration = registration;
        this.transport = transport;
        this.polls = polls;
        this.millis = millis;
        this.nanos = nanos;
    }

    @Override public boolean available() { return !closed; }
    @Override public String unavailableReason() { return closed ? "Microsoft sign-in is closed." : SETUP; }
    @Override public MicrosoftRegistration deviceRegistration() { return registration; }

    @Override public AccountOperation<Profile> loginWithAccessToken(String token, Observer observer) {
        return start(operation -> profile(operation, observer(observer), secret(token), null, null, 0));
    }

    @Override public AccountOperation<Profile> loginWithRefreshToken(String token, MicrosoftRegistration origin, Observer observer) {
        return start(operation -> refreshTokens(operation, observer(observer), secret(token), origin)
                .thenCompose(tokens -> exchange(operation, observer(observer), tokens)));
    }

    @Override public AccountOperation<Profile> refresh(Credentials credentials, Observer observer) {
        if (credentials == null) return AccountOperation.failed("Sign in to this account again.");
        if (credentials.refreshToken() != null && !credentials.refreshToken().isBlank())
            return loginWithRefreshToken(credentials.refreshToken(), credentials.registration(), observer);
        if (credentials.accessToken() != null && !credentials.accessToken().isBlank())
            return loginWithAccessToken(credentials.accessToken(), observer);
        return AccountOperation.failed("This account has no saved credentials.\nSign in again.");
    }

    private static final int CALLBACK_PORT = 25575;

    @Override public AccountOperation<Profile> signIn(Observer observer) {
        if (registration == null) return AccountOperation.failed(SETUP);
        Observer listener = observer(observer);
        return start(operation -> {
            stage(operation, listener, Stage.WAITING);
            String state = UUID.randomUUID().toString();
            URI authUri = authorizationUri(registration, state);
            long lifetimeSeconds = 300;
            long deadline = nanos.getAsLong() + TimeUnit.SECONDS.toNanos(lifetimeSeconds);
            DeviceCode publicCode = new DeviceCode("", authUri.toString(),
                    millis.getAsLong() + lifetimeSeconds * 1000L);
            operation.runIfActive(() -> listener.deviceCode(publicCode));

            com.sun.net.httpserver.HttpServer server;
            try {
                server = com.sun.net.httpserver.HttpServer.create(
                        new java.net.InetSocketAddress(CALLBACK_PORT), 0);
            } catch (IOException failure) {
                throw new AccountException("Could not start the local sign-in server on port " + CALLBACK_PORT + ".");
            }
            java.util.concurrent.atomic.AtomicReference<String> authCode =
                    new java.util.concurrent.atomic.AtomicReference<>();
            java.util.concurrent.atomic.AtomicReference<String> errorMessage =
                    new java.util.concurrent.atomic.AtomicReference<>();
            java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
            server.createContext("/callback", exchange -> {
                try {
                    java.util.Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
                    if (!state.equals(query.get("state"))) {
                        errorMessage.set("State mismatch during Microsoft sign-in.");
                    } else if (query.containsKey("code")) {
                        authCode.set(query.get("code"));
                    } else if (query.containsKey("error")) {
                        errorMessage.set(query.get("error") + ": "
                                + query.getOrDefault("error_description", ""));
                    }
                    byte[] response = "Myaulex sign-in complete. You can close this window."
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "text/html");
                    exchange.sendResponseHeaders(200, response.length);
                    exchange.getResponseBody().write(response);
                    exchange.getResponseBody().close();
                } catch (IOException ignored) {
                } finally {
                    latch.countDown();
                }
            });
            server.start();
            operation.onCancel(() -> { server.stop(0); latch.countDown(); });

            java.util.concurrent.Future<?> timeout = polls.schedule(
                    () -> { if (authCode.get() == null && errorMessage.get() == null)
                        errorMessage.set("expired"); latch.countDown(); },
                    lifetimeSeconds * 1000L);
            operation.track(timeout);

            java.util.concurrent.CompletableFuture<Tokens> granted = new java.util.concurrent.CompletableFuture<>();
            operation.track(granted);
            Thread waiter = new Thread(() -> {
                try {
                    latch.await();
                    if (authCode.get() != null) {
                        stage(operation, listener, Stage.MICROSOFT);
                        granted.complete(acquireTokens(operation, registration, authCode.get()));
                    } else {
                        String err = errorMessage.get();
                        if ("expired".equals(err)) granted.completeExceptionally(expired());
                        else granted.completeExceptionally(new AccountException(
                                err == null || err.isBlank() ? "Microsoft sign-in was not completed." : err));
                    }
                } catch (InterruptedException interrupted) {
                    granted.completeExceptionally(new java.util.concurrent.CancellationException("Cancelled"));
                } finally {
                    server.stop(0);
                }
            }, "Myaulex-MicrosoftCallback");
            waiter.setDaemon(true);
            waiter.start();

            granted.whenComplete((value, failure) -> {
                if (failure != null) server.stop(0);
            });

            return granted.thenCompose(tokens -> {
                operation.runIfActive(() -> listener.refreshToken(tokens.refresh(), tokens.registration()));
                return exchange(operation, listener, tokens);
            });
        });
    }

    private void poll(AccountOperation<?> operation, String privateCode, long deadline, long interval,
                      CompletableFuture<Tokens> granted) {
        if (!operation.running() || granted.isDone()) return;
        long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - nanos.getAsLong());
        if (remaining <= 0) { granted.completeExceptionally(expired()); return; }
        operation.track(polls.schedule(() -> {
            if (!operation.running() || granted.isDone()) return;
            if (nanos.getAsLong() >= deadline) { granted.completeExceptionally(expired()); return; }
            CompletableFuture<Response> request = form(operation, CONSUMER_TOKEN, Map.of(
                    "client_id", registration.clientId(), "grant_type", "urn:ietf:params:oauth:grant-type:device_code",
                    "device_code", privateCode));
            granted.whenComplete((value, failure) -> { if (failure != null) request.cancel(true); });
            request.whenComplete((response, failure) -> {
                if (!operation.running() || granted.isDone()) return;
                if (nanos.getAsLong() >= deadline) { granted.completeExceptionally(expired()); return; }
                if (failure != null) {
                    if (cause(failure) instanceof HttpTimeoutException)
                        poll(operation, privateCode, deadline, Math.min(60_000, interval * 2), granted);
                    else granted.completeExceptionally(safeFailure(failure));
                    return;
                }
                JsonObject json = json(response);
                String error = optional(json, "error");
                if (response.status() == 400 && "authorization_pending".equals(error)) {
                    poll(operation, privateCode, deadline, interval, granted);
                } else if (response.status() == 400 && "slow_down".equals(error)) {
                    poll(operation, privateCode, deadline, Math.min(60_000, interval + 5000), granted);
                } else {
                    try { granted.complete(tokens(success(response, Stage.MICROSOFT), null, registration)); }
                    catch (RuntimeException invalid) { granted.completeExceptionally(safeFailure(invalid)); }
                }
            });
        }, Math.min(interval, remaining)));
    }

    private CompletableFuture<Tokens> refreshTokens(AccountOperation<?> operation, Observer observer,
                                                    String token, MicrosoftRegistration origin) {
        if (origin == null) throw new AccountException("Choose the original token registration and import this refresh token again.");
        stage(operation, observer, Stage.MICROSOFT);
        Map<String, String> values = new LinkedHashMap<>();
        values.put("client_id", origin.clientId());
        values.put("grant_type", "refresh_token");
        values.put("refresh_token", token);
        if (origin.kind() == MicrosoftRegistration.Kind.V1_BROWSER) values.put("redirect_uri", origin.redirectUri());
        else values.put("scope", origin.scope());
        URI endpoint = origin.kind() == MicrosoftRegistration.Kind.CONSUMERS ? CONSUMER_TOKEN : LIVE_TOKEN;
        return form(operation, endpoint, values).thenApply(response -> {
            Tokens tokens = tokens(success(response, Stage.MICROSOFT), token, origin);
            operation.runIfActive(() -> observer.refreshToken(tokens.refresh(), origin));
            return tokens;
        });
    }

    private CompletableFuture<Profile> exchange(AccountOperation<?> operation, Observer observer, Tokens tokens) {
        stage(operation, observer, Stage.XBOX);
        JsonObject properties = new JsonObject();
        properties.addProperty("AuthMethod", "RPS");
        properties.addProperty("SiteName", "user.auth.xboxlive.com");
        properties.addProperty("RpsTicket", tokens.registration().kind() == MicrosoftRegistration.Kind.V1_LEGACY
                ? tokens.access() : "d=" + tokens.access());
        return post(operation, XBOX, xboxBody(properties, "http://auth.xboxlive.com")).thenCompose(response -> {
            XboxToken xbox = xboxToken(success(response, Stage.XBOX));
            stage(operation, observer, Stage.XSTS);
            JsonObject props = new JsonObject();
            props.addProperty("SandboxId", "RETAIL");
            JsonArray users = new JsonArray();
            users.add(xbox.token());
            props.add("UserTokens", users);
            return post(operation, XSTS, xboxBody(props, "rp://api.minecraftservices.com/")).thenCompose(xstsResponse -> {
                XboxToken xsts = xboxToken(success(xstsResponse, Stage.XSTS));
                if (!xbox.hash().equals(xsts.hash())) throw new AccountException("Xbox returned mismatched account identities. Sign in again.");
                stage(operation, observer, Stage.MINECRAFT);
                JsonObject body = new JsonObject();
                body.addProperty("identityToken", "XBL3.0 x=" + xsts.hash() + ";" + xsts.token());
                return post(operation, URI.create(MINECRAFT + "/authentication/login_with_xbox"), body)
                        .thenCompose(mcResponse -> {
                            JsonObject json = success(mcResponse, Stage.MINECRAFT);
                            String minecraftToken = required(json, "access_token");
                            long expiry = millis.getAsLong() + seconds(json, "expires_in", 1, 172800) * 1000;
                            return profile(operation, observer, minecraftToken, tokens.refresh(), tokens.registration(), expiry);
                        });
            });
        });
    }

    private CompletableFuture<Profile> profile(AccountOperation<?> operation, Observer observer, String token,
                                               String refresh, MicrosoftRegistration origin, long expiry) {
        stage(operation, observer, Stage.PROFILE);
        return request(operation, authorized("/minecraft/profile", token).GET().build()).thenApply(response -> {
            JsonObject json = success(response, Stage.PROFILE);
            String name = required(json, "name"), id = required(json, "id");
            if (!OfflineNames.valid(name) || !id.matches("[0-9a-fA-F]{32}")) throw invalid();
            UUID uuid = UUID.fromString(id.substring(0, 8) + "-" + id.substring(8, 12) + "-"
                    + id.substring(12, 16) + "-" + id.substring(16, 20) + "-" + id.substring(20));
            return new Profile(name, uuid, token, refresh, origin, expiry);
        });
    }

    @Override public AccountOperation<Long> nameChangeAvailableAt(String accessToken) {
        return start(operation -> request(operation, authorized("/minecraft/profile/namechange", accessToken).GET().build())
                .thenApply(response -> {
                    JsonObject json = success(response, Stage.PROFILE);
                    JsonElement allowed = json.get("nameChangeAllowed");
                    if (allowed == null || !allowed.isJsonPrimitive() || !allowed.getAsJsonPrimitive().isBoolean()) throw invalid();
                    if (allowed.getAsBoolean()) return 0L;
                    String changed = optional(json, "changedAt");
                    if (changed == null) changed = required(json, "createdAt");
                    try { return Instant.parse(changed).plus(Duration.ofDays(30)).toEpochMilli(); }
                    catch (RuntimeException malformed) { throw invalid(); }
                }));
    }

    @Override public AccountOperation<Void> changeName(String accessToken, String name) {
        if (!OfflineNames.valid(name)) return AccountOperation.failed("Use 3 to 16 letters, digits or underscores.");
        return start(operation -> request(operation, authorized("/minecraft/profile/name/" + name, accessToken)
                .PUT(HttpRequest.BodyPublishers.noBody()).build()).thenApply(response -> {
                    if (response.status() == 403) throw new AccountException("This Minecraft name cannot be changed yet.");
                    if (response.status() == 400) throw new AccountException("That Minecraft name is invalid or unavailable.");
                    if (response.status() != 200 && response.status() != 204) success(response, Stage.PROFILE);
                    return null;
                }));
    }

    private <T> AccountOperation<T> start(Function<AccountOperation<T>, CompletableFuture<T>> flow) {
        AccountOperation<T> operation = new AccountOperation<>();
        synchronized (operations) {
            if (closed) return AccountOperation.failed(unavailableReason());
            if (operations.size() >= 16) return AccountOperation.failed("Too many account operations. Wait for one to finish.");
            operations.add(operation);
        }
        operation.result().whenComplete((value, failure) -> operations.remove(operation));
        try {
            CompletableFuture<T> result = flow.apply(operation);
            operation.track(result);
            result.whenComplete((value, failure) -> {
                if (failure == null) operation.succeed(value);
                else if (cause(failure) instanceof CancellationException) operation.cancel();
                else operation.fail(safeFailure(failure));
            });
        } catch (RuntimeException failure) { operation.fail(safeFailure(failure)); }
        return operation;
    }

    private CompletableFuture<Response> request(AccountOperation<?> operation, HttpRequest request) {
        CompletableFuture<Response> result = new CompletableFuture<>();
        if (!operation.runIfActive(() -> {
            CompletableFuture<Response> sent = transport.send(request);
            operation.track(sent);
            result.whenComplete((value, failure) -> { if (result.isCancelled()) sent.cancel(true); });
            sent.whenComplete((value, failure) -> {
                if (failure == null) result.complete(value); else result.completeExceptionally(failure);
            });
        })) result.cancel(true);
        operation.track(result);
        return result;
    }

    private CompletableFuture<Response> form(AccountOperation<?> operation, URI url, Map<String, String> values) {
        String body = values.entrySet().stream().map(e -> encode(e.getKey()) + "=" + encode(e.getValue()))
                .collect(java.util.stream.Collectors.joining("&"));
        return request(operation, base(url).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build());
    }

    private CompletableFuture<Response> post(AccountOperation<?> operation, URI url, JsonObject body) {
        return request(operation, base(url).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8)).build());
    }

    private static HttpRequest.Builder base(URI uri) {
        return HttpRequest.newBuilder(uri).timeout(REQUEST_TIMEOUT).header("Accept", "application/json");
    }

    private static HttpRequest.Builder authorized(String path, String token) {
        return base(URI.create(MINECRAFT + path)).header("Authorization", "Bearer " + secret(token));
    }

    private static JsonObject xboxBody(JsonObject properties, String relyingParty) {
        JsonObject body = new JsonObject();
        body.add("Properties", properties);
        body.addProperty("RelyingParty", relyingParty);
        body.addProperty("TokenType", "JWT");
        return body;
    }

    private static Tokens tokens(JsonObject json, String previous, MicrosoftRegistration registration) {
        String refresh = optional(json, "refresh_token");
        if (refresh == null) refresh = previous;
        String safeRefresh = (refresh == null || refresh.isBlank()) ? null : secret(refresh);
        return new Tokens(required(json, "access_token"), safeRefresh, registration);
    }

    private static XboxToken xboxToken(JsonObject json) {
        try {
            String hash = required(json.getAsJsonObject("DisplayClaims").getAsJsonArray("xui").get(0).getAsJsonObject(), "uhs");
            if (!hash.matches("[0-9]{1,32}")) throw invalid();
            return new XboxToken(required(json, "Token"), hash);
        } catch (RuntimeException malformed) { throw invalid(); }
    }

    private static JsonObject success(Response response, Stage stage) {
        JsonObject json = json(response);
        if (response.status() == 200) {
            if (json.has("error")) throw invalid();
            return json;
        }
        String error = optional(json, "error");
        if ("authorization_declined".equals(error) || "access_denied".equals(error))
            throw new AccountException("Microsoft sign-in was declined. Start a new login to try again.");
        if ("expired_token".equals(error)) throw expired();
        if ("invalid_grant".equals(error))
            throw new AccountException("The refresh token expired, was revoked, or belongs to a different registration. Sign in again or check its origin.");
        if ("invalid_client".equals(error) || "unauthorized_client".equals(error))
            throw new AccountException("Microsoft rejected this application registration. Check its client ID and Minecraft API approval.");
        if (stage == Stage.XBOX || stage == Stage.XSTS) {
            String code = optional(json, "XErr");
            if ("2148916233".equals(code)) throw new AccountException("Create an Xbox profile for this Microsoft account, then sign in again.");
            if ("2148916235".equals(code)) throw new AccountException("Xbox Live is unavailable in this account's region.");
            if ("2148916236".equals(code) || "2148916237".equals(code))
                throw new AccountException("Complete the account's age verification on Xbox, then sign in again.");
            if ("2148916238".equals(code)) throw new AccountException("This child account needs approval in a Microsoft family before using Xbox Live.");
        }
        if (response.status() == 401) throw new AccountException(switch (stage) {
            case MICROSOFT -> "Invalid Microsoft refresh token";
            case XBOX, XSTS -> "Invalid Xbox Live token";
            default -> "Invalid Minecraft access token";
        });
        if (response.status() == 404 && stage == Stage.PROFILE)
            throw new AccountException("No Minecraft Java Edition profile was found. Check that this account owns Java Edition.");
        if (response.status() == 403 && stage == Stage.MINECRAFT)
            throw new AccountException("Minecraft rejected this application or account. Check Java Edition access and the application's API approval.");
        if (response.status() == 429) throw new AccountException("The sign-in service is rate limiting requests. Wait and try again.");
        if (response.status() >= 500) throw new AccountException("The sign-in service is temporarily unavailable. Try again later.");
        throw new AccountException("The sign-in service rejected the request. Check the account and try again.");
    }

    private static JsonObject json(Response response) {
        if (response == null || response.body() == null || response.body().length() > MAX_RESPONSE) throw invalid();
        try {
            JsonElement value = JsonParser.parseString(response.body());
            if (value.isJsonObject()) return value.getAsJsonObject();
        } catch (RuntimeException malformed) { }
        if (response.status() != 200) return new JsonObject();
        throw invalid();
    }

    private static String required(JsonObject json, String key) { return secret(optional(json, key)); }

    private static String optional(JsonObject json, String key) {
        JsonElement value = json.get(key);
        if (value == null || value.isJsonNull()) return null;
        if (!value.isJsonPrimitive()) throw invalid();
        return value.getAsString();
    }

    private static long seconds(JsonObject json, String key, long min, long max) {
        try {
            long value = Long.parseLong(required(json, key));
            if (value >= min && value <= max) return value;
        } catch (RuntimeException malformed) { }
        throw invalid();
    }

    static String secret(String value) {
        if (value == null || value.isBlank() || value.length() > 32 * 1024
                || value.chars().anyMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c)))
            throw new AccountException("The token or sign-in response is missing or invalid.");
        return value;
    }

    private static String verificationUri(String value) {
        try {
            URI uri = URI.create(value);
            if ("https".equals(uri.getScheme()) && Set.of("microsoft.com", "www.microsoft.com").contains(uri.getHost())
                    && uri.getUserInfo() == null && uri.getPort() == -1 && uri.getRawQuery() == null && uri.getFragment() == null
                    && Set.of("/devicelogin", "/link").contains(uri.getPath())) return value;
        } catch (RuntimeException malformed) { }
        throw new AccountException("Microsoft returned an invalid verification link.");
    }

    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
    private static Observer observer(Observer value) { return value == null ? Observer.NONE : value; }
    private static void stage(AccountOperation<?> operation, Observer observer, Stage stage) {
        operation.runIfActive(() -> observer.stage(stage));
    }
    private static AccountException invalid() { return new AccountException("The sign-in service returned an invalid response. Try again."); }
    private static AccountException expired() { return new AccountException("The device code expired. Start a new Microsoft login."); }
    private static Throwable cause(Throwable failure) {
        while (failure instanceof CompletionException && failure.getCause() != null) failure = failure.getCause();
        return failure;
    }
    private static AccountException safeFailure(Throwable failure) {
        Throwable cause = cause(failure);
        if (cause instanceof AccountException account) return account;
        if (cause instanceof HttpTimeoutException) return new AccountException("The sign-in request timed out. Check your connection and try again.");
        if (cause instanceof IOException) return new AccountException("Could not reach the sign-in service. Check your connection and try again.");
        return new AccountException("The account operation failed. Try again.");
    }

    private URI authorizationUri(MicrosoftRegistration registration, String state) {
        String redirect = "http://localhost:" + CALLBACK_PORT + "/callback";
        String base;
        if (registration.kind() == MicrosoftRegistration.Kind.CONSUMERS) {
            base = "https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize";
        } else {
            base = "https://login.live.com/oauth20_authorize.srf";
        }
        StringBuilder url = new StringBuilder(base);
        url.append("?client_id=").append(encode(registration.clientId()));
        url.append("&response_type=code");
        url.append("&redirect_uri=").append(encode(redirect));
        url.append("&scope=").append(encode(registration.scope()));
        url.append("&state=").append(encode(state));
        url.append("&prompt=select_account");
        return URI.create(url.toString());
    }

    private Tokens acquireTokens(AccountOperation<?> operation, MicrosoftRegistration registration, String authCode) {
        String redirect = "http://localhost:" + CALLBACK_PORT + "/callback";
        java.util.Map<String, String> values = new java.util.LinkedHashMap<>();
        values.put("client_id", registration.clientId());
        values.put("grant_type", "authorization_code");
        values.put("code", authCode);
        values.put("redirect_uri", redirect);
        if (registration.kind() == MicrosoftRegistration.Kind.CONSUMERS) {
            values.put("scope", registration.scope());
        }
        URI endpoint = registration.kind() == MicrosoftRegistration.Kind.CONSUMERS
                ? CONSUMER_TOKEN : LIVE_TOKEN;
        String body = values.entrySet().stream()
                .map(e -> encode(e.getKey()) + "=" + encode(e.getValue()))
                .collect(java.util.stream.Collectors.joining("&"));
        HttpRequest request = base(endpoint)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body, java.nio.charset.StandardCharsets.UTF_8))
                .build();
        Response response;
        try {
            response = request(operation, request).join();
        } catch (RuntimeException failure) {
            throw safeFailure(failure);
        }
        JsonObject json = success(response, Stage.MICROSOFT);
        String refresh = optional(json, "refresh_token");
        String safeRefresh = (refresh == null || refresh.isBlank()) ? null : secret(refresh);
        return new Tokens(required(json, "access_token"), safeRefresh, registration);
    }

    private static java.util.Map<String, String> parseQuery(String raw) {
        java.util.Map<String, String> result = new java.util.HashMap<>();
        if (raw == null) return result;
        for (String pair : raw.split("&")) {
            int idx = pair.indexOf('=');
            if (idx >= 0) {
                try {
                    result.put(java.net.URLDecoder.decode(pair.substring(0, idx), java.nio.charset.StandardCharsets.UTF_8),
                            java.net.URLDecoder.decode(pair.substring(idx + 1), java.nio.charset.StandardCharsets.UTF_8));
                } catch (RuntimeException ignored) { }
            }
        }
        return result;
    }

    @Override public void close() {
        synchronized (operations) { closed = true; }
        for (AccountOperation<?> operation : List.copyOf(operations)) operation.cancel();
        polls.close();
        transport.close();
    }

    private static final class Timer implements PollScheduler {
        private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "Myaulex-MicrosoftPolling");
            thread.setDaemon(true);
            return thread;
        });
        @Override public Future<?> schedule(Runnable task, long delayMillis) {
            return executor.schedule(task, delayMillis, TimeUnit.MILLISECONDS);
        }
        @Override public void close() { executor.shutdownNow(); }
    }

    private static final class JavaTransport implements Transport {
        private HttpClient client;
        @Override public synchronized CompletableFuture<Response> send(HttpRequest request) {
            if (client == null) client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                    .followRedirects(HttpClient.Redirect.NEVER).version(HttpClient.Version.HTTP_1_1).build();
            return client.sendAsync(request, info -> new BoundedBody())
                    .thenApply(response -> new Response(response.statusCode(), new String(response.body(), StandardCharsets.UTF_8)));
        }
        @Override public synchronized void close() { if (client != null) client.shutdownNow(); }
    }

    static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private Flow.Subscription subscription;
        @Override public CompletionStage<byte[]> getBody() { return body; }
        @Override public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            subscription.request(1);
        }
        @Override public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                if (buffer.remaining() > MAX_RESPONSE - bytes.size()) {
                    subscription.cancel();
                    body.completeExceptionally(new IOException("Sign-in response exceeded its size limit"));
                    return;
                }
                byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable failure) { body.completeExceptionally(failure); }
        @Override public void onComplete() { body.complete(bytes.toByteArray()); }
    }
}
