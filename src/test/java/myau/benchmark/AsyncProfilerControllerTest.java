package myau.benchmark;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;

public final class AsyncProfilerControllerTest {
    @Test public void idleStatusDoesNotLoadOptionalProfiler() {
        AsyncProfilerController controller = new AsyncProfilerController(new FakeProfiler());
        try {
            assertEquals("Async-profiler idle.", controller.status());
            assertEquals("No Myaulex profile is active.", controller.stop().join());
        } finally { controller.close(); }
    }

    @Test public void rejectsUnboundedOrUnknownRequestsBeforeNativeLoad() {
        AsyncProfilerController controller = new AsyncProfilerController(new FakeProfiler());
        try {
            try { controller.start("native", 10, Files.createTempDirectory("profiler-test")); fail("unknown mode must fail"); }
            catch (IllegalArgumentException expected) { }
            try { controller.start("cpu", 301, Files.createTempDirectory("profiler-test")); fail("duration must be capped"); }
            catch (IllegalArgumentException expected) { }
            assertEquals("Async-profiler idle.", controller.status());
        } catch (Exception e) { throw new AssertionError(e); }
        finally { controller.close(); }
    }

    @Test public void oldTimerCannotStopRestartedRecording() throws Exception {
        FakeProfiler fake = new FakeProfiler();
        AsyncProfilerController controller = new AsyncProfilerController(fake);
        Path gameDirectory = Files.createTempDirectory("profiler-test");
        try {
            controller.start("wall", 1, gameDirectory).get();
            controller.stop().get();
            assertEquals(1, fake.stops.get());
            controller.start("cpu", 3, gameDirectory).get();
            Thread.sleep(1200);
            assertTrue(controller.status().contains("running"));
            assertEquals(1, fake.stops.get());
            assertTrue(Files.isDirectory(gameDirectory.resolve("benchmarks")));
        } finally { controller.close(); }
    }

    @Test public void stopFailureRetainsOwnershipUntilRetrySucceeds() throws Exception {
        FakeProfiler fake = new FakeProfiler();
        AsyncProfilerController controller = new AsyncProfilerController(fake);
        Path gameDirectory = Files.createTempDirectory("profiler-test");
        try {
            controller.start("cpu", 20, gameDirectory).get();
            fake.failStop = true;
            assertTrue(controller.stop().get().contains("retry stop"));
            assertTrue(controller.status().contains("retry stop"));
            try { controller.start("wall", 2, gameDirectory); fail("must not start while old profile may still run"); }
            catch (IllegalStateException expected) { }
            fake.failStop = false;
            assertTrue(controller.stop().get().contains("Profile stopped"));
            assertEquals(2, fake.stops.get());
        } finally { controller.close(); }
    }

    @Test public void cpuUsesVerifiedProcessTimerBackend() throws Exception {
        FakeProfiler fake = new FakeProfiler();
        try (AsyncProfilerController controller = new AsyncProfilerController(fake)) {
            String result = controller.start("cpu", 2, Files.createTempDirectory("profiler-backend")).get();
            assertTrue(result.contains("cpu via itimer"));
            assertTrue(fake.lastCommand.startsWith("start,jfr,event=itimer,file="));
        }
    }

    private static final class FakeProfiler implements AsyncProfilerController.ProfilerAccess {
        final AtomicInteger starts = new AtomicInteger();
        final AtomicInteger stops = new AtomicInteger();
        volatile boolean failStop;
        volatile String lastCommand;
        public Object getInstance() { return this; }
        public void execute(Object api, String command) {
            lastCommand = command;
            if (command.startsWith("start,")) starts.incrementAndGet();
            else if (command.equals("stop")) {
                stops.incrementAndGet();
                if (failStop) throw new IllegalStateException("fake failure");
            }
        }
    }
}
