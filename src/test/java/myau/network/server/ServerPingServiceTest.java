package myau.network.server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.network.OldServerPinger;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

public class ServerPingServiceTest {
    private ServerPingService service;

    @After public void close() {
        if (this.service != null) this.service.close();
    }

    @Test public void queueSerializesStartsAndCoalescesDuplicateRequests() throws Exception {
        FakePinger pinger = new FakePinger(1);
        this.service = new ServerPingService(pinger);
        ServerData first = new ServerData("First", "a.example", false);
        ServerData second = new ServerData("Second", "b.example", false);

        this.service.ping(first);
        this.service.ping(second);
        this.service.ping(first);
        assertEquals("a.example", pinger.started.poll(2, TimeUnit.SECONDS));
        assertEquals("only the queued head may start while it is in flight", 1, pinger.calls());

        pinger.release();
        assertEquals("a.example", pinger.finished.poll(2, TimeUnit.SECONDS));
        assertEquals("b.example", pinger.finished.poll(2, TimeUnit.SECONDS));
        this.service.tick();

        assertEquals(List.of("a.example", "b.example"), new ArrayList<>(pinger.order));
        assertNotNull(this.service.cached("a.example"));
        assertNotNull(this.service.cached("b.example"));
    }

    @Test public void refreshKeepsTheCachedResultUntilTheReplacementCompletes() throws Exception {
        FakePinger pinger = new FakePinger(2);
        this.service = new ServerPingService(pinger);
        ServerData entry = new ServerData("Cached", "c.example", false);

        this.service.ping(entry);
        assertEquals("c.example", pinger.started.poll(2, TimeUnit.SECONDS));
        assertEquals("c.example", pinger.finished.poll(2, TimeUnit.SECONDS));
        this.service.tick();

        ServerData reopened = new ServerData("Cached", "c.example", false);
        assertTrue(this.service.apply(reopened));
        assertEquals(12L, reopened.pingToServer);
        assertEquals("MOTD c.example", reopened.serverMOTD);

        pinger.latency = 99L;
        this.service.ping(entry);
        assertEquals("c.example", pinger.started.poll(2, TimeUnit.SECONDS));

        ServerData whileRefreshing = new ServerData("Cached", "c.example", false);
        assertTrue(this.service.apply(whileRefreshing));
        assertEquals("the refresh must not flush the previous result", 12L, whileRefreshing.pingToServer);

        pinger.release();
        assertEquals("c.example", pinger.finished.poll(2, TimeUnit.SECONDS));
        this.service.tick();

        ServerData replaced = new ServerData("Cached", "c.example", false);
        assertTrue(this.service.apply(replaced));
        assertEquals(99L, replaced.pingToServer);
    }

    @Test public void negativeFinalStatusIsCachedAsOffline() throws Exception {
        FakePinger pinger = new FakePinger(0);
        pinger.latency = -1L;
        this.service = new ServerPingService(pinger);
        ServerData entry = new ServerData("Offline", "e.example", false);

        this.service.ping(entry);
        assertEquals("e.example", pinger.finished.poll(2, TimeUnit.SECONDS));
        this.service.tick();

        ServerData applied = new ServerData("Offline", "e.example", false);
        assertTrue(this.service.apply(applied));
        assertEquals(-2L, applied.pingToServer);
        assertTrue(applied.serverMOTD.contains("Can't connect to server."));
    }

    @Test public void closeDropsTheInMemoryCache() throws Exception {
        FakePinger pinger = new FakePinger(0);
        this.service = new ServerPingService(pinger);
        ServerData server = new ServerData("Cached", "d.example", false);

        this.service.ping(server);
        assertEquals("d.example", pinger.finished.poll(2, TimeUnit.SECONDS));
        this.service.tick();
        assertNotNull(this.service.cached("d.example"));

        this.service.close();
        assertNull(this.service.cached("d.example"));
    }

    private static final class FakePinger implements ServerPingService.Pinger {
        final List<String> order = Collections.synchronizedList(new ArrayList<>());
        final BlockingQueue<String> started = new LinkedBlockingQueue<>();
        final BlockingQueue<String> finished = new LinkedBlockingQueue<>();
        private final CountDownLatch gate = new CountDownLatch(1);
        private final int blockCall;
        private int calls;
        volatile long latency = 12L;

        FakePinger(int blockCall) { this.blockCall = blockCall; }

        synchronized int calls() { return this.calls; }

        void release() { this.gate.countDown(); }

        @Override public void ping(ServerData server, OldServerPinger.PingListener listener) throws Exception {
            int call;
            synchronized (this) {
                call = ++this.calls;
                this.order.add(server.serverIP);
            }
            this.started.add(server.serverIP);
            if (call == this.blockCall && !this.gate.await(2, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Test gate timed out");
            }
            server.serverMOTD = "MOTD " + server.serverIP;
            server.populationInfo = "1/2";
            server.pingToServer = this.latency;
            listener.pingCompleted(server);
            this.finished.add(server.serverIP);
        }

        @Override public void tick() {}
        @Override public void close() {}
    }
}
