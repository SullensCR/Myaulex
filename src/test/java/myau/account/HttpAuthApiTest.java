package myau.account;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Test;

public class HttpAuthApiTest {
    private HttpServer server;

    @After
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    public void parsesDevicePollRefreshAndLogoutResponses() throws Exception {
        AtomicReference<String> logoutAuthorization = new AtomicReference<>();
        AtomicReference<String> deviceBody = new AtomicReference<>();
        server = server(exchange -> {
            switch (exchange.getRequestURI().getPath()) {
                case "/v1/auth/device" -> {
                    deviceBody.set(body(exchange));
                    respond(exchange, 200, """
                            {"poll_token":"poll-1","verification_uri":"https://auth.test/link/abc",
                             "expires_in":600,"interval":2}
                            """);
                }
                case "/v1/auth/device/token" -> respond(exchange, 200, """
                        {"status":"approved","access_token":"access-1","refresh_token":"refresh-1",
                         "expires_in":3600,"user":{"id":"user-1","username":"Sullens",
                         "discord_username":"sullens","avatar_url":"https://cdn.test/a.png",
                         "created_at":"2026-01-01T00:00:00.000Z"}}
                        """);
                case "/v1/auth/refresh" -> respond(exchange, 200, """
                        {"access_token":"access-2","refresh_token":"refresh-2","expires_in":3600,
                         "user":{"id":"user-1","username":"Sullens","discord_username":"sullens",
                         "avatar_url":null,"created_at":"2026-01-01T00:00:00.000Z"}}
                        """);
                case "/v1/auth/logout" -> {
                    logoutAuthorization.set(exchange.getRequestHeaders().getFirst("authorization"));
                    respond(exchange, 204, "");
                }
                default -> respond(exchange, 404, "{}");
            }
        });
        HttpAuthApi api = new HttpAuthApi(baseUrl());

        AuthApi.DeviceStart device = api.startDevice("Myaulex V2");
        assertEquals("poll-1", device.pollToken());
        assertEquals("https://auth.test/link/abc", device.verificationUri());
        assertEquals(600, device.expiresIn());
        assertEquals(2, device.interval());
        assertTrue(deviceBody.get().contains("\"client_label\":\"Myaulex V2\""));

        AuthApi.PollResult poll = api.poll("poll-1");
        assertEquals("approved", poll.status());
        assertEquals("access-1", poll.session().accessToken());
        assertEquals("refresh-1", poll.session().refreshToken());
        assertEquals("Sullens", poll.session().username());
        assertEquals("user-1", poll.session().userId());
        assertEquals("https://cdn.test/a.png", poll.session().avatarUrl());

        AuthApi.AuthSession refreshed = api.refresh("refresh-1");
        assertEquals("access-2", refreshed.accessToken());
        assertEquals("refresh-2", refreshed.refreshToken());
        assertNull(refreshed.avatarUrl());

        api.logout("access-2");
        assertEquals("Bearer access-2", logoutAuthorization.get());
    }

    @Test
    public void verifiesHealthAndBearerProfileAndLogsOutUsingRefresh() throws Exception {
        AtomicReference<String> verification = new AtomicReference<>();
        AtomicReference<String> logoutBody = new AtomicReference<>();
        server = server(exchange -> {
            switch (exchange.getRequestURI().getPath()) {
                case "/health" -> respond(exchange, 200, "{\"ok\":true,\"configured\":true}");
                case "/v1/me" -> {
                    verification.set(exchange.getRequestHeaders().getFirst("authorization"));
                    respond(exchange, 200, "{\"id\":\"user-1\"}");
                }
                case "/v1/auth/logout" -> { logoutBody.set(body(exchange)); respond(exchange, 204, ""); }
                default -> respond(exchange, 404, "{}");
            }
        });
        HttpAuthApi api = new HttpAuthApi(baseUrl());
        api.health(); api.verify("access"); api.logout("expired-access", "refresh");
        assertEquals("Bearer access", verification.get());
        assertEquals("{\"refresh_token\":\"refresh\"}", logoutBody.get());
    }

    @Test
    public void mapsJsonErrorsToAuthException() throws Exception {
        server = server(exchange -> respond(exchange, 401, """
                {"error":{"code":"invalid_grant","message":"Saved sign-in expired."}}
                """));
        HttpAuthApi api = new HttpAuthApi(baseUrl());

        AuthException failure = assertThrows(
                AuthException.class, () -> api.refresh("stale"));

        assertEquals(401, failure.status());
        assertEquals("invalid_grant", failure.code());
        assertEquals("Saved sign-in expired.", failure.getMessage());
    }

    @Test
    public void rejectsMalformedSuccessBodies() throws Exception {
        server = server(exchange -> respond(exchange, 200, "not-json"));
        HttpAuthApi api = new HttpAuthApi(baseUrl());

        assertThrows(IOException.class, () -> api.startDevice("Myaulex V2"));
    }

    private HttpServer server(ExchangeHandler handler) throws IOException {
        HttpServer created = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        created.createContext("/", exchange -> {
            try {
                handler.handle(exchange);
            } finally {
                exchange.close();
            }
        });
        created.start();
        return created;
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static String body(HttpExchange exchange) throws IOException {
        return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("content-type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private interface ExchangeHandler {
        void handle(HttpExchange exchange) throws IOException;
    }
}
