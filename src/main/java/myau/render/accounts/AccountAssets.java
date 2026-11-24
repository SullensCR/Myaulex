package myau.render.accounts;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.imageio.ImageIO;
import myau.accounts.Account;
import myau.accounts.AccountType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.util.ResourceLocation;

/** Bakes head/hat cubes once per username; all Mojang requests run off the render thread. */
public final class AccountAssets implements AutoCloseable {
    private static AccountAssets shared;
    private static IResourceManager resourceManager;
    private static long resourceGeneration;
    private final Map<String, BufferedImage> icons = new HashMap<>();
    private final LinkedHashMap<String, CompletableFuture<BufferedImage>> heads = new LinkedHashMap<>(32, .75f, true);
    private final ExecutorService worker;
    private final Function<String, BufferedImage> lookup;
    private final Supplier<BufferedImage> steve;
    private BufferedImage fallback;
    private long generation = -1;

    public static AccountAssets shared() {
        if (shared == null) shared = new AccountAssets();
        return shared;
    }

    public static void closeShared() {
        if (shared != null) { shared.close(); shared = null; }
    }

    public AccountAssets() {
        this(name -> {
            try { return SkinLibrary.fetchUsername(name); }
            catch (IOException | RuntimeException unavailable) { return null; }
        }, AccountAssets::currentSteve);
    }

    AccountAssets(Function<String, BufferedImage> lookup, Supplier<BufferedImage> steve) {
        this.lookup = lookup;
        this.steve = steve;
        worker = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "Myaulex-AccountHeads");
            thread.setDaemon(true);
            return thread;
        });
    }

    public BufferedImage icon(String name) {
        return icons.computeIfAbsent(name, key -> load("/assets/myau/accounts/" + key + ".png"));
    }

    public BufferedImage head(Account account) {
        if (account == null || account.type() == AccountType.OFFLINE) return null;
        registerResources();
        if (generation != resourceGeneration) { generation = resourceGeneration; fallback = null; }
        String name = account.name().toLowerCase(java.util.Locale.ROOT);
        CompletableFuture<BufferedImage> cached = heads.get(name);
        if (cached == null) {
            // Keep pending work bounded too; the next visible frame retries after a slot frees.
            if (heads.size() >= 128) {
                var oldest = heads.entrySet().iterator();
                while (oldest.hasNext()) if (oldest.next().getValue().isDone()) { oldest.remove(); break; }
                if (heads.size() >= 128) return fallback();
            }
            cached = CompletableFuture.supplyAsync(() -> {
                BufferedImage skin = lookup.apply(name);
                return skin == null ? null : SkinBusts.renderHead(skin, 208);
            }, worker).exceptionally(unavailable -> null);
            heads.put(name, cached);
        }
        BufferedImage ready = cached.getNow(null);
        return ready == null ? fallback() : ready;
    }

    private BufferedImage fallback() {
        if (fallback == null) fallback = SkinBusts.renderHead(steve.get(), 208);
        return fallback;
    }

    private static void registerResources() {
        Minecraft mc = Minecraft.getMinecraft();
        IResourceManager current = mc == null ? null : mc.getResourceManager();
        if (current != null && current != resourceManager) {
            resourceManager = current;
            if (current instanceof IReloadableResourceManager reloadable)
                reloadable.registerReloadListener(ignored -> resourceGeneration++);
        }
    }

    private static BufferedImage currentSteve() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.getResourceManager() != null) {
            try (var stream = mc.getResourceManager().getResource(new ResourceLocation("textures/entity/steve.png")).getInputStream()) {
                BufferedImage image = ImageIO.read(stream);
                if (image != null && image.getWidth() >= 64 && image.getWidth() <= 1024
                        && (image.getHeight() == image.getWidth() || image.getHeight() * 2 == image.getWidth())) return image;
            } catch (IOException | RuntimeException unavailable) { }
        }
        return load("/assets/minecraft/textures/entity/steve.png");
    }

    @Override public void close() {
        worker.shutdownNow();
        heads.clear();
        fallback = null;
    }

    public BufferedImage skin(Account account) {
        if (account == null || account.skin() == null) return null;
        try {
            Path path = Path.of(account.skin());
            return Files.isRegularFile(path) ? read(path) : null;
        } catch (RuntimeException failure) {
            return null;
        }
    }

    private static BufferedImage read(Path path) {
        try {
            BufferedImage image = ImageIO.read(path.toFile());
            if (image == null) return null;
            int width = image.getWidth(), height = image.getHeight();
            return width == 64 && (height == 64 || height == 32) ? image : null;
        } catch (IOException | RuntimeException failure) {
            return null;
        }
    }

    static int over(int top, int bottom) {
        int alpha = top >>> 24;
        if (alpha == 0) return bottom;
        if (alpha == 255) return top;
        int inverse = 255 - alpha;
        int red = ((top >> 16 & 255) * alpha + (bottom >> 16 & 255) * inverse) / 255;
        int green = ((top >> 8 & 255) * alpha + (bottom >> 8 & 255) * inverse) / 255;
        int blue = ((top & 255) * alpha + (bottom & 255) * inverse) / 255;
        return 0xff000000 | red << 16 | green << 8 | blue;
    }

    private static BufferedImage load(String resource) {
        try (var stream = AccountAssets.class.getResourceAsStream(resource)) {
            if (stream == null) return new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            BufferedImage image = ImageIO.read(stream);
            return image == null ? new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB) : image;
        } catch (IOException invalid) {
            throw new IllegalStateException("Invalid account asset " + resource, invalid);
        }
    }
}
