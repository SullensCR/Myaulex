package myau.network.server;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.network.OldServerPinger;
import net.minecraft.util.EnumChatFormatting;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Boot-lifetime owner of multiplayer status pings.
 *
 * <p>Ping starts are serialized through one worker queue. The client thread pumps
 * the Netty status responses and publishes completed results into an in-memory
 * cache. Starting a refresh never removes the cached value, so a server browser
 * can keep showing the previous result while the new ping is in flight. The cache
 * is deliberately not persisted and is cleared by {@link #close()}.</p>
 */
public final class ServerPingService implements AutoCloseable {
    private static final Logger LOGGER = LogManager.getLogger("Myaulex-ServerPing");
    private static final long PING_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(45);

    /** Immutable status snapshot; the live {@link ServerData} remains presentation state. */
    public record Status(String motd, String population, long ping, int protocol,
                         String gameVersion, String playerList, String icon, String resolvedIp) {
        static Status from(ServerData server) {
            if (server.pingToServer < 0L) return failed(server);
            return new Status(server.serverMOTD, server.populationInfo, server.pingToServer,
                    server.version, server.gameVersion, server.playerList,
                    server.getBase64EncodedIconData(), server.resolvedIp);
        }

        static Status failed(ServerData server) {
            return new Status(EnumChatFormatting.DARK_RED + "Can't connect to server.", "", -2L,
                    47, "1.8.9", null, null, server.resolvedIp);
        }

        void applyTo(ServerData server) {
            server.serverMOTD = this.motd;
            server.populationInfo = this.population;
            server.pingToServer = this.ping;
            server.version = this.protocol;
            server.gameVersion = this.gameVersion;
            server.playerList = this.playerList;
            server.setBase64EncodedIconData(this.icon);
            server.resolvedIp = this.resolvedIp;
        }
    }

    interface Pinger extends AutoCloseable {
        void ping(ServerData server, OldServerPinger.PingListener listener) throws Exception;
        void tick();
        @Override void close();
    }

    private static final class MinecraftPinger implements Pinger {
        private final OldServerPinger pinger = new OldServerPinger();
        @Override public void ping(ServerData server, OldServerPinger.PingListener listener) throws Exception {
            this.pinger.ping(server, listener);
        }
        @Override public void tick() { this.pinger.pingPendingNetworks(); }
        @Override public void close() { this.pinger.clearPendingNetworks(); }
    }

    private static final class Request {
        final String key;
        final ServerData probe;
        final AtomicBoolean done = new AtomicBoolean();
        volatile long startedAt;
        Request(String key, ServerData probe) { this.key = key; this.probe = probe; }
    }

    private record Completion(String key, Status status) {}

    private final Object lock = new Object();
    private final Map<String, Status> cache = new LinkedHashMap<>();
    private final Set<String> pending = new HashSet<>();
    private final Set<Request> active = ConcurrentHashMap.newKeySet();
    private final LinkedBlockingQueue<Request> queue = new LinkedBlockingQueue<>();
    private final ConcurrentLinkedQueue<Completion> completed = new ConcurrentLinkedQueue<>();
    private final Pinger pinger;
    private final Thread worker;
    private volatile boolean closed;

    public ServerPingService() {
        this(new MinecraftPinger());
    }

    ServerPingService(Pinger pinger) {
        this.pinger = pinger;
        this.worker = new Thread(this::drainQueue, "Myaulex-ServerPing");
        this.worker.setDaemon(true);
        this.worker.start();
    }

    /** Queues a fresh status result without discarding the cached one. */
    public void ping(ServerData server) {
        if (server == null) return;
        String key = key(server.serverIP);
        if (key.isEmpty()) return;
        Request request = new Request(key, new ServerData(server.serverName, server.serverIP, false));
        synchronized (this.lock) {
            if (this.closed || !this.pending.add(key)) return;
            if (!this.queue.offer(request)) this.pending.remove(key);
        }
    }

    public void pingAll(Iterable<ServerData> servers) {
        if (servers == null) return;
        for (ServerData server : servers) this.ping(server);
    }

    /** Returns the last completed result for an address, or null while none is cached. */
    public Status cached(String address) {
        String key = key(address);
        if (key.isEmpty()) return null;
        synchronized (this.lock) {
            return this.cache.get(key);
        }
    }

    /** Applies the cached result to a list entry and reports whether one was available. */
    public boolean apply(ServerData server) {
        if (server == null) return false;
        Status status = this.cached(server.serverIP);
        if (status == null) return false;
        status.applyTo(server);
        server.field_78841_f = true;
        return true;
    }

    /** Client thread: pump in-flight status channels and publish completed results. */
    public void tick() {
        if (this.closed) return;
        try {
            this.pinger.tick();
        } catch (RuntimeException failure) {
            LOGGER.warn("Server ping pump failed", failure);
        }
        long now = System.nanoTime();
        for (Request request : this.active) {
            if (now - request.startedAt >= PING_TIMEOUT_NANOS) {
                this.complete(request, Status.failed(request.probe));
            }
        }
        Completion completion;
        while ((completion = this.completed.poll()) != null) {
            synchronized (this.lock) {
                this.cache.put(completion.key(), completion.status());
                this.pending.remove(completion.key());
            }
        }
    }

    @Override public void close() {
        if (this.closed) return;
        this.closed = true;
        this.worker.interrupt();
        this.queue.clear();
        this.completed.clear();
        this.active.clear();
        synchronized (this.lock) {
            this.pending.clear();
            this.cache.clear();
        }
        this.pinger.close();
    }

    private void drainQueue() {
        while (!this.closed) {
            Request request;
            try {
                request = this.queue.take();
            } catch (InterruptedException stopped) {
                return;
            }
            if (this.closed) return;
            request.startedAt = System.nanoTime();
            this.active.add(request);
            try {
                this.pinger.ping(request.probe, server -> this.complete(request, Status.from(server)));
            } catch (Exception failure) {
                this.complete(request, Status.failed(request.probe));
            }
        }
    }

    private void complete(Request request, Status status) {
        if (this.closed || !request.done.compareAndSet(false, true)) return;
        this.active.remove(request);
        this.completed.add(new Completion(request.key, status));
    }

    private static String key(String address) {
        return address == null ? "" : address.trim().toLowerCase(Locale.ROOT);
    }
}
