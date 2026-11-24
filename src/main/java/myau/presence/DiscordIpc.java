package myau.presence;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.net.SocketTimeoutException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Minimal client for the Discord desktop client's local IPC endpoint.
 *
 * <p>Frames are a little-endian opcode, a little-endian payload length and a UTF-8 JSON payload.
 * The handshake is opcode 0; activity updates are opcode 1. Discord being absent simply fails the
 * connect, which the caller retries with backoff. No login flow is involved.</p>
 */
public final class DiscordIpc {
    private static final int HANDSHAKE = 0;
    private static final int FRAME = 1;
    private static final int MAX_FRAME = 1 << 20;
    private static final long IO_TIMEOUT_MILLIS = 5_000;

    public interface Transport extends Closeable {
        void send(String json) throws IOException;

        @Override
        void close();
    }

    public interface Factory {
        Transport connect() throws IOException;
    }

    private DiscordIpc() {
    }

    public static Factory factory(String applicationId) {
        String id = applicationId == null ? "" : applicationId.trim();
        if (id.isEmpty()) throw new IllegalArgumentException("A Discord application ID is required");
        return () -> open(id);
    }

    private static Transport open(String applicationId) throws IOException {
        IOException rejected = null;
        for (String path : candidates()) {
            Pipe pipe;
            try {
                pipe = openPipe(path);
            } catch (IOException | RuntimeException absent) {
                continue;
            }
            try {
                handshake(pipe, applicationId);
                return new Connected(pipe);
            } catch (IOException | RuntimeException failure) {
                pipe.close();
                if (rejected == null) rejected = new IOException("Discord rejected the IPC handshake", failure);
            }
        }
        throw rejected != null ? rejected : new IOException("Discord IPC is unavailable");
    }

    /** IPC endpoints in the order vanilla Discord clients use them. */
    static List<String> candidates() {
        ArrayList<String> paths = new ArrayList<>();
        if (isWindows()) {
            for (int i = 0; i < 10; i++) paths.add("\\\\.\\pipe\\discord-ipc-" + i);
            return paths;
        }
        for (String directory : socketDirectories()) {
            for (int i = 0; i < 10; i++) paths.add(directory + "/discord-ipc-" + i);
        }
        return paths;
    }

    private static List<String> socketDirectories() {
        LinkedHashSet<String> directories = new LinkedHashSet<>();
        String runtime = System.getenv("XDG_RUNTIME_DIR");
        add(directories, runtime);
        add(directories, System.getenv("TMPDIR"));
        add(directories, System.getenv("TMP"));
        add(directories, "/tmp");
        if (runtime != null && !runtime.isBlank()) {
            // Discord ships as a snap or Flatpak on Linux and keeps its own runtime directory.
            directories.add(runtime + "/snap.discord");
            directories.add(runtime + "/app/com.discordapp.Discord");
        }
        return List.copyOf(directories);
    }

    private static void add(LinkedHashSet<String> directories, String directory) {
        if (directory != null && !directory.isBlank()) directories.add(directory);
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static Pipe openPipe(String path) throws IOException {
        if (isWindows()) return new FilePipe(new RandomAccessFile(path, "rw"));
        SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX);
        try {
            channel.connect(UnixDomainSocketAddress.of(path));
            channel.configureBlocking(false);
        } catch (IOException | RuntimeException failure) {
            channel.close();
            throw failure;
        }
        return new ChannelPipe(channel);
    }

    private static void handshake(Pipe pipe, String applicationId) throws IOException {
        JsonObject payload = new JsonObject();
        payload.addProperty("v", 1);
        payload.addProperty("client_id", applicationId);
        write(pipe, HANDSHAKE, payload.toString());

        for (int frames = 0; frames < 8; frames++) {
            Frame frame = read(pipe);
            if (frame.op() != FRAME) continue;
            JsonObject message = parse(frame.payload());
            if (message == null) continue;
            String event = message.has("evt") && message.get("evt").isJsonPrimitive()
                    ? message.get("evt").getAsString() : "";
            if ("READY".equals(event)) return;
            if ("ERROR".equals(event)) {
                String reason = "ERROR";
                if (message.has("data") && message.get("data").isJsonObject()) {
                    JsonObject data = message.getAsJsonObject("data");
                    if (data.has("message") && data.get("message").isJsonPrimitive())
                        reason = data.get("message").getAsString();
                }
                throw new IOException("Discord IPC handshake failed: " + reason);
            }
        }
        throw new IOException("Discord IPC did not answer the handshake");
    }

    private static JsonObject parse(String payload) {
        try {
            if (payload == null || payload.isBlank()) return null;
            JsonObject value = JsonParser.parseString(payload).getAsJsonObject();
            return value == null ? null : value;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static void write(Pipe pipe, int opcode, String json) throws IOException {
        byte[] payload = json.getBytes(StandardCharsets.UTF_8);
        byte[] frame = new byte[8 + payload.length];
        putInt(frame, 0, opcode);
        putInt(frame, 4, payload.length);
        System.arraycopy(payload, 0, frame, 8, payload.length);
        pipe.write(frame);
    }

    private static Frame read(Pipe pipe) throws IOException {
        byte[] header = pipe.read(8);
        int opcode = intAt(header, 0);
        int length = intAt(header, 4);
        if (length < 0 || length > MAX_FRAME) throw new IOException("Invalid Discord IPC frame length");
        return new Frame(opcode, new String(pipe.read(length), StandardCharsets.UTF_8));
    }

    private static int intAt(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF) | (bytes[offset + 1] & 0xFF) << 8
                | (bytes[offset + 2] & 0xFF) << 16 | (bytes[offset + 3] & 0xFF) << 24;
    }

    private static void putInt(byte[] bytes, int offset, int value) {
        bytes[offset] = (byte) value;
        bytes[offset + 1] = (byte) (value >>> 8);
        bytes[offset + 2] = (byte) (value >>> 16);
        bytes[offset + 3] = (byte) (value >>> 24);
    }

    private record Frame(int op, String payload) {
    }

    private static final class Connected implements Transport {
        private final Pipe pipe;
        private boolean closed;

        private Connected(Pipe pipe) {
            this.pipe = pipe;
        }

        @Override
        public void send(String json) throws IOException {
            if (this.closed) throw new IOException("Discord IPC is closed");
            write(this.pipe, FRAME, json);
        }

        @Override
        public void close() {
            if (this.closed) return;
            this.closed = true;
            this.pipe.close();
        }
    }

    private interface Pipe extends Closeable {
        void write(byte[] data) throws IOException;

        byte[] read(int length) throws IOException;

        @Override
        void close();
    }

    /** Unix sockets are polled so a silent Discord cannot hold the presence worker forever. */
    private static final class ChannelPipe implements Pipe {
        private final SocketChannel channel;

        private ChannelPipe(SocketChannel channel) {
            this.channel = channel;
        }

        @Override
        public void write(byte[] data) throws IOException {
            ByteBuffer buffer = ByteBuffer.wrap(data);
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(IO_TIMEOUT_MILLIS);
            while (buffer.hasRemaining()) {
                if (this.channel.write(buffer) == 0) {
                    if (System.nanoTime() >= deadline) throw new IOException("Discord IPC write timed out");
                    pause();
                }
            }
        }

        @Override
        public byte[] read(int length) throws IOException {
            byte[] result = new byte[length];
            ByteBuffer buffer = ByteBuffer.wrap(result);
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(IO_TIMEOUT_MILLIS);
            while (buffer.hasRemaining()) {
                int count = this.channel.read(buffer);
                if (count < 0) throw new EOFException("Discord closed the IPC connection");
                if (count == 0) {
                    if (System.nanoTime() >= deadline)
                        throw new SocketTimeoutException("Discord IPC read timed out");
                    pause();
                }
            }
            return result;
        }

        private static void pause() throws InterruptedIOException {
            try {
                Thread.sleep(2);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Interrupted during Discord IPC");
            }
        }

        @Override
        public void close() {
            try {
                this.channel.close();
            } catch (IOException ignored) {
            }
        }
    }

    /** Windows named pipes are opened as files; reads block until Discord answers or closes. */
    private static final class FilePipe implements Pipe {
        private final RandomAccessFile file;

        private FilePipe(RandomAccessFile file) {
            this.file = file;
        }

        @Override
        public void write(byte[] data) throws IOException {
            this.file.write(data);
        }

        @Override
        public byte[] read(int length) throws IOException {
            byte[] result = new byte[length];
            this.file.readFully(result);
            return result;
        }

        @Override
        public void close() {
            try {
                this.file.close();
            } catch (IOException ignored) {
            }
        }
    }
}
