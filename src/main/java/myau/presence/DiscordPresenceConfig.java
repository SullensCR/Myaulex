package myau.presence;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Public Discord Presence configuration loaded once per launch, away from the client thread. */
public record DiscordPresenceConfig(String applicationId, String assetKey) {
    /** Total attempts per launch; the feature stays disabled when all of them fail. */
    static final int MAX_ATTEMPTS = 3;
    static final long RETRY_DELAY_MILLIS = 1_500;

    public DiscordPresenceConfig {
        applicationId = validate(applicationId, "application_id");
        assetKey = validate(assetKey, "asset_key");
    }

    private static String validate(String value, String name) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing " + name);
        String trimmed = value.trim();
        if ("application_id".equals(name) && !trimmed.matches("[0-9]{5,25}"))
            throw new IllegalArgumentException("Invalid application_id");
        if ("asset_key".equals(name) && !trimmed.matches("[A-Za-z0-9_-]{1,128}"))
            throw new IllegalArgumentException("Invalid asset_key");
        return trimmed;
    }

    static DiscordPresenceConfig parse(String body) throws IOException {
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            JsonObject discord = root.getAsJsonObject("discord");
            return new DiscordPresenceConfig(discord.get("application_id").getAsString(),
                    discord.get("asset_key").getAsString());
        } catch (RuntimeException failure) {
            throw new IOException("Invalid Discord Presence configuration", failure);
        }
    }

    interface Transport {
        String fetch() throws IOException;
    }

    /** Waits between attempts; tests pass a no-op so no real time passes. */
    interface Pause {
        void pause(long millis) throws InterruptedException;
    }

    static Transport http(String baseUrl) {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        URI endpoint = URI.create(baseUrl.replaceAll("/+$", "") + "/v1/client/config");
        return () -> {
            HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(5))
                    .header("accept", "application/json").GET().build();
            try {
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() < 200 || response.statusCode() >= 300)
                    throw new IOException("Discord Presence config HTTP " + response.statusCode());
                return response.body();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("Discord Presence config request interrupted", interrupted);
            }
        };
    }

    static DiscordPresenceConfig load(Transport transport) throws IOException {
        return load(transport, MAX_ATTEMPTS, Thread::sleep);
    }

    static DiscordPresenceConfig load(Transport transport, int attempts, Pause pause) throws IOException {
        IOException failure = null;
        for (int attempt = 1; attempt <= Math.max(1, attempts); attempt++) {
            if (attempt > 1) {
                try {
                    pause.pause(RETRY_DELAY_MILLIS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Discord Presence config retry interrupted", interrupted);
                }
            }
            try {
                return parse(transport.fetch());
            } catch (IOException | RuntimeException failed) {
                failure = failed instanceof IOException problem ? problem
                        : new IOException("Discord Presence config request failed", failed);
            }
        }
        throw failure == null ? new IOException("Discord Presence config is unavailable") : failure;
    }
}
