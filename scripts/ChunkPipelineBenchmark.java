import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import myau.Myau;
import myau.benchmark.BenchmarkRecorder;
import myau.command.CommandManager;
import myau.platform.Display;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.main.Main;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.util.BlockPos;
import net.minecraft.util.ScreenShotHelper;
import net.minecraft.world.WorldServer;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

/** Explicit isolated game benchmark; compiled separately and never packaged. */
public final class ChunkPipelineBenchmark {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String USER = "ChunkBenchmark";
    private static final UUID USER_ID = UUID.nameUUIDFromBytes(("OfflinePlayer:" + USER).getBytes(StandardCharsets.UTF_8));
    private static final GuiScreen PAUSED = new GuiScreen() {
        @Override public void drawScreen(int x, int y, float partialTicks) { }
    };
    private static Path game;
    private static boolean smoke;
    private static boolean displayLists;

    private static void require(boolean condition, String reason) {
        if (!condition) throw new IllegalStateException(reason);
    }
    private static <T> T client(Callable<T> task) throws Exception {
        return Minecraft.getMinecraft().addScheduledTask(task).get(120, TimeUnit.SECONDS);
    }
    public static void main(String[] args) throws Exception {
        require(args.length == 4, "Usage: ChunkPipelineBenchmark <isolated gameDir> <assetsDir> <smoke|capture> <vbo|lists>");
        displayLists = args[3].equals("lists");
        require(displayLists || args[3].equals("vbo"), "Unknown terrain backend");
        game = Path.of(args[0]); smoke = args[2].equals("smoke");
        require(smoke || args[2].equals("capture"), "Unknown capture mode");
        require(Files.isRegularFile(game.resolve("saves/locking-scene/level.dat")), "Missing copied pregenerated fixture");
        require(!Files.exists(game.resolve("benchmarks")), "Refusing reused benchmark directory");
        URL.setURLStreamHandlerFactory(protocol -> (protocol.equals("http") || protocol.equals("https")) ? new URLStreamHandler() {
            @Override protected URLConnection openConnection(URL url) throws IOException { throw new IOException("Offline benchmark blocks remote URLs"); }
        } : null);
        // Keep game startup hidden without precreating the window Minecraft owns.
        var visible = Display.class.getDeclaredField("visible"); visible.setAccessible(true); visible.setBoolean(null, false);
        Thread controller = new Thread(() -> {
            try { run(); }
            catch (Throwable failure) {
                failure.printStackTrace(System.out);
                try { Files.writeString(game.resolve("BENCH_ACCEPTANCE.txt"), "FAILED: " + failure + "\n"); }
                catch (IOException writeFailure) { writeFailure.printStackTrace(System.out); }
                Minecraft mc = Minecraft.getMinecraft(); if (mc != null) mc.addScheduledTask(mc::shutdown);
            }
        }, "Chunk pipeline benchmark controller");
        controller.setDaemon(true); controller.start();
        Main.main(new String[] {"--gameDir", game.toString(), "--assetsDir", args[1], "--assetIndex", "1.8",
                "--username", USER, "--uuid", USER_ID.toString(), "--accessToken", "0", "--version", "Offline-chunk-pipeline",
                "--width", "854", "--height", "480"});
    }
    private static void run() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(240);
        while (Minecraft.getMinecraft() == null) { require(System.nanoTime() < deadline, "Client singleton startup timeout"); Thread.sleep(100); }
        while (!client(() -> Minecraft.getMinecraft().currentScreen != null)) {
            require(System.nanoTime() < deadline, "Main-menu startup timeout"); Thread.sleep(100);
        }
        client(() -> {
            Minecraft mc = Minecraft.getMinecraft();
            GLFW.glfwHideWindow(Display.handle()); mc.gameSettings.pauseOnLostFocus = false;
            mc.gameSettings.renderDistanceChunks = 12; mc.gameSettings.fancyGraphics = true;
            mc.gameSettings.ambientOcclusion = 2; mc.gameSettings.mipmapLevels = 4; mc.gameSettings.clouds = 0;
            mc.gameSettings.guiScale = 2; mc.gameSettings.enableVsync = false; mc.gameSettings.limitFramerate = 260;
            mc.gameSettings.useVbo = !displayLists; mc.gameSettings.thirdPersonView = 0;
            mc.gameSettings.hideGUI = false; mc.gameSettings.showDebugInfo = false;
            Display.setVSyncEnabled(false); Myau.modules().ordinaryModules().forEach(module -> module.setEnabled(false));
            mc.launchIntegratedServer("locking-scene", "Isolated chunk pipeline fixture", null); return null;
        });
        deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
        while (!client(() -> Minecraft.getMinecraft().theWorld != null && Minecraft.getMinecraft().thePlayer != null)) {
            require(System.nanoTime() < deadline, "Pregenerated fixture join timeout"); Thread.sleep(100);
        }
        Minecraft.getMinecraft().getIntegratedServer().addScheduledTask(() -> {
            var server = Minecraft.getMinecraft().getIntegratedServer(); WorldServer world = server.worldServerForDimension(0);
            world.getGameRules().setOrCreateGameRule("doMobSpawning", "false");
            world.getGameRules().setOrCreateGameRule("doDaylightCycle", "false");
            world.getGameRules().setOrCreateGameRule("randomTickSpeed", "0");
            world.setWorldTime(6000); world.getWorldInfo().setRaining(false); world.getWorldInfo().setThundering(false);
            world.getWorldInfo().setRainTime(Integer.MAX_VALUE); world.getWorldInfo().setThunderTime(Integer.MAX_VALUE);
            EntityPlayerMP player = server.getConfigurationManager().getPlayerByUUID(USER_ID);
            require(player != null, "Authoritative offline player missing");
            player.capabilities.allowFlying = true; player.capabilities.isFlying = true;
            player.playerNetServerHandler.setPlayerLocation(0, 85, 0, 0, 25); player.sendPlayerAbilities();
        }).get(120, TimeUnit.SECONDS);
        // Let the unpaused server deliver the full route before freezing simulation.
        deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
        while (!client(ChunkPipelineBenchmark::routeLoaded)) {
            require(System.nanoTime() < deadline, "Route chunks were not delivered before pause"); Thread.sleep(250);
        }
        Thread.sleep(smoke ? 2000 : 15000);
        client(() -> {
            Minecraft mc = Minecraft.getMinecraft(); position(0, 85, 0, 0); mc.displayGuiScreen(PAUSED); mc.setIngameNotInFocus();
            mc.renderGlobal.loadRenderers(); return null;
        });
        Thread.sleep(1000);
        client(() -> { require(Minecraft.getMinecraft().isGamePaused(), "Integrated simulation did not pause"); return null; });
        drive(new Route("movement"), smoke ? 5 : 60, false);
        List<Map<String, Object>> reports = new ArrayList<>();
        for (String name : List.of("stationary", "movement", "edits")) {
            drive(new Route(name), smoke ? 2 : 15, false);
            Route route = new Route(name);
            client(() -> {
                position(0, 85, 0, 0); route.started = System.nanoTime();
                new CommandManager(System.out::println).intercept(".benchmark start " + (smoke ? 5 : 60) + " " + name);
                require(BenchmarkRecorder.getInstance().isRecording(), "Recorder failed to start " + name); return null;
            });
            drive(route, smoke ? 5 : 60, true);
            Map<String, Object> report = client(() -> {
                Minecraft mc = Minecraft.getMinecraft();
                String status = BenchmarkRecorder.getInstance().status();
                require(status.startsWith("Benchmark saved: "), "Recorder incomplete for " + name + ": " + status);
                Path directory = Path.of(status.substring("Benchmark saved: ".length()));
                JsonObject summary = new JsonParser().parse(Files.readString(directory.resolve("summary.json"))).getAsJsonObject();
                require(!summary.get("truncated").getAsBoolean(), "Truncated capture " + name);
                require(summary.get("stopReason").getAsString().equals("duration complete"), "Capture ended early " + name);
                require(summary.get("captureDurationMs").getAsDouble() >= (smoke ? 5000 : 60000), "Short capture " + name);
                require(summary.get("frames").getAsInt() > 0, "No captured frames " + name);
                if (!name.equals("stationary")) require(summary.get("chunkBuildCount").getAsLong() > 0, "No actual chunk builds " + name);
                if (name.equals("edits")) require(route.edits > 0, "No actual block changes");
                try (var rows = Files.lines(directory.resolve("frames.csv"))) {
                    require(rows.count() == summary.get("frames").getAsInt() + 1L, "CSV frame count differs");
                }
                ScreenShotHelper.saveScreenshot(mc.mcDataDir, name + ".png", mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
                require(GL11.glGetError() == GL11.GL_NO_ERROR, "OpenGL error after " + name);
                Map<String, Object> data = scene(); data.put("scenario", name); data.put("routeSteps", route.steps);
                data.put("editCount", route.edits); data.put("rebuildRequests", route.rebuilds); data.put("report", directory.toString());
                Files.writeString(directory.resolve("route.json"), JSON.toJson(data)); return data;
            });
            reports.add(report); System.out.println("CHUNK_BENCH_CAPTURE: " + name);
        }
        Files.writeString(game.resolve("benchmark-reports.json"), JSON.toJson(reports));
        Files.writeString(game.resolve("BENCH_ACCEPTANCE.txt"), smoke ? "SMOKE_PASS: short durations; not performance acceptance\n" : "PASS: three complete scenario captures\n");
        client(() -> { Minecraft.getMinecraft().shutdown(); return null; });
    }
    private static boolean routeLoaded() {
        Minecraft mc = Minecraft.getMinecraft();
        for (int x = -6; x <= 6; x++) for (int z = -6; z <= 6; z++)
            if (!mc.theWorld.isBlockLoaded(new BlockPos(x * 16, 64, z * 16), false)) return false;
        return true;
    }
    private static void position(double x, double y, double z, float yaw) {
        var player = Minecraft.getMinecraft().thePlayer;
        player.setPositionAndRotation(x, y, z, yaw, 25);
        player.prevPosX = player.lastTickPosX = x; player.prevPosY = player.lastTickPosY = y; player.prevPosZ = player.lastTickPosZ = z;
        player.prevRotationYaw = yaw; player.prevRotationPitch = 25; player.motionX = player.motionY = player.motionZ = 0;
    }
    private static void drive(Route route, int seconds, boolean recording) throws Exception {
        if (route.started == 0) route.started = System.nanoTime();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds + (recording ? 15 : 0));
        long next = System.nanoTime();
        while (true) {
            boolean running = client(() -> {
                if (recording && !BenchmarkRecorder.getInstance().isRecording()) return false;
                if (!recording && System.nanoTime() - route.started >= TimeUnit.SECONDS.toNanos(seconds)) return false;
                route.step(); return true;
            });
            if (!running) return;
            require(System.nanoTime() < deadline, "Route/recorder timeout: " + route.scenario);
            next += TimeUnit.MILLISECONDS.toNanos(50); long remaining = next - System.nanoTime();
            if (remaining > 0) TimeUnit.NANOSECONDS.sleep(remaining); else next = System.nanoTime();
        }
    }
    private static Map<String, Object> scene() throws IOException {
        Minecraft mc = Minecraft.getMinecraft(); Map<String, Object> data = new LinkedHashMap<>();
        data.put("fixture", new JsonParser().parse(Files.readString(game.resolve("fixture-inputs.json"))));
        data.put("gpu", GL11.glGetString(GL11.GL_RENDERER)); data.put("glVersion", GL11.glGetString(GL11.GL_VERSION));
        data.put("terrainBackend", displayLists ? "display-lists" : "vbo");
        data.put("backend", Display.backendName()); data.put("paused", mc.isGamePaused()); data.put("smoke", smoke);
        data.put("width", mc.displayWidth); data.put("height", mc.displayHeight); data.put("renderDistance", mc.gameSettings.renderDistanceChunks);
        data.put("maxHeapBytes", Runtime.getRuntime().maxMemory()); data.put("entities", mc.theWorld.loadedEntityList.size());
        data.put("route", "50ms client-thread steps; yaw=6deg/s; movement circle radius48 period30s; client-only stone/dirt flips each1s");
        data.put("movementInvalidation", "65-section dirty burst each1s to model terrain rebuild pressure after warmup");
        return data;
    }
    private static final class Route {
        final String scenario; long started, steps, edits, rebuilds, lastSecond = -1;
        Route(String scenario) { this.scenario = scenario; }
        void step() {
            Minecraft mc = Minecraft.getMinecraft();
            require(mc.currentScreen == PAUSED && mc.isGamePaused(), "Pause/GUI changed during route");
            require(mc.theWorld != null && mc.thePlayer != null, "World vanished during route");
            double elapsed = (System.nanoTime() - started) / 1e9, angle = elapsed * Math.PI * 2 / 30;
            if (scenario.equals("movement")) position(48 * Math.sin(angle), 85, 48 * Math.cos(angle), (float)(elapsed * 6));
            else position(0, 85, 0, scenario.equals("stationary") ? (float)(elapsed * 6) : 0);
            require(mc.theWorld.isBlockLoaded(new BlockPos(mc.thePlayer), false), "Movement entered unloaded fixture chunk");
            long second = (long)elapsed;
            if (second != lastSecond) {
                if (scenario.equals("movement")) {
                    mc.renderGlobal.markBlockRangeForRenderUpdate(-96, 64, 32, 95, 79, 111); rebuilds++;
                } else if (scenario.equals("edits")) {
                    for (BlockPos pos : List.of(new BlockPos(0, 73, 16), new BlockPos(48, 70, 64))) {
                        var state = (second % 2 == 0 ? Blocks.stone : Blocks.dirt).getDefaultState();
                        require(mc.theWorld.isBlockLoaded(pos, false), "Edit chunk unloaded");
                        if (mc.theWorld.setBlockState(pos, state, 2)) edits++;
                        mc.renderGlobal.markBlockRangeForRenderUpdate(pos.getX() - 1, pos.getY() - 1, pos.getZ() - 1,
                                pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1); rebuilds++;
                    }
                }
                lastSecond = second;
            }
            steps++;
        }
    }
}
