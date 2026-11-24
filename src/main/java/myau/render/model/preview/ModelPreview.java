package myau.render.model.preview;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import myau.platform.Display;
import myau.platform.DisplayMode;
import myau.platform.Keyboard;
import myau.platform.Mouse;
import myau.render.model.AnimationClipLibrary;
import myau.render.model.AnimationSampler;
import myau.render.model.GlaceonModel;
import myau.render.model.HeadLookMotion;
import myau.render.model.PlayerModelScale;
import com.mojang.authlib.properties.PropertyMap;
import java.io.File;
import java.net.Proxy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.main.GameConfiguration;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.util.Session;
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
import net.minecraft.init.Bootstrap;
import net.minecraft.item.ItemStack;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/**
 * Internal hidden player-model preview. No world, server, auth or saved-settings access:
 * a bare Minecraft singleton is constructed only for the renderer globals (like the existing
 * CustomModelProbe), with theWorld/thePlayer kept null and startGame/Myau.initialize never called.
 * The rendered body is the production GlaceonModel at PlayerModelScale (default 1.24), with no armor layers.
 */
public final class ModelPreview {
    static final int INTERACTIVE_WIDTH = 960;
    static final int INTERACTIVE_HEIGHT = 720;
    private static final float CENTER_Y = 1.2f;
    private static final float BASE_HALF_HEIGHT = 1.5f;
    private static final int LEFT_MOUSE_BUTTON = 0;

    private ModelPreview() { }

    public static void main(String[] args) {
        try {
            ModelPreviewArgs parsed = ModelPreviewArgs.parse(args);
            if (parsed.help) {
                System.out.println(ModelPreviewArgs.usage());
                return;
            }
            new ModelPreview().run(parsed);
        } catch (IllegalArgumentException | IllegalStateException failure) {
            System.err.println("Model preview: " + failure.getMessage());
            System.exit(2);
        } catch (Exception failure) {
            failure.printStackTrace(System.err);
            System.exit(1);
        }
    }

    private void run(ModelPreviewArgs parsed) throws Exception {
        if (parsed.isCapture()) {
            runCapture(parsed);
        } else {
            runInteractive(parsed);
        }
    }

    private record Resources(TextureManager textures, RenderItem items, GlaceonModel model) { }

    private Resources openResources(int width, int height) throws Exception {
        // No-world invariant: bare singleton for renderer globals only; theWorld/thePlayer stay null.
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null) {
            Path temp = Files.createTempDirectory("myau-model-preview-");
            File dir = temp.toFile();
            mc = new Minecraft(new GameConfiguration(new GameConfiguration.UserInformation(
                    new Session("ModelPreview", "00000000-0000-0000-0000-000000000001", "0", "legacy"), new PropertyMap(), new PropertyMap(), Proxy.NO_PROXY),
                    new GameConfiguration.DisplayInformation(width, height, false, false), new GameConfiguration.FolderInformation(dir, dir, dir, null),
                    new GameConfiguration.GameInformation(false, "model-preview"), new GameConfiguration.ServerInformation(null, 0)));
            mc.gameSettings = new GameSettings();
        }
        if (mc.theWorld != null || mc.thePlayer != null) throw new IllegalStateException("Model preview must not load a world");
        Bootstrap.register();
        var metadata = new IMetadataSerializer();
        metadata.registerMetadataSectionType(new AnimationMetadataSectionSerializer(), AnimationMetadataSection.class);
        metadata.registerMetadataSectionType(new TextureMetadataSectionSerializer(), TextureMetadataSection.class);
        var resources = new SimpleReloadableResourceManager(metadata);
        resources.reloadResourcePack(new DefaultResourcePack(Map.of()));
        var textures = new TextureManager(resources);
        var atlas = new TextureMap("textures");
        textures.loadTexture(TextureMap.locationBlocksTexture, atlas);
        var models = new ModelManager(atlas);
        models.onResourceManagerReload(resources);
        var items = new RenderItem(textures, models);
        items.getItemModelMesher().rebuildCache();
        GlaceonModel model = GlaceonModel.localModel();
        if (model == null) throw new IllegalStateException("Custom player model unavailable; use the prepared Assets/custom-models/glaceon-prepared/scene.gltf");
        return new Resources(textures, items, model);
    }

    private void runCapture(ModelPreviewArgs parsed) throws Exception {
        Display.createHidden(parsed.width, parsed.height);
        try {
            OpenGlHelper.initializeTextures();
            Resources resources = openResources(parsed.width, parsed.height);
            resources.model().setRigDebug(parsed.stance,parsed.hinge,parsed.hingeDegrees,parsed.rigAxes);
            if(parsed.walkCheckDir!=null) { runWalkCheck(parsed,resources); }
            else if(parsed.rigProbeDir!=null) { runRigProbe(parsed,resources); }
            else if (parsed.animationSequenceDir != null) {
                runAnimationSequence(parsed, resources);
            } else if (parsed.captureFile != null) {
                ModelPreviewView view = new ModelPreviewView(parsed.yaw, parsed.pitch, parsed.zoom);
                float lookYaw;
                float lookPitch;
                myau.render.model.GlaceonActionMotion.Pose actionPose = null;
                if (parsed.animationTimeSet) {
                    if (myau.render.model.GlaceonActionMotion.isActionTrack(parsed.animationTrack)) {
                        actionPose = myau.render.model.GlaceonActionMotion.sample(
                                parsed.animationTrack, parsed.animationTime, parsed.animationDuration);
                        // Head stays at the static offset so look and action
                        // can be combined; the track drives the arms only.
                        lookYaw = parsed.lookYaw;
                        lookPitch = parsed.lookPitch;
                    } else {
                        lookYaw = parsed.lookYaw + sampleTrackYaw(parsed.animationTrack, parsed.animationTime, parsed.animationDuration);
                        lookPitch = parsed.lookPitch + sampleTrackPitch(parsed.animationTrack, parsed.animationTime, parsed.animationDuration);
                    }
                } else {
                    lookYaw = parsed.lookYaw;
                    lookPitch = parsed.lookPitch;
                }
                float progress = parsed.animationTimeSet
                        ? AnimationSampler.progressAt(parsed.animationTime, parsed.animationDuration) : -1f;
                resources.model().setLookYawPitch(lookYaw, lookPitch);
                if (actionPose != null) {
                    resources.model().setPreviewPose(actionPose.kind(), actionPose.progress(), parsed.moveFactor);
                } else {
                    resources.model().clearPreviewPose();
                }
                setMovement(parsed, resources, parsed.animationTimeSet ? progress : 0f);
                renderFrame(parsed.width, parsed.height, view, ModelPreviewItems.create(parsed.item), resources);
                BufferedImage image = readFrame(parsed.width, parsed.height);
                requireVisible(image, parsed.captureFile.toString());
                Path parent = parsed.captureFile.toAbsolutePath().getParent();
                if (parent != null) Files.createDirectories(parent);
                ImageIO.write(image, "png", parsed.captureFile.toFile());
                System.out.println("Model preview capture: " + parsed.captureFile + " (item=" + parsed.item
                        + " yaw=" + view.yaw() + " pitch=" + view.pitch() + " zoom=" + view.zoom()
                        + " scale=" + PlayerModelScale.get() + " look-yaw=" + lookYaw + " look-pitch=" + lookPitch
                        + " move-factor=" + parsed.moveFactor
                        + (parsed.animationTimeSet
                        ? " anim-time=" + parsed.animationTime + " progress=" + progress + " track=" + parsed.animationTrack
                        : "") + ")");
            } else {
                Path dir = parsed.sequenceDir.toAbsolutePath();
                Files.createDirectories(dir);
                resources.model().setLookYawPitch(parsed.lookYaw, parsed.lookPitch);
                // Orbit keeps the pose frozen (idle) by design.
                resources.model().clearPreviewPose();
                for (int frame = 0; frame < parsed.frames; frame++) {
                    float yaw = parsed.yaw + frame * parsed.yawStep;
                    ModelPreviewView view = new ModelPreviewView(yaw, parsed.pitch, parsed.zoom);
                    renderFrame(parsed.width, parsed.height, view, ModelPreviewItems.create(parsed.item), resources);
                    BufferedImage image = readFrame(parsed.width, parsed.height);
                    Path file = dir.resolve(String.format("frame-%03d.png", frame));
                    requireVisible(image, file.toString());
                    ImageIO.write(image, "png", file.toFile());
                }
                System.out.println("Model preview orbit sequence: " + dir + " (" + parsed.frames + " frames, item=" + parsed.item + ")");
            }
            checkGlError("capture");
        } finally {
            GlaceonModel.shutdown();
            Display.destroy();
        }
    }

    private boolean walkFloor;
    private void runWalkCheck(ModelPreviewArgs args,Resources resources) throws Exception {
        Path dir=args.walkCheckDir.toAbsolutePath();Files.createDirectories(dir);
        AnimationClipLibrary library=resources.model().clips();
        if(library==null) throw new IllegalStateException("No animation clips loaded");
        var entry=library.get(args.clip);
        if(entry==null) {
            entry=library.get("walk");
            if(entry==null) throw new IllegalStateException("Prepared walking clip unavailable");
        }
        var clip=entry.clip;var pose=clip.newPose();walkFloor=true;
        for(int i=0;i<16;i++) for(float yaw:new float[]{0,90,-90}) {
            clip.sample(i/16.0,1,pose);resources.model().setPreviewWalkPose(pose);
            renderFrame(args.width,args.height,new ModelPreviewView(yaw,10,1),null,resources);
            ImageIO.write(readFrame(args.width,args.height),"png",dir.resolve("cycle-"+i+"-"+(int)yaw+".png").toFile());
        }
        var state=new myau.render.model.WalkAnimationState(library);
        state.select(entry.name);
        float[] times={0,.05f,.1f,.2f,.25f,.3f,.4f,.6f,.8f,1,1.05f,1.1f,1.2f,1.4f};
        StringBuilder timeline=new StringBuilder("{\"mode\":\"walk-start-stop\",\"clip\":\"").append(entry.name).append("\",\"frames\":[");
        int step=0,lastTick=-1;double time=0;
        for(int i=0;i<times.length;i++) {
            while(time<=times[i]+1e-6) {
                int tick=(int)Math.floor(time*20+1e-7);
                if(tick!=lastTick) {state.tick(tick>=4&&tick<20?.15:0,clip.referenceScale);lastTick=tick;}
                state.update(step++,(float)(time*20-tick),1f/60);time+=1.0/60;
            }
            resources.model().setPreviewWalkPose(state.pose);
            renderFrame(args.width,args.height,new ModelPreviewView(90,10,1),null,resources);
            String name=String.format("transition-%02d.png",i);
            ImageIO.write(readFrame(args.width,args.height),"png",dir.resolve(name).toFile());
            if(i>0)timeline.append(',');timeline.append("{\"file\":\"").append(name).append("\",\"time\":").append(times[i])
                    .append(",\"clip\":\"").append(entry.name).append("\",\"distance\":").append(state.phase()*clip.cycleDistance).append(",\"weight\":").append(state.pose.weight).append('}');
        }
        Files.writeString(dir.resolve("timeline.json"),timeline.append("]}").toString());
        checkGlError("walk cycle/transitions");walkFloor=false;resources.model().clearPreviewWalk();
        System.out.println("Walking check: 48 phase views and 14 start/stop frames: "+dir);
    }

    private void runRigProbe(ModelPreviewArgs parsed, Resources resources) throws Exception {
        Path dir=parsed.rigProbeDir.toAbsolutePath(); Files.createDirectories(dir);
        float[] views={0,90,-90};
        for(float yaw:views) {
            resources.model().setRigDebug(true,null,0,false);
            renderFrame(parsed.width,parsed.height,new ModelPreviewView(yaw,10,1),null,resources);
            BufferedImage image=readFrame(parsed.width,parsed.height); requireVisible(image,"stance");
            ImageIO.write(image,"png",dir.resolve("stance-"+(int)yaw+".png").toFile());
        }
        for(String hinge:new String[]{"elbow.R","elbow.L","knee.R","knee.L"}) {
            for(float degrees:new float[]{0,10,-10,35}) for(float yaw:views) {
                resources.model().setRigDebug(true,hinge,degrees,true);
                renderFrame(parsed.width,parsed.height,new ModelPreviewView(yaw,10,1),null,resources);
                BufferedImage image=readFrame(parsed.width,parsed.height); requireVisible(image,hinge);
                ImageIO.write(image,"png",dir.resolve(hinge+"-"+(int)degrees+"-"+(int)yaw+".png").toFile());
                checkGlError("hinge probe");
            }
            for(float yaw:views) {
                resources.model().setRigDebug(true,hinge,35,false);
                renderFrame(parsed.width,parsed.height,new ModelPreviewView(yaw,10,1),null,resources);
                ImageIO.write(readFrame(parsed.width,parsed.height),"png",dir.resolve(hinge+"-clean-"+(int)yaw+".png").toFile());
            }
        }
        System.out.println("Rig probe complete: stance and 4 hinges at 0/+10/-10/+35 degrees, front/both sides. RGB=character XYZ, magenta=hinge, yellow=pivot, white=segments: "+dir);
    }

    private void runAnimationSequence(ModelPreviewArgs parsed, Resources resources) throws Exception {
        Path dir = parsed.animationSequenceDir.toAbsolutePath();
        Files.createDirectories(dir);
        ModelPreviewView view = new ModelPreviewView(parsed.yaw, parsed.pitch, parsed.zoom);
        var samples = AnimationSampler.evenFrames(parsed.animationDuration, parsed.animationFrames);
        StringBuilder timeline = new StringBuilder();
        timeline.append("{\"mode\":\"animation\",\"durationSeconds\":").append(parsed.animationDuration)
                .append(",\"camera\":{\"yaw\":").append(view.yaw()).append(",\"pitch\":").append(view.pitch())
                .append(",\"zoom\":").append(view.zoom()).append("},\"item\":\"").append(parsed.item).append("\"")
                .append(",\"movement\":\"").append(parsed.movement).append("\"").append(",\"track\":\"").append(parsed.animationTrack).append("\",\"moveFactor\":").append(parsed.moveFactor).append(",\"frames\":[");
        for (int frame = 0; frame < samples.size(); frame++) {
            var sample = samples.get(frame);
            float lookYaw;
            float lookPitch;
            String actionName = "IDLE";
            float actionProgress = 0f;
            if (myau.render.model.GlaceonActionMotion.isActionTrack(parsed.animationTrack)) {
                var actionPose = myau.render.model.GlaceonActionMotion.sample(
                        parsed.animationTrack, sample.timeSeconds(), parsed.animationDuration);
                lookYaw = parsed.lookYaw;
                lookPitch = parsed.lookPitch;
                actionName = actionPose.kind().name();
                actionProgress = actionPose.progress();
                resources.model().setPreviewPose(actionPose.kind(), actionPose.progress(), parsed.moveFactor);
            } else {
                lookYaw = parsed.lookYaw + sampleTrackYaw(parsed.animationTrack, sample.timeSeconds(), parsed.animationDuration);
                lookPitch = parsed.lookPitch + sampleTrackPitch(parsed.animationTrack, sample.timeSeconds(), parsed.animationDuration);
                resources.model().clearPreviewPose();
            }
            resources.model().setLookYawPitch(lookYaw, lookPitch);
            setMovement(parsed, resources, sample.progress());
            renderFrame(parsed.width, parsed.height, view, ModelPreviewItems.create(parsed.item), resources);
            BufferedImage image = readFrame(parsed.width, parsed.height);
            Path file = dir.resolve(String.format("frame-%03d.png", frame));
            requireVisible(image, file.toString());
            ImageIO.write(image, "png", file.toFile());
            if (frame > 0) timeline.append(",");
            timeline.append("{\"frame\":").append(frame).append(",\"file\":\"frame-")
                    .append(String.format("%03d.png", frame)).append("\",\"timeSeconds\":").append(sample.timeSeconds())
                    .append(",\"progress\":").append(sample.progress())
                    .append(",\"movementMode\":\"").append(movementMode(parsed.movement, sample.progress())).append("\"")
                    .append(",\"verticalVelocity\":").append(movementVelocity(parsed.movement, sample.progress()))
                    .append(",\"lookYawDeg\":").append(lookYaw).append(",\"lookPitchDeg\":").append(lookPitch).append(",\"action\":\"").append(actionName).append("\",\"actionProgress\":").append(actionProgress).append(",\"moveFactor\":").append(parsed.moveFactor)
                    .append(",\"cameraYaw\":").append(view.yaw()).append(",\"cameraPitch\":").append(view.pitch())
                    .append(",\"cameraZoom\":").append(view.zoom()).append("}");
        }
        timeline.append("]}\n");
        Files.writeString(dir.resolve("timeline.json"), timeline.toString());
        System.out.println("Model preview animation sequence: " + dir + " (" + samples.size()
                + " frames, duration=" + parsed.animationDuration + "s, track=" + parsed.animationTrack
                + ", item=" + parsed.item + ", fixed camera)");
    }

    static float sampleTrackYaw(String track, float timeSeconds, float durationSeconds) {
        if ("idle".equals(track)) return 0f;
        if ("look".equals(track)) return HeadLookMotion.sample(timeSeconds, durationSeconds).yawDeg();
        return AnimationSampler.diagnosticYawDegrees(timeSeconds, durationSeconds);
    }

    static float sampleTrackPitch(String track, float timeSeconds, float durationSeconds) {
        if ("look".equals(track)) return HeadLookMotion.sample(timeSeconds, durationSeconds).pitchDeg();
        return 0f;
    }

    private void runInteractive(ModelPreviewArgs parsed) throws Exception {
        System.out.println("Myaulex hidden model preview (no world/server).");
        System.out.println("Controls: drag or arrow keys orbit, wheel/+/- zoom, R reset view+time, Tab or ] next item, Shift+Tab or [ previous item, Space pause/play animation, ,/. step one frame, F12 screenshot, ESC quit.");
        System.out.println("Screenshot: " + screenshotPath());
        Display.setTitle("Myaulex Model Preview - drag/arrows orbit, Space anim, ,/. step, R reset, Tab item, F12 capture, ESC quit");
        Display.setResizable(true);
        Display.setDisplayMode(new DisplayMode(INTERACTIVE_WIDTH, INTERACTIVE_HEIGHT));
        Display.create(24);
        try {
            OpenGlHelper.initializeTextures();
            Resources resources = openResources(INTERACTIVE_WIDTH, INTERACTIVE_HEIGHT);
            resources.model().setRigDebug(parsed.stance,parsed.hinge,parsed.hingeDegrees,parsed.rigAxes);
            ModelPreviewView view = new ModelPreviewView(parsed.yaw, parsed.pitch, parsed.zoom);
            ModelPreviewAnimation animation = new ModelPreviewAnimation(parsed.animationDuration, 0f);
            String item = parsed.item;
            String animationTrack = parsed.animationTrack;
            Set<Integer> pressed = new HashSet<>();
            boolean[] closed = {false};
            boolean[] screenshot = {false};
            int lastX = Integer.MIN_VALUE;
            int lastY = Integer.MIN_VALUE;
            long lastNanos = System.nanoTime();
            while (!closed[0] && !Display.isCloseRequested()) {
                long now = System.nanoTime();
                float deltaSeconds = Math.min(0.1f, (now - lastNanos) / 1_000_000_000f);
                lastNanos = now;
                if (Display.consumeFocusLost()) pressed.clear();
                while (Keyboard.next()) {
                    int key = Keyboard.getEventKey();
                    boolean down = Keyboard.getEventKeyState();
                    if (down) pressed.add(key); else pressed.remove(key);
                    if (!down) continue;
                    if (key == Keyboard.KEY_ESCAPE) closed[0] = true;
                    else if (key == Keyboard.KEY_R) { view.reset(); animation.reset(); }
                    else if (key == Keyboard.KEY_SPACE) animation.toggle();
                    else if (key == Keyboard.KEY_COMMA) { animation.pause(); animation.stepBackward(); }
                    else if (key == Keyboard.KEY_PERIOD) { animation.pause(); animation.stepForward(); }
                    else if (key == Keyboard.KEY_TAB || key == Keyboard.KEY_RBRACKET || key == Keyboard.KEY_N) {
                        if (pressed.contains(Keyboard.KEY_LSHIFT) || pressed.contains(Keyboard.KEY_RSHIFT)) {
                            item = ModelPreviewItems.idAt(ModelPreviewItems.indexOf(item) - 1);
                        } else {
                            item = ModelPreviewItems.idAt(ModelPreviewItems.indexOf(item) + 1);
                        }
                        System.out.println("Model preview item: " + item);
                    } else if (key == Keyboard.KEY_LBRACKET || key == Keyboard.KEY_B) {
                        item = ModelPreviewItems.idAt(ModelPreviewItems.indexOf(item) - 1);
                        System.out.println("Model preview item: " + item);
                    } else if (key == Keyboard.KEY_F12) screenshot[0] = true;
                }
                if (pressed.contains(Keyboard.KEY_LEFT)) view.orbit(-90f * deltaSeconds, 0f);
                if (pressed.contains(Keyboard.KEY_RIGHT)) view.orbit(90f * deltaSeconds, 0f);
                if (pressed.contains(Keyboard.KEY_UP)) view.orbit(0f, 60f * deltaSeconds);
                if (pressed.contains(Keyboard.KEY_DOWN)) view.orbit(0f, -60f * deltaSeconds);
                if (pressed.contains(Keyboard.KEY_A)) view.orbit(-90f * deltaSeconds, 0f);
                if (pressed.contains(Keyboard.KEY_D)) view.orbit(90f * deltaSeconds, 0f);
                if (pressed.contains(Keyboard.KEY_W)) view.orbit(0f, 60f * deltaSeconds);
                if (pressed.contains(Keyboard.KEY_S)) view.orbit(0f, -60f * deltaSeconds);
                if (pressed.contains(Keyboard.KEY_EQUALS)) view.zoomBy(1f + deltaSeconds);
                if (pressed.contains(Keyboard.KEY_MINUS)) view.zoomBy(1f / (1f + deltaSeconds));
                while (Mouse.next()) { /* drain queue; button/wheel state is read below */ }
                int mouseX = Mouse.getX();
                int mouseY = Mouse.getY();
                if (Mouse.isButtonDown(LEFT_MOUSE_BUTTON) && lastX != Integer.MIN_VALUE) {
                    view.orbit((mouseX - lastX) * 0.4f, (lastY - mouseY) * 0.4f);
                }
                lastX = mouseX;
                lastY = mouseY;
                int wheel = Mouse.getDWheel();
                if (wheel > 0) view.zoomBy(1.15f);
                else if (wheel < 0) view.zoomBy(1f / 1.15f);

                int width = Math.max(16, Display.getWidth());
                int height = Math.max(16, Display.getHeight());
                float lookYaw;
                float lookPitch;
                if (myau.render.model.GlaceonActionMotion.isActionTrack(animationTrack)) {
                    var actionPose = myau.render.model.GlaceonActionMotion.sample(
                            animationTrack, animation.timeSeconds(), animation.durationSeconds());
                    resources.model().setPreviewPose(actionPose.kind(), actionPose.progress(), parsed.moveFactor);
                    lookYaw = parsed.lookYaw;
                    lookPitch = parsed.lookPitch;
                } else {
                    resources.model().clearPreviewPose();
                    lookYaw = parsed.lookYaw + sampleTrackYaw(animationTrack, animation.timeSeconds(), animation.durationSeconds());
                    lookPitch = parsed.lookPitch + sampleTrackPitch(animationTrack, animation.timeSeconds(), animation.durationSeconds());
                }
                resources.model().setLookYawPitch(lookYaw, lookPitch);
                // Elapsed real seconds, not one step per rendered frame.
                // Capture/step paths stay explicit.
                animation.advanceElapsed(deltaSeconds);
                setMovement(parsed, resources, AnimationSampler.progressAt(animation.timeSeconds(), animation.durationSeconds()));
                renderFrame(width, height, view, ModelPreviewItems.create(item), resources);
                if (screenshot[0]) {
                    screenshot[0] = false;
                    Path file = screenshotPath();
                    Files.createDirectories(file.getParent());
                    ImageIO.write(readFrame(width, height), "png", file.toFile());
                    System.out.println("Model preview screenshot: " + file);
                }
                checkGlError("interactive frame");
                Display.update();
            }
        } finally {
            GlaceonModel.shutdown();
            Display.destroy();
        }
    }

    private static void setMovement(ModelPreviewArgs args, Resources resources, float progress) {
        float velocity = movementVelocity(args.movement, progress);
        myau.render.model.GlaceonLocomotion.Mode mode = movementMode(args.movement, progress);
        resources.model().setPreviewMovement(mode, progress, args.moveFactor, velocity);
        if(args.movement.equals("walk")) resources.model().setPreviewWalk(progress,args.moveFactor);
        else resources.model().clearPreviewWalk();
    }

    private static float movementVelocity(String movement, float progress) {
        return movement.equals("jump") && progress < .8f ? .3f - .75f * progress : 0f;
    }

    private static myau.render.model.GlaceonLocomotion.Mode movementMode(String movement, float progress) {
        return switch (movement) {
            case "walk" -> myau.render.model.GlaceonLocomotion.Mode.WALK;
            case "sprint" -> myau.render.model.GlaceonLocomotion.Mode.SPRINT;
            case "sneak" -> myau.render.model.GlaceonLocomotion.Mode.SNEAK;
            case "jump" -> progress >= .8f ? myau.render.model.GlaceonLocomotion.Mode.LANDING
                    : myau.render.model.GlaceonLocomotion.resolveMode(false, movementVelocity(movement, progress), false, false, 0f);
            default -> myau.render.model.GlaceonLocomotion.Mode.NONE;
        };
    }

    /** Shared by interactive and capture paths so captures use the production preview renderer. */
    void renderFrame(int width, int height, ModelPreviewView view, ItemStack held, Resources resources) {
        GL11.glViewport(0, 0, width, height);
        GL11.glClearColor(0.13f, 0.15f, 0.18f, 1f);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        float aspect = width / (float) height;
        float halfHeight = BASE_HALF_HEIGHT / view.zoom();
        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.loadIdentity();
        GL11.glOrtho(-halfHeight * aspect, halfHeight * aspect, CENTER_Y - halfHeight, CENTER_Y + halfHeight, -10, 10);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.loadIdentity();
        GlStateManager.translate(0, CENTER_Y, 0);
        GlStateManager.rotate(view.pitch(), 1, 0, 0);
        // Match the production entity facing: yaw 0 is the face-front view (rotateCorpse 180-yaw).
        GlStateManager.rotate(180f - view.yaw(), 0, 1, 0);
        GlStateManager.translate(0, -CENTER_Y, 0);
        GlStateManager.enableDepth();
        GlStateManager.enableTexture2D();
        GlStateManager.color(1, 1, 1, 1);
        RenderHelper.enableStandardItemLighting();
        GlStateManager.shadeModel(GL11.GL_FLAT);

        if(walkFloor) {
            GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
            GL11.glDisable(GL11.GL_TEXTURE_2D);GL11.glDisable(GL11.GL_LIGHTING);GL11.glColor3f(.35f,.4f,.45f);
            GL11.glBegin(GL11.GL_LINES);
            for(int n=-4;n<=4;n++) {float f=n*.25f;GL11.glVertex3f(-1,0,f);GL11.glVertex3f(1,0,f);GL11.glVertex3f(f,0,-1);GL11.glVertex3f(f,0,1);}
            GL11.glEnd();GL11.glPopAttrib();
        }
        GlStateManager.pushMatrix();
        GlStateManager.disableCull();
        GlStateManager.enableRescaleNormal();
        GlStateManager.scale(-1.0f, -1.0f, 1.0f);
        GlStateManager.scale(0.9375f, 0.9375f, 0.9375f);
        GlStateManager.translate(0.0f, -myau.render.model.GlaceonMesh.GROUND_Y, 0.0f);
        resources.model().setHolding(held != null);
        resources.model().render(null, 0, 0, 0, 0, 0, 0.0625f);
        resources.model().renderPreviewItem(held, resources.items());
        GlStateManager.disableRescaleNormal();
        GlStateManager.enableCull();
        GlStateManager.popMatrix();
        RenderHelper.disableStandardItemLighting();
        GlStateManager.disableLighting();
        GlStateManager.enableCull();
    }

    private static Path screenshotPath() {
        return Path.of(System.getProperty("myau.projectDir", "."), "target", "model-preview-captures", "model-preview.png");
    }

    private static BufferedImage readFrame(int width, int height) {
        var bytes = BufferUtils.createByteBuffer(width * height * 4);
        GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, bytes);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            int i = ((height - 1 - y) * width + x) * 4;
            image.setRGB(x, y, ((bytes.get(i + 3) & 255) << 24) | ((bytes.get(i) & 255) << 16) | ((bytes.get(i + 1) & 255) << 8) | (bytes.get(i + 2) & 255));
        }
        return image;
    }

    static void requireVisible(BufferedImage image, String what) {
        int background = image.getRGB(0, 0);
        int visible = 0;
        for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) if (image.getRGB(x, y) != background) visible++;
        int minimum = Math.max(1, image.getWidth() * image.getHeight() / 200);
        if (visible < minimum) throw new IllegalStateException("Preview silhouette is missing or too small in " + what + ": " + visible + " pixels");
    }

    private static void checkGlError(String where) {
        int error = GL11.glGetError();
        if (error != GL11.GL_NO_ERROR) throw new IllegalStateException("GL error after " + where + ": " + error);
    }
}
