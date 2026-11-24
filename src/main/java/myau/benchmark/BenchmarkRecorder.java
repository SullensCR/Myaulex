package myau.benchmark;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonNull;

import java.io.File;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.io.BufferedWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;

/** Opt-in, bounded frame recorder. The frame path performs no file I/O. */
public final class BenchmarkRecorder {
    private static final BenchmarkRecorder INSTANCE = new BenchmarkRecorder(System::nanoTime, () -> new GpuTiming() {
        private final GpuTimer timer = new GpuTimer();
        public void begin(long frameId) { timer.begin(frameId); }
        public void end() { timer.end(); }
        public void poll(SampleConsumer callback) { timer.poll(callback); }
        public void close() { timer.close(); }
        public boolean isAvailable() { return timer.isAvailable(); }
        public String warning() { return timer.status(); }
    });
    private static final int MAX_FRAMES = 600_000;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final DateTimeFormatter SESSION_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private final NanoClock clock;
    private final GpuFactory gpuFactory;
    private volatile Session active;
    private volatile String lastStatus = "Benchmark idle";

    BenchmarkRecorder(NanoClock clock, GpuFactory gpuFactory) {
        this.clock = clock;
        this.gpuFactory = gpuFactory;
    }

    public static BenchmarkRecorder getInstance() { return INSTANCE; }

    public synchronized String start(File gameDir, int durationSeconds, String label) throws IOException {
        return start(gameDir, durationSeconds, label, Map.of());
    }

    public synchronized String start(File gameDir, int durationSeconds, String label, Map<String, Object> metadata) throws IOException {
        if (active != null) throw new IllegalStateException("A benchmark is already running");
        if (gameDir == null) throw new IllegalArgumentException("Game directory is required");
        if (durationSeconds < 1 || durationSeconds > 600) throw new IllegalArgumentException("Duration must be 1..600 seconds");
        String safeLabel = validateLabel(label);
        Path root = gameDir.toPath().toAbsolutePath().normalize().resolve("benchmarks");
        Files.createDirectories(root);
        String id = SESSION_TIME.format(Instant.now()) + "-" + safeLabel + "-" + UUID.randomUUID().toString().substring(0, 8);
        Path dir = root.resolve(id);
        Files.createDirectory(dir);
        GpuTiming gpu = gpuFactory.create();
        Session session = new Session(id, safeLabel, durationSeconds, clock.nanoTime(), dir, gpu, metadata);
        active = session;
        lastStatus = "Benchmark running: " + id;
        return lastStatus;
    }

    public String stop(String reason) {
        Session session = active;
        if (session == null) return lastStatus;
        return finish(session, reason == null ? "stopped" : reason);
    }

    public String status() {
        Session session = active;
        return session == null ? lastStatus : "Benchmark running: " + session.id + " (" + session.count + "/" + session.capacity + " frames)";
    }

    public boolean isRecording() { return active != null; }

    public void frameStart() {
        Session s = active;
        if (s == null) return;
        long now = clock.nanoTime();
        if (now - s.startNanos >= s.durationNanos) { finish(s, "duration complete"); return; }
        s.gpu.poll(s.gpuConsumer);
        int i = s.reserveFrame(now);
        if (i < 0) { finish(s, "sample capacity reached"); return; }
        s.currentFrame = i;
        s.frameStart[i] = now;
        s.workStart = now;
        s.workNanos[i] = -1;
        s.draws.set(0); s.uploadNanos.set(0); s.textureBytes.set(0); s.textureUploadCalls.set(0); s.currentChunkQueue = 0; s.currentUploadQueue = 0;
    }

    public void renderStart() {
        Session s = active;
        if (s != null && s.currentFrame >= 0) {
            long now = clock.nanoTime();
            if (s.workNanos[s.currentFrame] < 0) s.workNanos[s.currentFrame] = Math.max(0, now - s.workStart);
            s.renderStart = now;
            s.gpu.begin(s.currentFrame);
        }
    }

    public void frameWorkEnd() {
        Session s = active;
        if (s != null && s.currentFrame >= 0) s.workNanos[s.currentFrame] = Math.max(0, clock.nanoTime() - s.workStart);
    }

    public void renderEnd() {
        Session s = active;
        if (s != null && s.currentFrame >= 0) {
            s.renderNanos[s.currentFrame] = Math.max(0, clock.nanoTime() - s.renderStart);
            s.gpu.end();
        }
    }

    public void frameEnd() {
        Session s = active;
        if (s == null) return;
        int i = s.currentFrame;
        if (i < 0) return;
        long end = clock.nanoTime();
        if (s.workNanos[i] < 0) s.workNanos[i] = Math.max(0, end - s.workStart);
        s.intervalNanos[i] = s.previousFrameStart == 0 ? 0 : Math.max(0, s.frameStart[i] - s.previousFrameStart);
        s.previousFrameStart = s.frameStart[i];
        s.drawCount[i] = s.draws.get(); s.uploadCpuNanos[i] = s.uploadNanos.get();
        s.chunkQueueDepth[i] = s.currentChunkQueue; s.uploadQueueDepth[i] = s.currentUploadQueue;
        s.textureUploadBytes[i] = s.textureBytes.get(); s.textureUploadCallCount[i] = s.textureUploadCalls.getAndSet(0);
        s.heapUsedBytes[i] = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
        s.frameEndNanos[i] = end;
        s.gpu.end();
        s.currentFrame = -1;
        if (end - s.startNanos >= s.durationNanos) finish(s, "duration complete");
    }

    public ChunkBuildToken chunkBuildStart() {
        Session s = active;
        return s == null ? null : new ChunkBuildToken(s, s.currentFrame, clock.nanoTime());
    }

    public ChunkBuildToken chunkBuildStart(ChunkBuildToken enqueued) {
        Session s=active;
        return s==null||enqueued==null||enqueued.session!=s ? null : new ChunkBuildToken(s,enqueued.frameId,clock.nanoTime());
    }

    public void chunkBuildEnd(ChunkBuildToken token) {
        Session s = active;
        if (s == null || token == null || token.session != s) return;
        synchronized (s.chunkLock) {
            if (active == s && token.frameId >= 0 && token.frameId < s.count) {
                long elapsed = Math.max(0, clock.nanoTime() - token.startedNanos);
                s.chunkNanosByFrame.addAndGet(token.frameId, elapsed);
                s.chunkCountsByFrame[token.frameId]++;
                s.chunkNanos.addAndGet(elapsed);
                s.chunkBuildCount.incrementAndGet();
            }
        }
    }

    public ChunkBuildToken chunkQueueStart() {
        Session s = active;
        if (s == null) return null;
        int frame = s.currentFrame;
        return frame < 0 ? null : new ChunkBuildToken(s, frame, clock.nanoTime());
    }

    public void chunkSortEnd(ChunkBuildToken token) {
        Session s=active;
        if(s==null||token==null||token.session!=s)return;
        synchronized(s.chunkLock){
            if(active==s&&token.frameId>=0&&token.frameId<s.count){
                s.sortNanosByFrame.addAndGet(token.frameId,Math.max(0,clock.nanoTime()-token.startedNanos));
                s.sortCountsByFrame[token.frameId]++;
            }
        }
    }

    public void chunkQueueEnd(ChunkBuildToken token) {
        Session s = active;
        if (s == null || token == null || token.session != s) return;
        synchronized (s.chunkLock) {
            if (active == s && token.frameId >= 0 && token.frameId < s.count) {
                s.queueWaitNanosByFrame[token.frameId] += Math.max(0, clock.nanoTime() - token.startedNanos);
                s.queueWaitCountsByFrame[token.frameId]++;
            }
        }
    }

    public void recordTraversal(long nanos, int visited, int allocated) {
        Session s = active;
        if (s == null) return;
        int i = s.currentFrame;
        if (i < 0) return;
        s.traversalNanos[i] += Math.max(0, nanos);
        s.traversalRecords[i] += Math.max(0, visited);
        s.traversalAllocations[i] += Math.max(0, allocated);
    }

    public void recordPendingTasks(int retained, int cancelled) {
        Session s = active;
        if (s == null) return;
        int i = s.currentFrame;
        if (i < 0) return;
        s.pendingRetained[i] += Math.max(0, retained);
        s.pendingCancelled[i] += Math.max(0, cancelled);
    }

    public void recordSynchronousBuild(long nanos) {
        Session s = active;
        if (s == null) return;
        int i = s.currentFrame;
        if (i < 0) return;
        s.synchronousNanos[i] += Math.max(0, nanos);
        s.synchronousCounts[i]++;
    }

    public void recordUpload(long nanos) { Session s = active; if (s != null && nanos > 0) s.uploadNanos.addAndGet(nanos); }
    public void recordDraw() { Session s = active; if (s != null) s.draws.incrementAndGet(); }
    public void recordTextureUpload(long bytes) { Session s = active; if (s != null) { s.textureUploadCalls.incrementAndGet(); if (bytes > 0) s.textureBytes.addAndGet(bytes); } }
    public void recordQueueDepth(int builds, int uploads) { Session s = active; if (s != null && s.currentFrame >= 0) { s.currentChunkQueue = Math.max(0, builds); s.currentUploadQueue = Math.max(0, uploads); } }

    private synchronized String finish(Session s, String reason) {
        boolean discardFrame;
        synchronized (s.chunkLock) {
            if (active != s) return lastStatus;
            active = null;
            discardFrame = s.currentFrame >= 0;
            if (discardFrame) {
                s.chunkNanos.addAndGet(-s.chunkNanosByFrame.get(s.currentFrame));
                s.chunkBuildCount.addAndGet(-s.chunkCountsByFrame[s.currentFrame]);
                s.count--;
                s.currentFrame = -1;
            }
            s.stoppedAtNanos = clock.nanoTime();
            s.heapUsedEnd = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
            s.gcCollectionsAtEnd = gcCollections();
            s.gcCollectionTimeAtEnd = gcCollectionTime();
        }
        try {
            if (discardFrame) s.gpu.end();
            s.gpu.poll(s.gpuConsumer);
            writeReport(s, reason);
            lastStatus = "Benchmark saved: " + s.directory;
        } catch (Exception e) {
            lastStatus = "Benchmark stopped; report write failed: " + e.getMessage() + " (partial data: " + s.directory + ")";
        } finally {
            s.gpu.close();
        }
        return lastStatus;
    }

    private static String validateLabel(String label) {
        if (label == null || label.isBlank() || label.length() > 32 || !label.matches("[A-Za-z0-9_-]+"))
            throw new IllegalArgumentException("Label must be 1..32 letters, numbers, _ or -");
        return label;
    }

    private static void writeReport(Session s, String reason) throws IOException {
        Path csv = s.directory.resolve("frames.csv");
        long[] intervals = new long[s.count];
        try (BufferedWriter rows = Files.newBufferedWriter(csv, StandardCharsets.UTF_8)) {
            rows.write("frame,elapsed_ms,frame_ms,work_ms,render_cpu_ms,gpu_ms,draws,chunk_build_ms,upload_cpu_ms,texture_upload_calls,texture_upload_bytes,chunk_queue_depth,upload_queue_depth,heap_used_bytes,traversal_cpu_ms,traversal_records,traversal_allocations,pending_tasks_retained,pending_tasks_cancelled,chunk_queue_wait_ms,chunk_queue_wait_count,synchronous_build_ms,synchronous_build_count\n");
            StringBuilder row = new StringBuilder(192);
            for (int i = 0; i < s.count; i++) {
                long elapsed = Math.max(0, s.frameStart[i] - s.startNanos);
                intervals[i] = s.intervalNanos[i];
                row.setLength(0);
                row.append(i).append(',').append(ms(elapsed)).append(',').append(ms(s.intervalNanos[i])).append(',')
                        .append(ms(s.workNanos[i])).append(',').append(ms(s.renderNanos[i])).append(',');
                if (s.gpuNanos[i] >= 0) row.append(ms(s.gpuNanos[i]));
                row.append(',').append(s.drawCount[i]).append(',').append(ms(s.chunkNanosByFrame.get(i))).append(',').append(ms(s.uploadCpuNanos[i])).append(',')
                        .append(s.textureUploadCallCount[i]).append(',').append(s.textureUploadBytes[i]).append(',').append(s.chunkQueueDepth[i]).append(',').append(s.uploadQueueDepth[i]).append(',').append(s.heapUsedBytes[i]).append(',')
                        .append(ms(s.traversalNanos[i])).append(',').append(s.traversalRecords[i]).append(',').append(s.traversalAllocations[i]).append(',')
                        .append(s.pendingRetained[i]).append(',').append(s.pendingCancelled[i]).append(',')
                        .append(ms(s.queueWaitNanosByFrame[i])).append(',').append(s.queueWaitCountsByFrame[i]).append(',')
                        .append(ms(s.synchronousNanos[i])).append(',').append(s.synchronousCounts[i]).append('\n');
                rows.write(row.toString());
            }
        }
        JsonObject json = new JsonObject();
        json.addProperty("session", s.id); json.addProperty("label", s.label); json.addProperty("stopReason", reason);
        json.addProperty("frames", s.count); json.addProperty("truncated", s.count == s.capacity);
        json.addProperty("durationSeconds", s.durationSeconds);
        json.addProperty("captureDurationMs", ms(Math.max(0, s.stoppedAtNanos - s.startNanos)));
        long frameSpan = s.count == 0 ? 0 : Math.max(0, s.frameEndNanos[s.count - 1] - s.frameStart[0]);
        json.addProperty("frameSpanMs", ms(frameSpan));
        json.addProperty("fpsAverage", averageFps(intervals));
        addPercentile(json, "frameMsP50", intervals, .50); addPercentile(json, "frameMsP95", intervals, .95); addPercentile(json, "frameMsP99", intervals, .99);
        json.addProperty("memoryMaxBytes", Runtime.getRuntime().maxMemory()); json.addProperty("memoryUsedStartBytes", s.heapStart);
        json.addProperty("memoryUsedEndBytes", s.heapUsedEnd);
        json.addProperty("gcCollections", s.gcCollectionsAtEnd - s.gcCollectionsAtStart);
        json.addProperty("gcCollectionTimeMs", s.gcCollectionTimeAtEnd - s.gcCollectionTimeAtStart);
        json.addProperty("javaVersion", System.getProperty("java.version"));
        json.addProperty("osName", System.getProperty("os.name")); json.addProperty("osArch", System.getProperty("os.arch"));
        json.addProperty("availableProcessors", Runtime.getRuntime().availableProcessors());
        json.addProperty("gpuTimingAvailable", s.gpu.isAvailable()); json.addProperty("gpuTimingWarning", s.gpu.warning());
        int gpuSamples = 0; for (int i = 0; i < s.count; i++) if (s.gpuNanos[i] >= 0) gpuSamples++;
        json.addProperty("gpuSamples", gpuSamples); json.addProperty("gpuSamplesMissing", s.count - gpuSamples);
        long sortNanos=0,sortCount=0;
        for(int frame=0;frame<s.count;frame++){sortNanos+=s.sortNanosByFrame.get(frame);sortCount+=s.sortCountsByFrame[frame];}
        json.addProperty("terrainSortCount",sortCount);
        json.addProperty("terrainSortMeanMs",sortCount==0?0:sortNanos/1_000_000.0/sortCount);
        json.addProperty("sampleLimit", s.capacity); json.addProperty("chunkBuildCount", s.chunkBuildCount.get()); json.addProperty("chunkBuildMeanMs", s.chunkBuildCount.get() == 0 ? 0 : s.chunkNanos.get() / 1_000_000.0 / s.chunkBuildCount.get());
        addFrameMetric(json, "traversalCpu", s.traversalNanos, s.count, true);
        addFrameMetric(json, "traversalRecords", s.traversalRecords, s.count, false);
        addFrameMetric(json, "traversalAllocations", s.traversalAllocations, s.count, false);
        addFrameMetric(json, "pendingTasksRetained", s.pendingRetained, s.count, false);
        addFrameMetric(json, "pendingTasksCancelled", s.pendingCancelled, s.count, false);
        long queueWaitCount = sum(s.queueWaitCountsByFrame, s.count);
        long queueWaitNanos = sum(s.queueWaitNanosByFrame, s.count);
        json.addProperty("chunkQueueWaitCount", queueWaitCount);
        json.addProperty("chunkQueueWaitTotalMs", ms(queueWaitNanos));
        json.addProperty("chunkQueueWaitMeanMs", queueWaitCount == 0 ? 0 : ms(queueWaitNanos) / queueWaitCount);
        long synchronousCount = sum(s.synchronousCounts, s.count);
        long synchronousNanos = sum(s.synchronousNanos, s.count);
        json.addProperty("synchronousBuildCount", synchronousCount);
        json.addProperty("synchronousBuildTotalMs", ms(synchronousNanos));
        json.addProperty("synchronousBuildMeanMs", synchronousCount == 0 ? 0 : ms(synchronousNanos) / synchronousCount);
        JsonObject settings = new JsonObject();
        for (String key : new String[]{"vsync", "limitFramerate", "renderDistance", "mipmapLevels", "graphics", "smoothLighting", "guiScale", "fullscreen", "displayWidth", "displayHeight", "gpuVendor", "gpuRenderer", "glVersion", "contextProfile", "windowBackend", "chunkBatching"}) {
            Object value = s.metadata.get(key);
            if (value instanceof String || value instanceof Number || value instanceof Boolean) settings.addProperty(key, String.valueOf(value));
        }
        json.add("graphicsSettings", settings);
        Files.writeString(s.directory.resolve("summary.json"), GSON.toJson(json), StandardCharsets.UTF_8);
    }

    private static long sum(long[] values, int count) {
        long total = 0;
        for (int i = 0; i < count; i++) total += values[i];
        return total;
    }

    private static void addFrameMetric(JsonObject json, String name, long[] values, int count, boolean nanos) {
        long total = sum(values, count);
        if (nanos) json.addProperty(name + "TotalMs", ms(total));
        else json.addProperty(name + "Total", total);
        double mean = count == 0 ? 0 : (nanos ? ms(total) : (double) total) / count;
        json.addProperty(name + (nanos ? "MeanMsPerFrame" : "MeanPerFrame"), mean);
    }

    static double percentileMs(long[] values, double quantile) {
        long[] sorted = java.util.Arrays.stream(values).filter(value -> value > 0).toArray();
        if (sorted.length == 0) return 0;
        java.util.Arrays.sort(sorted);
        return sorted[(int) Math.ceil(quantile * sorted.length) - 1] / 1_000_000.0;
    }
    private static void addPercentile(JsonObject json, String name, long[] values, double quantile) {
        if (java.util.Arrays.stream(values).noneMatch(value -> value > 0)) json.add(name, JsonNull.INSTANCE);
        else json.addProperty(name, percentileMs(values, quantile));
    }
    static double averageFps(long[] intervals) {
        long total = 0; int n = 0;
        for (long value : intervals) if (value > 0) { total += value; n++; }
        return total == 0 ? 0 : n * 1_000_000_000.0 / total;
    }
    private static double ms(long nanos) { return nanos / 1_000_000.0; }
    private static long gcCollectionTime() { long total = 0; for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) if (bean.getCollectionTime() > 0) total += bean.getCollectionTime(); return total; }
    private static long gcCollections() { long total = 0; for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) if (bean.getCollectionCount() > 0) total += bean.getCollectionCount(); return total; }

    public static final class ChunkBuildToken {
        private final Session session; private final int frameId; private final long startedNanos;
        private ChunkBuildToken(Session session, int frameId, long startedNanos) { this.session = session; this.frameId = frameId; this.startedNanos = startedNanos; }
    }
    @FunctionalInterface interface NanoClock { long nanoTime(); }
    @FunctionalInterface interface GpuFactory { GpuTiming create(); }
    interface GpuTiming {
        void begin(long frameId);
        void end();
        void poll(SampleConsumer callback);
        void close();
        boolean isAvailable();
        String warning();
    }
    @FunctionalInterface interface SampleConsumer extends GpuTimer.SampleConsumer { }

    private static final class Session {
        final String id, label; final int durationSeconds, capacity; final long startNanos, durationNanos, heapStart, gcCollectionsAtStart; final Path directory; final GpuTiming gpu; final Map<String,Object> metadata;
        final long[] frameStart, frameEndNanos, intervalNanos, workNanos, renderNanos, gpuNanos, drawCount, uploadCpuNanos, textureUploadBytes, textureUploadCallCount, chunkQueueDepth, uploadQueueDepth, heapUsedBytes;
        final AtomicLong draws = new AtomicLong(), uploadNanos = new AtomicLong(), textureBytes = new AtomicLong(), textureUploadCalls = new AtomicLong(), chunkBuildCount = new AtomicLong(), chunkNanos = new AtomicLong();
        final AtomicLongArray chunkNanosByFrame;
        final AtomicLongArray sortNanosByFrame;
        final int[] sortCountsByFrame;
        final long[] chunkCountsByFrame;
        final long[] traversalNanos, traversalRecords, traversalAllocations, pendingRetained, pendingCancelled;
        final long[] queueWaitNanosByFrame, queueWaitCountsByFrame, synchronousNanos, synchronousCounts;
        final Object chunkLock = new Object();
        final SampleConsumer gpuConsumer;
        final long gcCollectionTimeAtStart;
        volatile long stoppedAtNanos, heapUsedEnd, gcCollectionsAtEnd, gcCollectionTimeAtEnd;
        volatile int currentChunkQueue, currentUploadQueue;
        volatile int count, currentFrame = -1; long previousFrameStart, workStart, renderStart;
        Session(String id, String label, int seconds, long start, Path directory, GpuTiming gpu, Map<String,Object> metadata) {
            this.id=id; this.label=label; durationSeconds=seconds; startNanos=start; durationNanos=seconds*1_000_000_000L; this.directory=directory; this.gpu=gpu;
            capacity=Math.min(MAX_FRAMES, seconds*2000); frameStart=new long[capacity]; frameEndNanos=new long[capacity]; intervalNanos=new long[capacity]; workNanos=new long[capacity]; renderNanos=new long[capacity]; gpuNanos=new long[capacity]; drawCount=new long[capacity]; uploadCpuNanos=new long[capacity]; textureUploadBytes=new long[capacity]; textureUploadCallCount=new long[capacity]; chunkQueueDepth=new long[capacity]; uploadQueueDepth=new long[capacity]; heapUsedBytes=new long[capacity];
            java.util.Arrays.fill(gpuNanos, -1);
            java.util.Arrays.fill(workNanos, -1);
            chunkNanosByFrame = new AtomicLongArray(capacity);
            sortNanosByFrame=new AtomicLongArray(capacity);sortCountsByFrame=new int[capacity];
            chunkCountsByFrame = new long[capacity];
            traversalNanos = new long[capacity]; traversalRecords = new long[capacity]; traversalAllocations = new long[capacity];
            pendingRetained = new long[capacity]; pendingCancelled = new long[capacity];
            queueWaitNanosByFrame = new long[capacity]; queueWaitCountsByFrame = new long[capacity];
            synchronousNanos = new long[capacity]; synchronousCounts = new long[capacity];
            gpuConsumer = (frameId, elapsedNanos) -> { if (frameId >= 0 && frameId < capacity && frameId < count) gpuNanos[(int)frameId] = elapsedNanos; };
            this.metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
            heapStart=Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory(); gcCollectionsAtStart=gcCollections(); gcCollectionTimeAtStart=gcCollectionTime();
        }
        synchronized int reserveFrame(long time) { if (count >= capacity) return -1; return count++; }
    }
}
