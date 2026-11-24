package myau.render.character.preview;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.awt.image.BufferedImage;
import java.io.File;
import java.net.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import com.mojang.authlib.properties.PropertyMap;
import myau.platform.Display;
import myau.platform.DisplayMode;
import myau.platform.Keyboard;
import myau.platform.Mouse;
import myau.render.character.CharacterModel;
import myau.render.character.CharacterSystem;
import myau.render.model.preview.ModelPreviewAnimation;
import myau.render.model.preview.ModelPreviewItems;
import myau.render.model.preview.ModelPreviewView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.main.GameConfiguration;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.DefaultResourcePack;
import net.minecraft.client.resources.SimpleReloadableResourceManager;
import net.minecraft.client.resources.data.AnimationMetadataSection;
import net.minecraft.client.resources.data.AnimationMetadataSectionSerializer;
import net.minecraft.client.resources.data.IMetadataSerializer;
import net.minecraft.client.resources.data.TextureMetadataSection;
import net.minecraft.client.resources.data.TextureMetadataSectionSerializer;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Session;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** Internal, no-world viewer for the production character. */
public final class CharacterPreview {
    private CharacterPreview() { }

    public static void main(String[] args) {
        try {
            PreviewArgs options = PreviewArgs.parse(args);
            if (options.help) { System.out.println(usage()); return; }
            CharacterSystem.configureStartup(true);
            new CharacterPreview().run(options);
        } catch (Exception failure) {
            failure.printStackTrace(System.err);
            System.exit(1);
        }
    }

    private static String usage() {
        return "Character preview (no world/login/saved settings): --capture FILE | --sequence DIR | --animation-sequence DIR; "
                + "--clip ID --action ID|none --animation-time SEC --animation-duration SEC --animation-frames N "
                + "--frames N --yaw DEG --yaw-step DEG --pitch DEG --zoom N --width/height PX --item ID "
                + "--look-yaw DEG --look-pitch DEG --spring-warmup SEC. "
                + "Interactive: arrows/drag orbit, wheel zoom, C movement clip, A action, Tab item, Space pause, ,/. step, Esc quit.";
    }

    private void run(PreviewArgs options) throws Exception {
        boolean capture = options.capture != null || options.sequence != null || options.animationSequence != null;
        if (capture) Display.createHidden(options.width, options.height);
        else {
            Display.setTitle("Character preview");
            Display.setResizable(true);
            Display.setDisplayMode(new DisplayMode(960, 720));
            Display.create(24);
        }
        try {
            OpenGlHelper.initializeTextures();
            RenderItem items = openResources(options.width, options.height);
            CharacterModel model = CharacterSystem.model();
            if (model == null) throw new IllegalStateException("Character model unavailable");
            validateClips(options);
            if (capture) capture(options, model, items); else interactive(options, model, items);
        } finally {
            CharacterSystem.shutdown();
            Display.destroy();
        }
    }

    private static void validateClips(PreviewArgs options) {
        if (!options.clip.equals("auto") && !CharacterSystem.movementClipIds().contains(options.clip))
            throw new IllegalArgumentException("Unknown movement clip: " + options.clip);
        if (options.action != null && !CharacterSystem.actionClipIds().contains(options.action))
            throw new IllegalArgumentException("Unknown action clip: " + options.action);
    }

    private static RenderItem openResources(int width, int height) throws Exception {
        Bootstrap.register();
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null) {
            File dir = Files.createTempDirectory("myau-character-preview-").toFile();
            dir.deleteOnExit();
            mc = new Minecraft(new GameConfiguration(new GameConfiguration.UserInformation(
                    new Session("CharacterPreview", "00000000-0000-0000-0000-000000000001", "0", "legacy"),
                    new PropertyMap(), new PropertyMap(), Proxy.NO_PROXY),
                    new GameConfiguration.DisplayInformation(width, height, false, false),
                    new GameConfiguration.FolderInformation(dir, dir, dir, null),
                    new GameConfiguration.GameInformation(false, "character-preview"),
                    new GameConfiguration.ServerInformation(null, 0)));
            mc.gameSettings = new GameSettings();
        }
        if (mc.theWorld != null || mc.thePlayer != null) throw new IllegalStateException("Preview requires no world or player");
        var metadata = new IMetadataSerializer();
        metadata.registerMetadataSectionType(new AnimationMetadataSectionSerializer(), AnimationMetadataSection.class);
        metadata.registerMetadataSectionType(new TextureMetadataSectionSerializer(), TextureMetadataSection.class);
        var resources = new SimpleReloadableResourceManager(metadata);
        resources.reloadResourcePack(new DefaultResourcePack(java.util.Map.of()));
        var textures = new TextureManager(resources);
        var atlas = new TextureMap("textures");
        textures.loadTexture(TextureMap.locationBlocksTexture, atlas);
        var models = new ModelManager(atlas);
        models.onResourceManagerReload(resources);
        var items = new RenderItem(textures, models);
        items.getItemModelMesher().rebuildCache();
        return items;
    }

    private void capture(PreviewArgs options, CharacterModel model, RenderItem items) throws Exception {
        ModelPreviewView view = new ModelPreviewView(options.yaw, options.pitch, options.zoom);
        ItemStack held = ModelPreviewItems.create(options.item);
        boolean holding = held != null;
        String baseClip = selectedClip(options.clip, options.item);
        if (options.capture != null) {
            pose(model, options, options.time, holding, baseClip, options.action);
            draw(options.width, options.height, view, held, model, items);
            save(options.capture, options.width, options.height);
            System.out.println(trace(options, options.time, view));
            return;
        }
        Path directory = options.sequence != null ? options.sequence : options.animationSequence;
        Files.createDirectories(directory);
        JsonObject timeline = new JsonObject();
        timeline.addProperty("mode", options.sequence != null ? "camera" : "animation");
        timeline.addProperty("durationSeconds", options.duration);
        timeline.addProperty("baseClip", options.clip);
        timeline.addProperty("resolvedBaseClip", baseClip);
        timeline.addProperty("actionClip", options.action == null ? "none" : options.action);
        timeline.addProperty("item", options.item);
        timeline.addProperty("springWarmupSeconds", options.warmupSeconds);
        JsonArray frames = new JsonArray();
        int count = options.sequence != null ? options.frames : options.animationFrames;
        for (int i = 0; i < count; i++) {
            double time = options.time + (options.sequence == null ? options.duration * (double) i / count : 0);
            ModelPreviewView frameView = options.sequence == null ? view
                    : new ModelPreviewView(options.yaw + i * options.yawStep, options.pitch, options.zoom);
            pose(model, options, time, holding, baseClip, options.action);
            draw(options.width, options.height, frameView, held, model, items);
            String name = String.format("frame-%03d.png", i);
            save(directory.resolve(name), options.width, options.height);
            JsonObject frame = new JsonObject();
            frame.addProperty("file", name);
            frame.addProperty("clockSeconds", time);
            frame.addProperty("progress", (time % options.duration) / options.duration);
            frame.addProperty("baseClip", options.clip);
            frame.addProperty("resolvedBaseClip", baseClip);
            frame.addProperty("actionClip", options.action == null ? "none" : options.action);
            frame.addProperty("actionProgress", options.action == null ? 0 : (time % options.duration) / options.duration);
            addCamera(frame, frameView);
            frame.addProperty("lookYawDeg", options.lookYaw);
            frame.addProperty("lookPitchDeg", options.lookPitch);
            frames.add(frame);
        }
        timeline.add("frames", frames);
        Files.writeString(directory.resolve("timeline.json"), new GsonBuilder().setPrettyPrinting().create().toJson(timeline));
    }

    private void interactive(PreviewArgs options, CharacterModel model, RenderItem items) throws Exception {
        System.out.println(usage());
        ModelPreviewView view = new ModelPreviewView(options.yaw, options.pitch, options.zoom);
        ModelPreviewAnimation animation = new ModelPreviewAnimation(options.duration, options.time);
        List<String> movementClips = new ArrayList<>(CharacterSystem.movementClipIds().stream().sorted().toList());
        movementClips.add(0, "auto");
        List<String> actionClips = new ArrayList<>();
        actionClips.add("none"); actionClips.addAll(CharacterSystem.actionClipIds().stream().sorted().toList());
        String clip = options.clip, action = options.action == null ? "none" : options.action, item = options.item;
        int lastX = Integer.MIN_VALUE, lastY = Integer.MIN_VALUE;
        double previousTime = animation.timeSeconds();
        long previous = System.nanoTime();
        while (!Display.isCloseRequested()) {
            long now = System.nanoTime();
            float delta = (float) Math.min(.1, (now - previous) / 1_000_000_000.0);
            previous = now;
            while (Keyboard.next()) if (Keyboard.getEventKeyState()) {
                int key = Keyboard.getEventKey();
                if (key == Keyboard.KEY_ESCAPE) return;
                if (key == Keyboard.KEY_SPACE) animation.toggle();
                else if (key == Keyboard.KEY_COMMA) { animation.pause(); animation.stepBackward(); }
                else if (key == Keyboard.KEY_PERIOD) { animation.pause(); animation.stepForward(); }
                else if (key == Keyboard.KEY_R) { view.reset(); animation.reset(); }
                else if (key == Keyboard.KEY_C) clip = next(movementClips, clip, 1);
                else if (key == Keyboard.KEY_A) action = next(actionClips, action, 1);
                else if (key == Keyboard.KEY_TAB) item = ModelPreviewItems.idAt(ModelPreviewItems.indexOf(item)
                        + (Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT) ? -1 : 1));
            }
            if (Keyboard.isKeyDown(Keyboard.KEY_LEFT)) view.orbit(-90 * delta, 0);
            if (Keyboard.isKeyDown(Keyboard.KEY_RIGHT)) view.orbit(90 * delta, 0);
            if (Keyboard.isKeyDown(Keyboard.KEY_UP)) view.orbit(0, 60 * delta);
            if (Keyboard.isKeyDown(Keyboard.KEY_DOWN)) view.orbit(0, -60 * delta);
            if (Keyboard.isKeyDown(Keyboard.KEY_EQUALS)) view.zoomBy(1 + delta);
            if (Keyboard.isKeyDown(Keyboard.KEY_MINUS)) view.zoomBy(1 / (1 + delta));
            while (Mouse.next()) { }
            int x = Mouse.getX(), y = Mouse.getY();
            if (Mouse.isButtonDown(0) && lastX != Integer.MIN_VALUE) view.orbit((x - lastX) * .4f, (lastY - y) * .4f);
            lastX = x; lastY = y;
            int wheel = Mouse.getDWheel();
            if (wheel != 0) view.zoomBy(wheel > 0 ? 1.15f : 1 / 1.15f);
            animation.advanceElapsed(delta);
            ItemStack held = ModelPreviewItems.create(item);
            double time = animation.timeSeconds();
            if (time < previousTime) CharacterSystem.reset();
            previousTime = time;
            String baseClip = selectedClip(clip, item);
            pose(model, options, time, held != null, baseClip, action.equals("none") ? null : action, false);
            int width = Math.max(16, Display.getWidth()), height = Math.max(16, Display.getHeight());
            draw(width, height, view, held, model, items);
            Display.setTitle("Character preview | " + baseClip + " (" + clip + ") | action: " + action + " | item: " + item
                    + " | t=" + String.format(java.util.Locale.ROOT, "%.2f", animation.timeSeconds())
                    + " | " + (animation.playing() ? "playing" : "paused") + " | C clip A action Tab item Space pause");
            Display.update();
        }
    }

    private static String next(List<String> values, String current, int delta) {
        int index = values.indexOf(current);
        return values.get(Math.floorMod(index + delta, values.size()));
    }

    static String selectedClip(String clip, String item) {
        return (clip.equals("auto") || clip.equals("idle")) && item.equals("diamond_sword") ? "swordIdle"
                : clip.equals("auto") ? "idle" : clip;
    }

    private static void pose(CharacterModel model, PreviewArgs options, double time, boolean holding) {
        pose(model, options, time, holding, options.clip, options.action, true);
    }

    private static void pose(CharacterModel model, PreviewArgs options, double time, boolean holding, String clip, String action) {
        pose(model, options, time, holding, clip, action, true);
    }

    private static void pose(CharacterModel model, PreviewArgs options, double time, boolean holding,
                             String clip, String action, boolean warmup) {
        float progress = progress(time, options.duration);
        if (!warmup) {
            model.setPreview(time, clip, action, progress, options.lookYaw, options.lookPitch, holding);
            return;
        }
        CharacterSystem.reset();
        for (double sampleTime : warmupTimes(time, options.warmupSeconds)) {
            model.setPreview(sampleTime, clip, action, progress(sampleTime, options.duration),
                    options.lookYaw, options.lookPitch, holding);
        }
    }

    static double[] warmupTimes(double time, float warmupSeconds) {
        if (!Double.isFinite(time) || !Float.isFinite(warmupSeconds) || warmupSeconds < 0 || warmupSeconds > 60)
            throw new IllegalArgumentException("Invalid preview warmup");
        int steps = (int) Math.ceil(warmupSeconds * 30d);
        if (steps == 0) return new double[]{time};
        double start = time - warmupSeconds;
        double[] samples = new double[steps + 1];
        for (int i = 0; i <= steps; i++) samples[i] = i == steps ? time : start + (double) warmupSeconds * i / steps;
        return samples;
    }

    private static float progress(double time, double duration) {
        double wrapped = time % duration;
        if (wrapped < 0) wrapped += duration;
        return (float) (wrapped / duration);
    }

    private static void draw(int width, int height, ModelPreviewView view, ItemStack held, CharacterModel model, RenderItem items) {
        GL11.glViewport(0, 0, width, height);
        GL11.glClearColor(.13f, .15f, .18f, 1);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        float half = 1.15f / view.zoom(), center = .92f;
        GlStateManager.matrixMode(GL11.GL_PROJECTION); GlStateManager.loadIdentity();
        GL11.glOrtho(-half * width / height, half * width / height, center - half, center + half, -10, 10);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW); GlStateManager.loadIdentity();
        GlStateManager.translate(0, center, 0); GlStateManager.rotate(view.pitch(), 1, 0, 0);
        GlStateManager.rotate(180 - view.yaw(), 0, 1, 0); GlStateManager.translate(0, -center, 0);
        GlStateManager.enableDepth(); GlStateManager.enableTexture2D(); GlStateManager.color(1, 1, 1, 1);
        RenderHelper.enableStandardItemLighting(); GlStateManager.shadeModel(GL11.GL_FLAT);
        GlStateManager.pushMatrix(); GlStateManager.disableCull(); GlStateManager.enableRescaleNormal();
        GlStateManager.scale(-1, -1, 1); GlStateManager.scale(.9375f, .9375f, .9375f);
        GlStateManager.translate(0, -1.5078125f, 0);
        model.render(null, 0, 0, 0, 0, 0, .0625f);
        model.renderPreviewItem(held, items);
        GlStateManager.disableRescaleNormal(); GlStateManager.enableCull(); GlStateManager.popMatrix();
        RenderHelper.disableStandardItemLighting(); GlStateManager.disableLighting();
        int error = GL11.glGetError();
        if (error != GL11.GL_NO_ERROR) throw new IllegalStateException("Preview GL error: " + error);
    }

    private static String trace(PreviewArgs options, double time, ModelPreviewView view) {
        JsonObject trace = new JsonObject();
        trace.addProperty("baseClip", options.clip); trace.addProperty("actionClip", options.action == null ? "none" : options.action);
        trace.addProperty("resolvedBaseClip", selectedClip(options.clip, options.item));
        trace.addProperty("item", options.item); trace.addProperty("springWarmupSeconds", options.warmupSeconds);
        trace.addProperty("clockSeconds", time);
        trace.addProperty("actionProgress", options.action == null ? 0 : (time % options.duration) / options.duration);
        trace.addProperty("lookYawDeg", options.lookYaw); trace.addProperty("lookPitchDeg", options.lookPitch);
        addCamera(trace, view);
        return new GsonBuilder().setPrettyPrinting().create().toJson(trace);
    }

    private static void addCamera(JsonObject target, ModelPreviewView view) {
        JsonObject camera = new JsonObject();
        camera.addProperty("yaw", view.yaw()); camera.addProperty("pitch", view.pitch()); camera.addProperty("zoom", view.zoom());
        target.add("camera", camera);
    }

    private static void save(Path path, int width, int height) throws Exception {
        var bytes = BufferUtils.createByteBuffer(width * height * 4);
        GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, bytes);
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int background = 0, visible = 0;
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            int i = ((height - 1 - y) * width + x) * 4;
            int color = ((bytes.get(i + 3) & 255) << 24) | ((bytes.get(i) & 255) << 16) | ((bytes.get(i + 1) & 255) << 8) | (bytes.get(i + 2) & 255);
            image.setRGB(x, y, color);
            if (x == 0 && y == 0) background = color;
            if (color != background) visible++;
        }
        if (visible < width * height / 200) throw new IllegalStateException("Character silhouette missing: " + path);
        Files.createDirectories(path.toAbsolutePath().getParent());
        ImageIO.write(image, "png", path.toFile());
    }
}
