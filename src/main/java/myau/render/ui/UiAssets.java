package myau.render.ui;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import javax.imageio.ImageIO;

/** Session-owned immutable UI images. Workers never access Minecraft or OpenGL. */
public final class UiAssets {
    private static final Map<String, CompletableFuture<BufferedImage>> images = new ConcurrentHashMap<>();
    private static final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Myaulex-UiAssets");
        thread.setDaemon(true);
        return thread;
    });
    private static final Map<Object, CompletableFuture<?>> generated = new java.util.LinkedHashMap<>(24, .75f, true);
    private UiAssets() {}

    @SuppressWarnings("unchecked")
    public static synchronized <T> CompletableFuture<T> generated(Object key, Supplier<T> loader) {
        var result = (CompletableFuture<T>) generated.computeIfAbsent(key, ignored -> prepare(loader));
        while (generated.size() > 24) generated.remove(generated.keySet().iterator().next());
        return result;
    }

    public static <T> CompletableFuture<T> prepare(Supplier<T> loader) {
        return CompletableFuture.supplyAsync(loader, worker);
    }

    public static CompletableFuture<BufferedImage> request(String path) {
        return images.computeIfAbsent(path, key -> prepare(() -> decode(key)));
    }

    public static BufferedImage image(String path) { return request(path).join(); }

    private static BufferedImage decode(String path) {
        try (var stream = UiAssets.class.getResourceAsStream(path)) {
            if (stream == null) throw new IllegalStateException("Missing UI image: " + path);
            BufferedImage image = ImageIO.read(stream);
            if (image == null) throw new IllegalStateException("Invalid UI image: " + path);
            if (path.equals("/assets/myau/serverlist/error.png"))
                for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++)
                    image.setRGB(x, y, (image.getRGB(x, y) & 0xff000000) | 0xff4242);
            return image;
        } catch (IOException failure) { throw new IllegalStateException("Cannot read UI image: " + path, failure); }
    }

    public static List<String> essentialImages() {
        try (var stream = UiAssets.class.getResourceAsStream("/assets/myau/ui-images.txt")) {
            if (stream == null) throw new IllegalStateException("Missing UI asset manifest");
            return new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
                    .lines().filter(line -> !line.isBlank()).toList();
        } catch (IOException failure) { throw new IllegalStateException("Cannot read UI asset manifest", failure); }
    }

    /** Call after the renderer has released its GPU copies. */
    public static synchronized void unload() { images.clear(); generated.clear(); }
}
