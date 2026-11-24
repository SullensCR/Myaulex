package myau.benchmark;

import org.lwjgl.opengl.ARBTimerQuery;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL;

/** Render-thread timer. Unready results stay queued; a full queue skips timing, never rendering. */
public final class GpuTimer implements AutoCloseable {
    public interface SampleConsumer { void accept(long frameId, long elapsedNanos); }

    interface Queries {
        int create();
        boolean busy();
        void begin(int id);
        void end();
        boolean ready(int id);
        long result(int id);
        void delete(int id);
    }

    private final Queries queries;
    private final int[] ids;
    private final long[] frames;
    private int head;
    private int pending;
    private int active = -1;
    private long skipped;
    private boolean closed;
    private String failure;

    public GpuTimer() { this(driver(), 16); }

    GpuTimer(Queries queries, int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("GPU query capacity must be positive");
        this.queries = queries;
        ids = new int[capacity];
        frames = new long[capacity];
        if (queries == null) {
            failure = "OpenGL timer queries unavailable";
            return;
        }
        try {
            for (int i = 0; i < capacity; i++) ids[i] = queries.create();
        } catch (RuntimeException | LinkageError exception) {
            failure = "GPU query allocation failed";
            close();
        }
    }

    public boolean isAvailable() { return queries != null && failure == null && !closed; }

    public String status() {
        return (failure == null ? "available" : "unavailable: " + failure)
                + "; skipped=" + skipped + "; pending=" + pending + (closed ? "; closed" : "");
    }

    public void begin(long frameId) {
        if (!isAvailable()) return;
        if (active >= 0) throw new IllegalStateException("GPU interval already active");
        try {
            if (pending == ids.length || queries.busy()) {
                skipped++;
                return;
            }
            int slot = (head + pending) % ids.length;
            queries.begin(ids[slot]);
            active = slot;
            frames[slot] = frameId;
        } catch (RuntimeException | LinkageError exception) {
            disable("GPU interval could not start");
        }
    }

    public void end() {
        if (active < 0) return;
        try {
            queries.end();
            pending++;
        } catch (RuntimeException | LinkageError exception) {
            failure = "GPU interval could not end";
        } finally {
            active = -1;
        }
        if (failure != null) close();
    }

    public void poll(SampleConsumer consumer) {
        if (!isAvailable()) return;
        try {
            while (pending > 0 && queries.ready(ids[head])) {
                long result = queries.result(ids[head]);
                long frame = frames[head];
                head = (head + 1) % ids.length;
                pending--;
                if (result >= 0) consumer.accept(frame, result);
                else skipped++;
            }
        } catch (RuntimeException | LinkageError exception) {
            disable("GPU results unavailable");
        }
    }

    private void disable(String reason) {
        failure = reason;
        close();
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        if (queries == null) return;
        if (active >= 0) {
            try { queries.end(); } catch (RuntimeException | LinkageError ignored) { }
            active = -1;
        }
        for (int id : ids) {
            if (id != 0) {
                try { queries.delete(id); } catch (RuntimeException | LinkageError ignored) { }
            }
        }
    }

    private static Queries driver() {
        try {
            GLCapabilities capabilities = GL.getCapabilities();
            if (!capabilities.OpenGL15 || !(capabilities.OpenGL33 || capabilities.GL_ARB_timer_query)) return null;
            if (GL15.glGetQueryi(ARBTimerQuery.GL_TIME_ELAPSED, GL15.GL_QUERY_COUNTER_BITS) == 0) return null;
        } catch (RuntimeException | LinkageError exception) {
            return null;
        }
        return new Queries() {
            public int create() { return GL15.glGenQueries(); }
            public boolean busy() { return GL15.glGetQueryi(ARBTimerQuery.GL_TIME_ELAPSED, GL15.GL_CURRENT_QUERY) != 0; }
            public void begin(int id) { GL15.glBeginQuery(ARBTimerQuery.GL_TIME_ELAPSED, id); }
            public void end() { GL15.glEndQuery(ARBTimerQuery.GL_TIME_ELAPSED); }
            public boolean ready(int id) { return GL15.glGetQueryObjecti(id, GL15.GL_QUERY_RESULT_AVAILABLE) != 0; }
            public long result(int id) { return ARBTimerQuery.glGetQueryObjectui64(id, GL15.GL_QUERY_RESULT); }
            public void delete(int id) { GL15.glDeleteQueries(id); }
        };
    }
}
