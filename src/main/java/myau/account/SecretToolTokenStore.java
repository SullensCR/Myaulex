package myau.account;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

public final class SecretToolTokenStore implements TokenStore {
    private static final String SERVICE = "myaulex";
    private static final String ACCOUNT = "refresh-token";
    private static final long TIMEOUT_SECONDS = 10;

    @Override
    public String load() throws IOException {
        Process process = start("secret-tool", "lookup", "service", SERVICE, "account", ACCOUNT);
        String output = finish(process);
        int code = process.exitValue();
        if (code == 0) {
            String token = output.trim();
            return token.isEmpty() ? null : token;
        }
        if (code == 1) {
            return null;
        }
        throw new IOException("secret-tool lookup failed with exit code " + code);
    }

    @Override
    public void save(String token) throws IOException {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Missing refresh token");
        }
        Process process = start(
                "secret-tool",
                "store",
                "--label=Myaulex refresh token",
                "service",
                SERVICE,
                "account",
                ACCOUNT);
        try (OutputStream input = process.getOutputStream()) {
            input.write(token.getBytes(StandardCharsets.UTF_8));
        }
        finish(process);
        int code = process.exitValue();
        if (code != 0) {
            throw new IOException("secret-tool store failed with exit code " + code);
        }
    }

    @Override
    public void clear() throws IOException {
        Process process = start("secret-tool", "clear", "service", SERVICE, "account", ACCOUNT);
        finish(process);
        int code = process.exitValue();
        if (code != 0 && code != 1) {
            throw new IOException("secret-tool clear failed with exit code " + code);
        }
    }

    private static Process start(String... command) throws IOException {
        return new ProcessBuilder(command).redirectErrorStream(true).start();
    }

    private static String finish(Process process) throws IOException {
        try {
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("secret-tool timed out");
            }
            return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IOException("secret-tool was interrupted", failure);
        }
    }
}
