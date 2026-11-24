package myau.account;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public final class HttpAuthApi implements AuthApi {
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);

    private final String baseUrl;
    private HttpClient client;

    public HttpAuthApi() {
        this(AuthConfig.baseUrl());
    }

    public HttpAuthApi(String baseUrl) {
        this.baseUrl = normalize(baseUrl);
    }

    @Override
    public DeviceStart startDevice(String clientLabel) throws IOException, AuthException {
        JsonObject body = new JsonObject();
        body.addProperty("client_label", clientLabel);
        JsonObject json = post("/v1/auth/device", body);
        return new DeviceStart(
                requiredString(json, "poll_token"),
                requiredString(json, "verification_uri"),
                integer(json, "expires_in", 600),
                integer(json, "interval", 2));
    }

    @Override
    public PollResult poll(String pollToken) throws IOException, AuthException {
        JsonObject body = new JsonObject();
        body.addProperty("poll_token", pollToken);
        JsonObject json = post("/v1/auth/device/token", body);
        String status = requiredString(json, "status");
        if (!"approved".equals(status)) {
            return new PollResult(status, null, integer(json, "interval", 2));
        }
        return new PollResult(status, session(json), integer(json, "interval", 2));
    }

    @Override
    public AuthSession refresh(String refreshToken) throws IOException, AuthException {
        JsonObject body = new JsonObject();
        body.addProperty("refresh_token", refreshToken);
        return session(post("/v1/auth/refresh", body));
    }

    @Override
    public void health() throws IOException, AuthException {
        JsonObject result = get("/health", null);
        if (!result.has("configured") || !result.get("configured").isJsonPrimitive()
                || !result.getAsJsonPrimitive("configured").isBoolean() || !result.get("configured").getAsBoolean())
            throw new AuthException(503, "not_configured", "Account service is unavailable.");
    }

    @Override
    public void verify(String accessToken) throws IOException, AuthException {
        JsonObject user = get("/v1/me", accessToken);
        requiredString(user, "id");
    }

    private JsonObject get(String path, String token) throws IOException, AuthException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(REQUEST_TIMEOUT).header("accept", "application/json").GET();
        if (token != null) builder.header("authorization", "Bearer " + token);
        HttpResponse<String> response = send(builder.build());
        if (response.statusCode() < 200 || response.statusCode() >= 300) throw error(response);
        return object(response.body());
    }

    @Override
    public void logout(String accessToken, String refreshToken) throws IOException, AuthException {
        if (refreshToken == null) { if (accessToken != null) logout(accessToken); return; }
        JsonObject body = new JsonObject(); body.addProperty("refresh_token", refreshToken);
        HttpResponse<String> response = send(HttpRequest.newBuilder(URI.create(baseUrl + "/v1/auth/logout"))
                .timeout(REQUEST_TIMEOUT).header("content-type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build());
        if (response.statusCode() != 204 && response.statusCode() != 200) throw error(response);
    }

    @Override
    public void logout(String accessToken) throws IOException, AuthException {
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(baseUrl + "/v1/auth/logout"))
                    .timeout(REQUEST_TIMEOUT)
                    .header("accept", "application/json")
                    .header("authorization", "Bearer " + accessToken)
                    .POST(HttpRequest.BodyPublishers.noBody())
                    .build();
        } catch (IllegalArgumentException failure) {
            throw new IOException("Invalid auth base URL", failure);
        }
        HttpResponse<String> response = send(request);
        if (response.statusCode() != 204 && response.statusCode() != 200) {
            throw error(response);
        }
    }

    private JsonObject post(String path, JsonObject body) throws IOException, AuthException {
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(REQUEST_TIMEOUT)
                    .header("accept", "application/json")
                    .header("content-type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();
        } catch (IllegalArgumentException failure) {
            throw new IOException("Invalid auth base URL", failure);
        }
        HttpResponse<String> response = send(request);
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw error(response);
        }
        return object(response.body());
    }

    private HttpResponse<String> send(HttpRequest request) throws IOException {
        try {
            return client().send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IOException("Auth request was interrupted", failure);
        }
    }

    private HttpClient client() {
        if (client == null) {
            client = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
        }
        return client;
    }

    private static AuthSession session(JsonObject json) throws IOException {
        JsonObject user = json.has("user") && json.get("user").isJsonObject()
                ? json.getAsJsonObject("user")
                : null;
        if (user == null) {
            throw new IOException("Auth response was missing the user");
        }
        return new AuthSession(
                requiredString(json, "access_token"),
                requiredString(json, "refresh_token"),
                requiredString(user, "username"),
                requiredString(user, "id"),
                optionalString(user, "avatar_url"));
    }

    private static AuthException error(HttpResponse<String> response) {
        String code = "http_" + response.statusCode();
        String message = "Authentication request failed.";
        try {
            JsonObject root = object(response.body());
            if (root.has("error") && root.get("error").isJsonObject()) {
                JsonObject error = root.getAsJsonObject("error");
                String reportedCode = optionalString(error, "code");
                if (reportedCode != null && !reportedCode.isBlank()) {
                    code = reportedCode;
                }
                String detail = optionalString(error, "message");
                if (detail != null) {
                    message = detail;
                }
            }
        } catch (IOException ignored) {
        }
        return new AuthException(response.statusCode(), code, message);
    }

    private static JsonObject object(String body) throws IOException {
        try {
            JsonElement root = new JsonParser().parse(body);
            if (root == null || !root.isJsonObject()) {
                throw new IOException("Auth response was not a JSON object");
            }
            return root.getAsJsonObject();
        } catch (JsonParseException | IllegalStateException failure) {
            throw new IOException("Auth response was not valid JSON", failure);
        }
    }

    private static String requiredString(JsonObject json, String key) throws IOException {
        String value = optionalString(json, key);
        if (value == null || value.isBlank()) {
            throw new IOException("Auth response was missing " + key);
        }
        return value;
    }

    private static String optionalString(JsonObject json, String key) {
        JsonElement value = json.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            return null;
        }
        return value.getAsString();
    }

    private static int integer(JsonObject json, String key, int fallback) {
        JsonElement value = json.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            return fallback;
        }
        try {
            return value.getAsInt();
        } catch (NumberFormatException failure) {
            return fallback;
        }
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing auth base URL");
        }
        String normalized = value.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }
}
