package myau.accounts;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public final class SecretToolMinecraftTokenStore implements MinecraftTokenStore {
    private static final int MAX_OUTPUT = 32 * 1024;
    private final Path tool;
    private final Duration timeout;

    public SecretToolMinecraftTokenStore(Path tool) { this(tool, Duration.ofSeconds(10)); }
    SecretToolMinecraftTokenStore(Path tool, Duration timeout) { this.tool = tool; this.timeout = timeout; }

    @Override public boolean persistent() { return true; }

    @Override public String load(UUID account) throws IOException {
        Result result = run(account, "lookup", null);
        if (result.code == 1) return null;
        requireSuccess(result);
        String token = result.output.strip();
        return token.isEmpty() ? null : token;
    }

    @Override public void save(UUID account, String token) throws IOException {
        if (token == null || token.isBlank() || token.length() > MAX_OUTPUT
                || token.chars().anyMatch(Character::isISOControl))
            throw new IOException("Invalid refresh token");
        requireSuccess(run(account, "store", token));
    }

    @Override public void delete(UUID account) throws IOException {
        Result result = run(account, "clear", null);
        if (result.code != 1) requireSuccess(result);
    }

    private record Result(int code, String output) {
        @Override public String toString() { return "KeyringResult[output redacted]"; }
    }

    private Result run(UUID account, String action, String token) throws IOException {
        List<String> command = new ArrayList<>(List.of(tool.toString(), action));
        if (token != null) command.add("--label=Myaulex Minecraft refresh token");
        command.addAll(List.of("service", "myaulex", "kind", "minecraft-refresh-token", "account", account.toString()));
        Process process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        FutureTask<byte[]> output = new FutureTask<>(() -> {
            byte[] bytes = process.getInputStream().readNBytes(MAX_OUTPUT + 1);
            if (bytes.length > MAX_OUTPUT) throw new IOException("Keyring response was too large");
            return bytes;
        });
        FutureTask<Void> input = new FutureTask<>(() -> {
            try (var stream = process.getOutputStream()) {
                if (token != null) stream.write(token.getBytes(StandardCharsets.UTF_8));
            }
            return null;
        });
        Thread.ofVirtual().name("Myaulex-KeyringOutput").start(output);
        Thread.ofVirtual().name("Myaulex-KeyringInput").start(input);
        long deadline = System.nanoTime() + timeout.toNanos();
        try {
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) throw new IOException("Keyring request timed out");
            byte[] bytes = output.get(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            input.get(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            return new Result(process.exitValue(), new String(bytes, StandardCharsets.UTF_8));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Keyring request was interrupted");
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException failure) {
            throw new IOException("Keyring request failed");
        } finally {
            if (process.isAlive()) process.destroyForcibly();
            output.cancel(true);
            input.cancel(true);
            process.getInputStream().close();
            process.getOutputStream().close();
        }
    }

    private static void requireSuccess(Result result) throws IOException {
        if (result.code != 0) throw new IOException("Keyring request failed (exit " + result.code + ")");
    }
}
