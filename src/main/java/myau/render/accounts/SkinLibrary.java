package myau.render.accounts;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

/** Local skin folders plus the Mojang username lookup used by the skin picker. */
public final class SkinLibrary {
    public record Entry(String label, Path path, BufferedImage image) {}

    private static final int MAX_ENTRIES = 128, MAX_BYTES = 1 << 20, MAX_DEPTH = 5;
    private static final String USER_AGENT = "Myaulex/2 account-manager";

    private final List<Entry> entries = new ArrayList<>();
    private String error = "";
    private Path directory;
    private Thread lookup;

    public List<Entry> entries() { return List.copyOf(entries); }
    public String error() { return error; }
    public Path directory() { return directory; }
    public boolean searching() { return lookup != null && lookup.isAlive(); }

    public static Path root(int source) {
        String home = System.getProperty("user.home");
        String data = System.getenv("XDG_DATA_HOME");
        Path share = data == null || data.isBlank() ? Path.of(home, ".local", "share") : Path.of(data);
        return switch (source) {
            case 0 -> share.resolve("PrismLauncher");
            case 2 -> share.resolve("ModrinthApp");
            default -> Path.of(home, ".minecraft");
        };
    }

    /** Scans one launcher root, newest files first, ignoring anything that is not a 64px skin. */
    public void scan(Path root) {
        entries.clear();
        error = "";
        directory = root;
        if (root == null || !Files.isDirectory(root)) {
            error = "No permission to read this directory";
            return;
        }
        Set<Path> seen = new HashSet<>();
        try (Stream<Path> walk = Files.walk(root, MAX_DEPTH)) {
            walk.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".png"))
                    .filter(path -> {
                        try { return Files.size(path) <= MAX_BYTES; } catch (IOException denied) { return false; }
                    })
                    .sorted((a, b) -> {
                        try { return Long.compare(Files.getLastModifiedTime(b).toMillis(), Files.getLastModifiedTime(a).toMillis()); }
                        catch (IOException ignored) { return 0; }
                    })
                    .forEach(path -> {
                        if (entries.size() >= MAX_ENTRIES) return;
                        Path real;
                        try { real = path.toRealPath(); } catch (IOException denied) { return; }
                        if (!seen.add(real)) return;
                        BufferedImage image = read(path);
                        if (image != null) entries.add(new Entry(path.getFileName().toString(), path, image));
                    });
            if (entries.isEmpty() && !Files.isReadable(root)) error = "No permission to read this directory";
        } catch (IOException | SecurityException denied) {
            error = denied instanceof java.nio.file.AccessDeniedException || !Files.isReadable(root)
                    ? "No permission to read this directory"
                    : "This directory could not be read";
        }
    }

    public Entry add(Path file) {
        BufferedImage image = read(file);
        if (image == null) {
            error = "That file is not a 64px Minecraft skin";
            return null;
        }
        Entry entry = new Entry(file.getFileName().toString(), file, image);
        entries.add(0, entry);
        while (entries.size() > MAX_ENTRIES) entries.remove(entries.size() - 1);
        error = "";
        return entry;
    }

    /**
     * Resolves a Mojang username to its current skin and stores it under {@code destination}.
     * Both callbacks run on the lookup thread; the caller marshals back to the client thread.
     */
    public void importUsername(String username, Path destination, Consumer<Entry> success, Consumer<String> problem) {
        if (searching()) return;
        String name = username == null ? "" : username.trim();
        if (!name.matches("[A-Za-z0-9_]{3,16}")) {
            problem.accept("Enter a valid Minecraft username");
            return;
        }
        lookup = new Thread(() -> {
            try {
                BufferedImage image = fetchUsername(name);
                if (image == null) { problem.accept("That account has no skin"); return; }
                Files.createDirectories(destination);
                Path file = destination.resolve(name + ".png");
                ImageIO.write(image, "png", file.toFile());
                success.accept(new Entry(name, file, image));
            } catch (IOException | RuntimeException failure) {
                problem.accept(failure.getMessage() == null ? "The skin lookup failed" : failure.getMessage());
            }
        }, "Myaulex-Skin-Lookup");
        lookup.setDaemon(true);
        lookup.start();
    }

    static BufferedImage fetchUsername(String name) throws IOException {
        if (name == null || !name.matches("[A-Za-z0-9_]{3,16}")) return null;
        JsonObject profile = getJson("https://api.mojang.com/users/profiles/minecraft/" + name);
        if (profile == null || !profile.has("id")) return null;
        String id = profile.get("id").getAsString();
        if (!id.matches("[a-fA-F0-9]{32}")) return null;
        String url = skinUrl(getJson("https://sessionserver.mojang.com/session/minecraft/profile/" + id));
        if (url == null) return null;
        java.net.URI uri = java.net.URI.create(url);
        if (!"textures.minecraft.net".equals(uri.getHost()) || uri.getUserInfo() != null || uri.getPort() != -1
                || !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
                || !uri.getPath().matches("/texture/[a-fA-F0-9]+")) return null;
        return download("https://textures.minecraft.net" + uri.getPath());
    }

    private static BufferedImage read(Path path) {
        try {
            if (!Files.isRegularFile(path) || Files.size(path) > MAX_BYTES) return null;
            BufferedImage image = ImageIO.read(path.toFile());
            if (image == null) return null;
            int width = image.getWidth(), height = image.getHeight();
            return width == 64 && (height == 64 || height == 32) ? image : null;
        } catch (IOException | RuntimeException failure) {
            return null;
        }
    }

    private static JsonObject getJson(String address) throws IOException {
        HttpURLConnection connection = open(address);
        try (InputStream input = connection.getInputStream()) {
            String body = new String(bounded(input), StandardCharsets.UTF_8);
            return new JsonParser().parse(body).getAsJsonObject();
        } finally {
            connection.disconnect();
        }
    }

    private static BufferedImage download(String address) throws IOException {
        HttpURLConnection connection = open(address);
        try (InputStream input = connection.getInputStream()) {
            byte[] bytes = bounded(input);
            try (var images = ImageIO.createImageInputStream(new java.io.ByteArrayInputStream(bytes))) {
                var readers = ImageIO.getImageReaders(images);
                if (!readers.hasNext()) return null;
                var reader = readers.next();
                try {
                    reader.setInput(images);
                    if (reader.getWidth(0) != 64 || (reader.getHeight(0) != 64 && reader.getHeight(0) != 32)) return null;
                    return reader.read(0);
                } finally { reader.dispose(); }
            }
        } finally {
            connection.disconnect();
        }
    }

    private static byte[] bounded(InputStream input) throws IOException {
        byte[] bytes = input.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) throw new IOException("Skin response is too large");
        return bytes;
    }

    private static HttpURLConnection open(String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(8000);
        connection.setRequestProperty("User-Agent", USER_AGENT);
        connection.setInstanceFollowRedirects(false);
        return connection;
    }

    private static String skinUrl(JsonObject session) {
        if (session == null || !session.has("properties")) return null;
        for (var property : session.getAsJsonArray("properties")) {
            if (!property.isJsonObject()) continue;
            JsonObject object = property.getAsJsonObject();
            if (!"textures".equals(object.has("name") ? object.get("name").getAsString() : "")) continue;
            String value = object.get("value").getAsString();
            JsonObject textures = new JsonParser().parse(new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            if (!textures.has("textures")) return null;
            JsonObject skins = textures.getAsJsonObject("textures");
            if (!skins.has("SKIN")) return null;
            return skins.getAsJsonObject("SKIN").get("url").getAsString();
        }
        return null;
    }
}
