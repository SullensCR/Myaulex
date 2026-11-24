package myau.benchmark;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** Optional, process-owned async-profiler control. The profiler API is loaded only on start. */
public final class AsyncProfilerController implements AutoCloseable {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "Myaulex async-profiler controller");
        thread.setDaemon(true);
        return thread;
    });
    private final ProfilerAccess access;
    private volatile String state = "idle";
    private volatile String mode;
    private volatile Path output;
    private volatile long stopAtNanos;
    private Object profiler;
    private boolean ownsSession;
    private boolean closed;
    private long generation;
    private ScheduledFuture<?> stopTask;

    public AsyncProfilerController() { this(new ReflectiveAccess()); }

    AsyncProfilerController(ProfilerAccess access) {
        this.access = access;
        Runtime.getRuntime().addShutdownHook(new Thread(this::close, "Myaulex profiler shutdown"));
    }

    /** Starts asynchronously. Duration is deliberately capped to five minutes. */
    public CompletableFuture<String> start(String requestedMode, int seconds, Path gameDirectory) {
        final String event = event(requestedMode);
        if (seconds < 1 || seconds > 300) throw new IllegalArgumentException("Profile duration must be 1 to 300 seconds.");
        if (gameDirectory == null) throw new IllegalArgumentException("A game directory is required.");
        final long session;
        synchronized (this) {
            if (closed) throw new IllegalStateException("Profiler controller is closed.");
            if (ownsSession || !("idle".equals(state) || "stopped".equals(state) || "failed".equals(state))) {
                throw new IllegalStateException("A Myaulex profile is already active or could not be stopped.");
            }
            session = ++generation;
            state = "starting";
            mode = event;
            output = null;
        }
        return submit(() -> {
            try {
                Path destination = profilePath(gameDirectory, event);
                Object api = access.getInstance();
                // Default cpu/ctimer terminated isolated JVMs on the development host; use the verified process timer.
                String nativeEvent = "cpu".equals(event) ? "itimer" : event;
                access.execute(api, "start,jfr,event=" + nativeEvent + ",file=" + destination);
                synchronized (this) {
                    if (generation != session) return "Profile start was superseded.";
                    profiler = api;
                    ownsSession = true;
                    output = destination;
                    stopAtNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
                    state = "running";
                    stopTask = worker.schedule(() -> stopOwned(session), seconds, TimeUnit.SECONDS);
                }
                return "Profile started (" + event + ("cpu".equals(event) ? " via itimer" : "") + ", " + seconds + "s).";
            } catch (Throwable failure) {
                synchronized (this) {
                    if (generation == session && !ownsSession) state = "failed";
                }
                return "Could not start async-profiler; check that its optional native distribution is installed and supported.";
            }
        });
    }

    public CompletableFuture<String> stop() {
        final long session;
        synchronized (this) {
            if (!ownsSession && !"starting".equals(state)) return CompletableFuture.completedFuture("No Myaulex profile is active.");
            session = generation;
            state = "stopping";
            if (stopTask != null) stopTask.cancel(false);
        }
        return submit(() -> stopOwned(session));
    }

    public String status() {
        String current = state;
        if ("running".equals(current)) {
            long remaining = Math.max(0, TimeUnit.NANOSECONDS.toSeconds(stopAtNanos - System.nanoTime()));
            return "Async-profiler " + mode + " running (" + remaining + "s remaining).";
        }
        if ("stopped".equals(current) && output != null) return "Async-profiler stopped; recording: " + output.getFileName();
        if ("failed".equals(current) && ownsSession) return "Async-profiler stop failed; retry stop before starting another profile.";
        if ("failed".equals(current)) return "Async-profiler is unavailable or the last profile failed.";
        return "Async-profiler " + current + ".";
    }

    private String stopOwned(long session) {
        Object api;
        synchronized (this) {
            if (generation != session || !ownsSession) return "No Myaulex profile is active.";
            state = "stopping";
            api = profiler;
        }
        try {
            access.execute(api, "stop");
            synchronized (this) {
                if (generation == session) {
                    ownsSession = false;
                    state = "stopped";
                    if (stopTask != null) stopTask.cancel(false);
                    stopTask = null;
                }
            }
            return "Profile stopped; recording: " + output.getFileName();
        } catch (Throwable failure) {
            synchronized (this) { if (generation == session) state = "failed"; }
            return "Could not stop async-profiler; retry stop before starting another profile.";
        }
    }

    private static Path profilePath(Path gameDirectory, String event) throws Exception {
        Path root = gameDirectory.toAbsolutePath().normalize();
        Files.createDirectories(root);
        root = root.toRealPath();
        Path directory = root.resolve("benchmarks");
        Files.createDirectories(directory);
        directory = directory.toRealPath();
        if (!directory.startsWith(root)) throw new IllegalArgumentException("Benchmark directory escapes game directory.");
        Path file = directory.resolve("myau-" + STAMP.format(LocalDateTime.now()) + "-" + UUID.randomUUID().toString().substring(0, 8) + "-" + event + ".jfr");
        if (file.toString().indexOf(',') >= 0) throw new IllegalArgumentException("Profiler output path contains an unsupported comma.");
        return file;
    }

    private static String event(String mode) {
        if (mode == null) throw new IllegalArgumentException("Profile mode is required.");
        switch (mode.toLowerCase()) {
            case "cpu": return "cpu";
            case "alloc": case "allocation": return "alloc";
            case "wall": return "wall";
            case "lock": return "lock";
            default: throw new IllegalArgumentException("Mode must be cpu, alloc, wall, or lock.");
        }
    }

    private <T> CompletableFuture<T> submit(java.util.concurrent.Callable<T> action) {
        CompletableFuture<T> result = new CompletableFuture<T>();
        try {
            worker.execute(() -> {
                try { result.complete(action.call()); }
                catch (Throwable failure) { result.completeExceptionally(failure); }
            });
        } catch (RuntimeException rejected) {
            result.completeExceptionally(rejected);
        }
        return result;
    }

    @Override public void close() {
        synchronized (this) {
            if (closed) return;
            closed = true;
        }
        try { stop().get(2, TimeUnit.SECONDS); }
        catch (Exception ignored) { }
        worker.shutdownNow();
    }

    interface ProfilerAccess {
        Object getInstance() throws Exception;
        void execute(Object api, String command) throws Exception;
    }

    private static final class ReflectiveAccess implements ProfilerAccess {
        public Object getInstance() throws Exception {
            Class<?> type = Class.forName("one.profiler.AsyncProfiler");
            return type.getMethod("getInstance").invoke(null);
        }
        public void execute(Object api, String command) throws Exception {
            Method execute = api.getClass().getMethod("execute", String.class);
            execute.invoke(api, command);
        }
    }
}
