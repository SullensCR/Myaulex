package myau.command;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import myau.benchmark.AsyncProfilerController;
import myau.benchmark.BenchmarkRecorder;
import myau.platform.Display;
import net.minecraft.client.Minecraft;

import net.minecraft.client.settings.GameSettings;
import org.lwjgl.opengl.GL11;

/** Explicit commands; diagnostics never start from a saved module preference. */
final class BenchmarkCommands {
    private static AsyncProfilerController profiler;
    private BenchmarkCommands() { }

    static void benchmark(String[] args, Consumer<String> output) throws Exception {
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "status";
        BenchmarkRecorder recorder = BenchmarkRecorder.getInstance();
        switch (action) {
            case "start" -> {
                if (args.length > 4) throw new IllegalArgumentException("Use .benchmark start [seconds] [label]");
                Minecraft minecraft = Minecraft.getMinecraft();
                output.accept(recorder.start(minecraft.mcDataDir, args.length > 2 ? Integer.parseInt(args[2]) : 60,
                        args.length > 3 ? args[3] : "baseline", metadata(minecraft)));
            }
            case "stop" -> output.accept(recorder.stop("user stopped"));
            case "status" -> output.accept(recorder.status());
            default -> throw new IllegalArgumentException("Use .benchmark start [seconds] [label], stop or status");
        }
    }

    static void profile(String[] args, Consumer<String> output) {
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "status";
        switch (action) {
            case "start" -> {
                if (args.length < 3 || args.length > 4) throw new IllegalArgumentException("Use .profile start <cpu|alloc|wall|lock> [seconds]");
                int seconds = args.length > 3 ? Integer.parseInt(args[3]) : 30;
                Minecraft minecraft = Minecraft.getMinecraft();
                if (profiler == null) profiler = new AsyncProfilerController();
                output.accept("Profiler start requested; keep profiling runs separate from frame-rate comparisons.");
                profiler.start(args[2], seconds, minecraft.mcDataDir.toPath()).thenAccept(message ->
                        minecraft.addScheduledTask(() -> output.accept(message)));
            }
            case "stop" -> {
                if (profiler == null) output.accept("Profiler idle");
                else {
                    Minecraft minecraft = Minecraft.getMinecraft();
                    profiler.stop().thenAccept(message -> minecraft.addScheduledTask(() -> output.accept(message)));
                }
            }
            case "status" -> output.accept(profiler == null ? "Profiler idle" : profiler.status());
            default -> throw new IllegalArgumentException("Use .profile start <cpu|alloc|wall|lock> [seconds], stop or status");
        }
    }

    static void shutdownProfiler() {
        if (profiler != null) profiler.close();
    }

    private static Map<String, Object> metadata(Minecraft minecraft) {
        GameSettings settings = minecraft.gameSettings;
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("vsync", settings.enableVsync);
        values.put("limitFramerate", minecraft.getLimitFramerate());
        values.put("renderDistance", settings.renderDistanceChunks);
        values.put("mipmapLevels", settings.mipmapLevels);
        values.put("graphics", settings.fancyGraphics ? "fancy" : "fast");
        values.put("smoothLighting", settings.ambientOcclusion);
        values.put("guiScale", settings.guiScale);
        values.put("fullscreen", minecraft.isFullScreen());
        values.put("displayWidth", minecraft.displayWidth);
        values.put("displayHeight", minecraft.displayHeight);
        values.put("gpuVendor", GL11.glGetString(GL11.GL_VENDOR));
        values.put("gpuRenderer", GL11.glGetString(GL11.GL_RENDERER));
        values.put("glVersion", GL11.glGetString(GL11.GL_VERSION));
        values.put("windowBackend", Display.backendName());
        values.put("chunkBatching", "individual");
        return values;
    }
}
