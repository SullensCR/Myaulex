package myau.benchmark;

import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.Assert.*;

public class BenchmarkRecorderTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void recordsBoundedFramesAndReportsPercentilesAndWhitelistedMetadata() throws Exception {
        FakeClock clock = new FakeClock();
        BenchmarkRecorder recorder = new BenchmarkRecorder(clock, FakeGpu::new);
        recorder.start(temp.getRoot(), 1, "scene", Map.of("vsync", true, "password", "never-write", "glVersion", "4.6", "contextProfile", "core", "windowBackend", "wayland", "chunkBatching", "regions"));
        assertTrue(recorder.isRecording());
        clock.add(10_000_000L);
        recorder.frameStart();
        recorder.recordDraw(); recorder.recordTextureUpload(64); recorder.recordUpload(3_000_000);
        clock.add(2_000_000L); recorder.frameWorkEnd();
        clock.add(4_000_000L); recorder.renderStart(); clock.add(5_000_000L); recorder.renderEnd(); recorder.frameEnd();
        clock.add(16_000_000L); recorder.frameStart(); recorder.frameEnd();
        String status = recorder.stop("test");
        assertFalse(recorder.isRecording());
        Path dir = Path.of(status.substring(status.indexOf(':') + 2));
        String csv = Files.readString(dir.resolve("frames.csv"));
        String summary = Files.readString(dir.resolve("summary.json"));
        assertTrue(csv.contains("render_cpu_ms"));
        assertTrue(csv.contains("3.0,1,64"));
        assertTrue(summary.contains("\"gpuSamplesMissing\": 2"));
        assertTrue(summary.contains("\"vsync\": \"true\""));
        assertFalse(summary.contains("password"));
        assertTrue(summary.contains("\"glVersion\": \"4.6\""));
        assertTrue(summary.contains("\"contextProfile\": \"core\""));
        assertTrue(summary.contains("\"windowBackend\": \"wayland\""));
        assertTrue(summary.contains("\"chunkBatching\": \"regions\""));
        assertTrue(summary.contains("\"frameMsP50\""));
        assertTrue(summary.contains("\"captureDurationMs\": 37.0"));
        assertTrue(summary.contains("\"frameSpanMs\": 27.0"));
    }

    @Test public void rejectsInvalidInputsAndIgnoresChunkTokensFromEarlierSessions() throws Exception {
        FakeClock clock = new FakeClock();
        BenchmarkRecorder recorder = new BenchmarkRecorder(clock, FakeGpu::new);
        try { recorder.start(temp.getRoot(), 0, "bad"); fail(); } catch (IllegalArgumentException expected) { }
        try { recorder.start(temp.getRoot(), 1, "../bad"); fail(); } catch (IllegalArgumentException expected) { }
        recorder.start(temp.getRoot(), 1, "one");
        BenchmarkRecorder.ChunkBuildToken old = recorder.chunkBuildStart();
        recorder.stop("first");
        recorder.start(temp.getRoot(), 1, "two");
        recorder.chunkBuildEnd(old);
        clock.add(10_000_000L); recorder.frameStart(); recorder.frameEnd();
        String status = recorder.stop("second");
        Path dir = Path.of(status.substring(status.indexOf(':') + 2));
        assertTrue(Files.readString(dir.resolve("frames.csv")).contains(",0.0,"));
    }


    @Test public void stopSnapshotsMetricsBeforeGpuDrainAndRejectsLateChunkCompletion() throws Exception {
        FakeClock clock = new FakeClock();
        FakeGpu gpu = new FakeGpu();
        BenchmarkRecorder recorder = new BenchmarkRecorder(clock, () -> gpu);
        recorder.start(temp.getRoot(), 1, "snapshot");
        clock.add(1_000_000L);
        recorder.frameStart();
        BenchmarkRecorder.ChunkBuildToken token = recorder.chunkBuildStart();
        clock.add(2_000_000L);
        recorder.frameEnd();
        gpu.onPoll = () -> { recorder.chunkBuildEnd(token); clock.add(500_000_000L); };

        String status = recorder.stop("test");
        Path dir = Path.of(status.substring(status.indexOf(':') + 2));
        String summary = Files.readString(dir.resolve("summary.json"));
        String csv = Files.readString(dir.resolve("frames.csv"));
        assertTrue(summary.contains("\"captureDurationMs\": 3.0"));
        assertTrue(summary.contains("\"frameSpanMs\": 2.0"));
        assertTrue(summary.contains("\"chunkBuildCount\": 0"));
        assertTrue(csv.contains(",0.0,"));
    }

    @Test public void stoppingMidFrameDropsThatIncompleteSample() throws Exception {
        FakeClock clock = new FakeClock();
        BenchmarkRecorder recorder = new BenchmarkRecorder(clock, FakeGpu::new);
        recorder.start(temp.getRoot(), 1, "partial");
        clock.add(1_000_000L);
        recorder.frameStart();
        String status = recorder.stop("interrupted");
        Path dir = Path.of(status.substring(status.indexOf(':') + 2));
        String csv = Files.readString(dir.resolve("frames.csv"));
        String summary = Files.readString(dir.resolve("summary.json"));
        assertEquals(1, csv.lines().count());
        assertTrue(summary.contains("\"frames\": 0"));
    }

    @Test public void discardedFramesDoNotLeakChunkTotalsOrTextureCalls() throws Exception {
        FakeClock clock = new FakeClock();
        BenchmarkRecorder recorder = new BenchmarkRecorder(clock, FakeGpu::new);
        recorder.start(temp.getRoot(), 1, "counter-ownership");
        recorder.recordTextureUpload(4096); // Started during the previous, unrecorded game frame.
        clock.add(1_000_000);
        recorder.frameStart();
        BenchmarkRecorder.ChunkBuildToken complete = recorder.chunkBuildStart();
        clock.add(2_000_000);
        recorder.chunkBuildEnd(complete);
        recorder.recordTextureUpload(64);
        recorder.frameEnd();
        recorder.frameStart();
        BenchmarkRecorder.ChunkBuildToken partial = recorder.chunkBuildStart();
        clock.add(9_000_000);
        recorder.chunkBuildEnd(partial);
        String status = recorder.stop("test");
        Path dir = Path.of(status.substring(status.indexOf(':') + 2));
        com.google.gson.JsonObject summary = new com.google.gson.JsonParser()
                .parse(Files.readString(dir.resolve("summary.json"))).getAsJsonObject();
        assertEquals(1, summary.get("frames").getAsInt());
        assertEquals(1, summary.get("chunkBuildCount").getAsInt());
        assertEquals(2, summary.get("chunkBuildMeanMs").getAsDouble(), 0.001);
        String[] row = Files.readAllLines(dir.resolve("frames.csv")).get(1).split(",");
        assertEquals("1", row[9]);
        assertEquals("64", row[10]);
    }

    @Test public void schedulingAndTraversalMetricsKeepFrameOwnershipAndAppendCsvColumns() throws Exception {
        FakeClock clock = new FakeClock();
        BenchmarkRecorder recorder = new BenchmarkRecorder(clock, FakeGpu::new);
        assertNull(recorder.chunkQueueStart());
        recorder.start(temp.getRoot(), 1, "scheduling");
        assertNull(recorder.chunkQueueStart());
        clock.add(1_000_000);
        recorder.frameStart();
        BenchmarkRecorder.ChunkBuildToken queue = recorder.chunkQueueStart();
        clock.add(2_000_000);
        recorder.chunkQueueEnd(queue);
        recorder.recordTraversal(1_000_000, 9, 3);
        recorder.recordTraversal(2_000_000, 5, 5);
        recorder.recordPendingTasks(4, 1);
        recorder.recordPendingTasks(2, 2);
        recorder.recordSynchronousBuild(4_000_000);
        recorder.recordSynchronousBuild(6_000_000);
        BenchmarkRecorder.ChunkBuildToken spanningFrames = recorder.chunkQueueStart();
        recorder.frameEnd();
        assertNull(recorder.chunkQueueStart());
        recorder.recordTraversal(99_000_000, 99, 99);
        recorder.recordPendingTasks(99, 99);
        recorder.recordSynchronousBuild(99_000_000);
        clock.add(1_000_000);
        recorder.frameStart();
        clock.add(3_000_000);
        recorder.chunkQueueEnd(spanningFrames);
        recorder.recordTraversal(2_000_000, 10, 0);
        recorder.recordSynchronousBuild(8_000_000);
        recorder.frameEnd();
        Path dir = reportDirectory(recorder.stop("test"));
        com.google.gson.JsonObject summary = summary(dir);
        assertEquals(5, summary.get("traversalCpuTotalMs").getAsDouble(), 0.001);
        assertEquals(2.5, summary.get("traversalCpuMeanMsPerFrame").getAsDouble(), 0.001);
        assertEquals(24, summary.get("traversalRecordsTotal").getAsInt());
        assertEquals(12, summary.get("traversalRecordsMeanPerFrame").getAsDouble(), 0.001);
        assertEquals(8, summary.get("traversalAllocationsTotal").getAsInt());
        assertEquals(6, summary.get("pendingTasksRetainedTotal").getAsInt());
        assertEquals(3, summary.get("pendingTasksCancelledTotal").getAsInt());
        assertEquals(2, summary.get("chunkQueueWaitCount").getAsInt());
        assertEquals(6, summary.get("chunkQueueWaitTotalMs").getAsDouble(), 0.001);
        assertEquals(3, summary.get("chunkQueueWaitMeanMs").getAsDouble(), 0.001);
        assertEquals(3, summary.get("synchronousBuildCount").getAsInt());
        assertEquals(18, summary.get("synchronousBuildTotalMs").getAsDouble(), 0.001);
        assertEquals(6, summary.get("synchronousBuildMeanMs").getAsDouble(), 0.001);
        java.util.List<String> rows = Files.readAllLines(dir.resolve("frames.csv"));
        assertTrue(rows.get(0).endsWith("heap_used_bytes,traversal_cpu_ms,traversal_records,traversal_allocations,pending_tasks_retained,pending_tasks_cancelled,chunk_queue_wait_ms,chunk_queue_wait_count,synchronous_build_ms,synchronous_build_count"));
        assertTrue(rows.get(1).endsWith(",3.0,14,8,6,3,6.0,2,10.0,2"));
        assertTrue(rows.get(2).endsWith(",2.0,10,0,0,0,0.0,0,8.0,1"));
    }

    @Test public void discardedFramesAndStaleQueueTokensCannotLeakSchedulingMetrics() throws Exception {
        FakeClock clock = new FakeClock();
        BenchmarkRecorder recorder = new BenchmarkRecorder(clock, FakeGpu::new);
        recorder.start(temp.getRoot(), 1, "partial-scheduling");
        recorder.frameStart();
        recorder.recordTraversal(2_000_000, 8, 4);
        recorder.recordPendingTasks(3, 1);
        recorder.recordSynchronousBuild(5_000_000);
        BenchmarkRecorder.ChunkBuildToken valid = recorder.chunkQueueStart();
        clock.add(4_000_000);
        recorder.chunkQueueEnd(valid);
        recorder.frameEnd();
        recorder.frameStart();
        recorder.recordTraversal(99_000_000, 99, 99);
        recorder.recordPendingTasks(99, 99);
        recorder.recordSynchronousBuild(99_000_000);
        BenchmarkRecorder.ChunkBuildToken discarded = recorder.chunkQueueStart();
        clock.add(99_000_000);
        recorder.chunkQueueEnd(discarded);
        Path first = reportDirectory(recorder.stop("partial"));
        recorder.chunkQueueEnd(discarded);
        com.google.gson.JsonObject kept = summary(first);
        assertEquals(1, kept.get("frames").getAsInt());
        assertEquals(2, kept.get("traversalCpuTotalMs").getAsDouble(), 0.001);
        assertEquals(8, kept.get("traversalRecordsTotal").getAsInt());
        assertEquals(4, kept.get("traversalAllocationsTotal").getAsInt());
        assertEquals(3, kept.get("pendingTasksRetainedTotal").getAsInt());
        assertEquals(1, kept.get("pendingTasksCancelledTotal").getAsInt());
        assertEquals(1, kept.get("chunkQueueWaitCount").getAsInt());
        assertEquals(4, kept.get("chunkQueueWaitTotalMs").getAsDouble(), 0.001);
        assertEquals(1, kept.get("synchronousBuildCount").getAsInt());
        assertEquals(5, kept.get("synchronousBuildTotalMs").getAsDouble(), 0.001);
        recorder.start(temp.getRoot(), 1, "fresh-scheduling");
        recorder.frameStart();
        recorder.chunkQueueEnd(valid);
        recorder.chunkQueueEnd(discarded);
        recorder.frameEnd();
        com.google.gson.JsonObject fresh = summary(reportDirectory(recorder.stop("fresh")));
        assertEquals(0, fresh.get("chunkQueueWaitCount").getAsInt());
        assertEquals(0, fresh.get("chunkQueueWaitTotalMs").getAsDouble(), 0.001);
    }

    @Test public void workerQueueCompletionsSerializeWithoutLosingRenderThreadCounters() throws Exception {
        FakeClock clock = new FakeClock();
        BenchmarkRecorder recorder = new BenchmarkRecorder(clock, FakeGpu::new);
        recorder.start(temp.getRoot(), 1, "queue-workers");
        recorder.frameStart();
        BenchmarkRecorder.ChunkBuildToken[] tokens = new BenchmarkRecorder.ChunkBuildToken[64];
        for (int i = 0; i < tokens.length; i++) tokens[i] = recorder.chunkQueueStart();
        clock.add(1_000_000);
        Thread first = new Thread(() -> { for (int i = 0; i < 32; i++) recorder.chunkQueueEnd(tokens[i]); });
        Thread second = new Thread(() -> { for (int i = 32; i < 64; i++) recorder.chunkQueueEnd(tokens[i]); });
        first.start();
        second.start();
        for (int i = 0; i < 64; i++) {
            recorder.recordTraversal(1_000, 1, 0);
            recorder.recordPendingTasks(1, 0);
            recorder.recordSynchronousBuild(1_000);
        }
        first.join();
        second.join();
        recorder.frameEnd();
        com.google.gson.JsonObject result = summary(reportDirectory(recorder.stop("test")));
        assertEquals(64, result.get("chunkQueueWaitCount").getAsInt());
        assertEquals(64, result.get("chunkQueueWaitTotalMs").getAsDouble(), 0.001);
        assertEquals(64, result.get("traversalRecordsTotal").getAsInt());
        assertEquals(0, result.get("traversalAllocationsTotal").getAsInt());
        assertEquals(64, result.get("pendingTasksRetainedTotal").getAsInt());
        assertEquals(64, result.get("synchronousBuildCount").getAsInt());
    }

    @Test public void terrainSortTimingRejectsPreviousSessionsAndDropsPartialFrames() throws Exception {
        FakeClock clock=new FakeClock();var recorder=new BenchmarkRecorder(clock,FakeGpu::new);
        recorder.start(temp.getRoot(),1,"sort-one");recorder.frameStart();var old=recorder.chunkQueueStart();recorder.frameEnd();recorder.stop("replace");
        recorder.start(temp.getRoot(),1,"sort-two");recorder.frameStart();
        recorder.chunkSortEnd(old);var current=recorder.chunkBuildStart(recorder.chunkQueueStart());clock.add(2_000_000);recorder.chunkSortEnd(current);recorder.frameEnd();
        recorder.frameStart();current=recorder.chunkBuildStart(recorder.chunkQueueStart());clock.add(8_000_000);recorder.chunkSortEnd(current);
        String status=recorder.stop("partial");var directory=Path.of(status.substring(status.indexOf(':')+2));
        var json=com.google.gson.JsonParser.parseString(Files.readString(directory.resolve("summary.json"))).getAsJsonObject();
        assertEquals(1,json.get("terrainSortCount").getAsInt());assertEquals(2,json.get("terrainSortMeanMs").getAsDouble(),.001);
    }
    @Test public void queuedBuildCannotStartInReplacementSession() throws Exception {
        FakeClock clock=new FakeClock();var recorder=new BenchmarkRecorder(clock,FakeGpu::new);
        assertNull(recorder.chunkBuildStart(null));
        recorder.start(temp.getRoot(),1,"enqueue-one");recorder.frameStart();
        var enqueue=recorder.chunkQueueStart();assertNotNull(recorder.chunkBuildStart(enqueue));
        recorder.frameEnd();recorder.stop("replace");
        recorder.start(temp.getRoot(),1,"enqueue-two");recorder.frameStart();
        assertNull(recorder.chunkBuildStart(enqueue));recorder.frameEnd();recorder.stop("done");
    }

    @Test public void queueCompletionDuringStopDrainIsRejected() throws Exception {
        FakeClock clock = new FakeClock();
        FakeGpu gpu = new FakeGpu();
        BenchmarkRecorder recorder = new BenchmarkRecorder(clock, () -> gpu);
        recorder.start(temp.getRoot(), 1, "queue-stop");
        recorder.frameStart();
        BenchmarkRecorder.ChunkBuildToken queue = recorder.chunkQueueStart();
        recorder.frameEnd();
        gpu.onPoll = () -> { clock.add(9_000_000); recorder.chunkQueueEnd(queue); };
        com.google.gson.JsonObject result = summary(reportDirectory(recorder.stop("test")));
        assertEquals(0, result.get("chunkQueueWaitCount").getAsInt());
    }

    private static Path reportDirectory(String status) {
        assertTrue(status, status.startsWith("Benchmark saved: "));
        return Path.of(status.substring("Benchmark saved: ".length()));
    }

    private static com.google.gson.JsonObject summary(Path directory) throws Exception {
        return new com.google.gson.JsonParser().parse(Files.readString(directory.resolve("summary.json"))).getAsJsonObject();
    }

    @Test public void percentileAndFpsIgnoreFirstFrameWithoutAnInterval() {
        assertEquals(2.0, BenchmarkRecorder.percentileMs(new long[]{1_000_000, 2_000_000, 9_000_000}, .50), .001);
        assertEquals(100.0, BenchmarkRecorder.averageFps(new long[]{0, 10_000_000}), .001);
    }

    private static final class FakeClock implements BenchmarkRecorder.NanoClock {
        long now;
        public long nanoTime() { return now; }
        void add(long nanos) { now += nanos; }
    }
    private static final class FakeGpu implements BenchmarkRecorder.GpuTiming {
        Runnable onPoll;
        public void begin(long frameId) { }
        public void end() { }
        public void poll(BenchmarkRecorder.SampleConsumer callback) { if (onPoll != null) onPoll.run(); }
        public void close() { }
        public boolean isAvailable() { return false; }
        public String warning() { return "unavailable in test"; }
    }
}
