package myau.benchmark;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class GpuTimerTest {
    @Test public void pendingResultsNeverBlockAndFullRingSkipsOnlyTiming() {
        FakeQueries driver = new FakeQueries();
        GpuTimer timer = new GpuTimer(driver, 2);
        List<Long> frames = new ArrayList<>();
        timer.begin(10); timer.end();
        timer.begin(11); timer.end();
        timer.poll((frame, elapsed) -> frames.add(frame));
        assertEquals(0, driver.reads);
        timer.begin(12); timer.end();
        assertEquals(2, driver.begins);
        driver.available.add(1);
        timer.poll((frame, elapsed) -> { assertEquals(100, elapsed); frames.add(frame); });
        assertEquals(List.of(10L), frames);
        timer.begin(13); timer.end();
        driver.available.add(2);
        timer.poll((frame, elapsed) -> frames.add(frame));
        assertEquals(List.of(10L, 11L, 13L), frames);
        assertTrue(timer.status().contains("skipped=1"));
        timer.close(); timer.close();
        assertEquals(Set.of(1, 2), driver.deleted);
    }

    @Test public void unavailableAndForeignQueryLeaveRenderingAlone() {
        GpuTimer absent = new GpuTimer(null, 2);
        absent.begin(1); absent.end(); absent.poll((id, ns) -> fail()); absent.close();
        assertFalse(absent.isAvailable());
        FakeQueries driver = new FakeQueries();
        driver.foreign = true;
        GpuTimer timer = new GpuTimer(driver, 2);
        timer.begin(2); timer.end();
        assertEquals(0, driver.begins);
        assertEquals(0, driver.ends);
        timer.close();
    }

    @Test public void shutdownClosesActiveQueryAndFailuresDisableFutureSampling() {
        FakeQueries driver = new FakeQueries();
        GpuTimer timer = new GpuTimer(driver, 2);
        timer.begin(5); timer.close();
        assertEquals(1, driver.ends);
        assertEquals(2, driver.deleted.size());
        driver = new FakeQueries();
        timer = new GpuTimer(driver, 2);
        timer.begin(1); timer.end();
        driver.fail = true;
        timer.poll((id, ns) -> fail());
        assertFalse(timer.isAvailable());
        assertEquals(2, driver.deleted.size());
    }

    private static final class FakeQueries implements GpuTimer.Queries {
        int ids, begins, ends, reads;
        boolean foreign, fail;
        final Set<Integer> available = new HashSet<>();
        final Set<Integer> deleted = new HashSet<>();
        public int create() { return ++ids; }
        public boolean busy() { return foreign; }
        public void begin(int id) { begins++; }
        public void end() { ends++; }
        public boolean ready(int id) { if (fail) throw new IllegalStateException(); return available.contains(id); }
        public long result(int id) { assertTrue(available.contains(id)); reads++; return 100; }
        public void delete(int id) { assertTrue(deleted.add(id)); }
    }
}
