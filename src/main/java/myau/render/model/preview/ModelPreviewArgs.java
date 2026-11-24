package myau.render.model.preview;

import java.nio.file.Path;

/** Arguments after the hidden {@code --model-preview} token. Pure parsing for tests. */
public final class ModelPreviewArgs {
    public Path rigProbeDir,walkCheckDir;
    public boolean stance,rigAxes;
    public String hinge;
    public float hingeDegrees;
    public final Path captureFile;
    public final Path sequenceDir;
    public final Path animationSequenceDir;
    public final float animationTime;
    public final float animationDuration;
    public final int animationFrames;
    public final String animationTrack;
    public final boolean animationTimeSet;
    public final float lookYaw;
    public final float lookPitch;
    /** Action amplitude scaling: 0 stationary, 1 moving. */
    public final float moveFactor;
    /** Clip rendered by --walk-check (default "walk"); null/unknown falls back to walk. */
    public String clip = "walk";
    public String movement = "none";
    public final float yaw;
    public final float pitch;
    public final float zoom;
    public final String item;
    public final int frames;
    public final float yawStep;
    public final int width;
    public final int height;
    public final boolean help;

    public ModelPreviewArgs(Path captureFile, Path sequenceDir, float yaw, float pitch, float zoom,
                            String item, int frames, float yawStep, int width, int height, boolean help) {
        this(captureFile, sequenceDir, null, 0f, 2f, 4, "diagnostic", false, 0f, 0f, 0f, yaw, pitch, zoom, item, frames,
                yawStep, width, height, help, "walk");
    }

    public ModelPreviewArgs(Path captureFile, Path sequenceDir, Path animationSequenceDir,
                            float animationTime, float animationDuration, int animationFrames,
                            String animationTrack, boolean animationTimeSet, float lookYaw, float lookPitch, float moveFactor,
                            float yaw, float pitch, float zoom,
                            String item, int frames, float yawStep, int width, int height, boolean help, String clip) {
        this.captureFile = captureFile;
        this.sequenceDir = sequenceDir;
        this.animationSequenceDir = animationSequenceDir;
        this.animationTime = animationTime;
        this.animationDuration = animationDuration;
        this.animationFrames = animationFrames;
        this.animationTrack = animationTrack;
        this.animationTimeSet = animationTimeSet;
        this.lookYaw = lookYaw;
        this.lookPitch = lookPitch;
        this.moveFactor = moveFactor;
        this.yaw = yaw;
        this.pitch = pitch;
        this.zoom = zoom;
        this.item = item;
        this.frames = frames;
        this.yawStep = yawStep;
        this.width = width;
        this.height = height;
        this.help = help;
        this.clip = clip;
    }

    public boolean isCapture() {
        return captureFile != null || sequenceDir != null || animationSequenceDir != null || rigProbeDir != null || walkCheckDir!=null;
    }

    public static String usage() {
        return """
                Hidden model preview (no world, no server, no saved settings):
                  ./run-dev.sh --model-preview
                    Interactive visible window. ESC quit, drag/arrow keys orbit, wheel or +/- zoom,
                    R reset view, Tab/] next item, Shift+Tab/[ previous item, F12 screenshot.
                    Space pause/play animation, ,/. step one fixed frame. Camera stays fixed unless orbited.
                  ./run-dev.sh --model-preview --capture target/model-preview-captures/front.png
                    Hidden single-frame capture; exits after writing the PNG.
                  ./run-dev.sh --model-preview --sequence target/model-preview-captures/sequence --frames 12
                    Hidden deterministic CAMERA ORBIT sequence (frame-000.png, ...); pose stays frozen.
                  ./run-dev.sh --model-preview --animation-sequence target/model-preview-captures/animation --animation-frames 4
                    Hidden ANIMATION-TIME sequence with a FIXED camera: frame-000.png onward plus
                    timeline.json mapping each file to its time/progress. Default duration 2s, 4 frames
                    at 0%, 25%, 50%, 75%. Use --animation-frames 16 for a dense motion check.
                  ./run-dev.sh --model-preview --capture out.png --animation-time 0.5
                    Hidden single timed pose at an explicit time; stdout logs time/progress/look.
                Options (after --model-preview): --yaw <deg> --pitch <deg> --zoom <0.5-4>
                  --item <id> --frames <1-60> --yaw-step <deg> --width <px> --height <px>
                  --look-yaw <deg> --look-pitch <deg> (head, separate from camera)
                  --animation-time <sec> --animation-duration <sec> --animation-frames <1-120>
                  --animation-track <diagnostic|look|swing|break|place|throw|bowrelease|bow|block|eat|drink>
                  --move-factor <0-1> (action and movement amplitude) --movement <none|walk|sprint|jump|sneak>
                Walk check: --walk-check <output-dir> captures the imported cycle and idle transitions.
                Rig probe: --rig-probe <output-dir> captures stance and all hinge tests in one session.
                Rig debug: --stance --hinge <elbow.R|elbow.L|knee.R|knee.L> --hinge-degrees <deg> --rig-axes
                Items: empty, diamond_sword, stone, apple, bow, stick, torch, arrow, diamond_pickaxe,
                  snowball, egg, ender_pearl, potion.
                Capture modes use no on-screen text for stable pixels; interactive prints the same controls.
                """;
    }

    public static ModelPreviewArgs parse(String[] args) {
        boolean stance=false,rigAxes=false; String hinge=null; float hingeDegrees=0;
        Path rigProbeDir=null,walkCheckDir=null;
        Path capture = null;
        Path sequence = null;
        Path animationSequence = null;
        float animationTime = 0f;
        boolean animationTimeSet = false;
        float animationDuration = myau.render.model.AnimationSampler.FOUR_FRAME_DURATION_SECONDS;
        int animationFrames = myau.render.model.AnimationSampler.FOUR_FRAME_COUNT;
        String animationTrack = "diagnostic";
        float lookYaw = 0f;
        float lookPitch = 0f;
        float moveFactor = 0f;
        String movement = "none";
        String clip = "walk";
        float yaw = ModelPreviewView.DEFAULT_YAW;
        float pitch = ModelPreviewView.DEFAULT_PITCH;
        float zoom = ModelPreviewView.DEFAULT_ZOOM;
        String item = "diamond_sword";
        int frames = 12;
        float yawStep = 30f;
        int width = 800;
        int height = 800;
        boolean help = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--walk-check" -> walkCheckDir=Path.of(requireValue(args,++i,arg));
                case "--clip" -> clip=requireValue(args,++i,arg);
                case "--rig-probe" -> rigProbeDir=Path.of(requireValue(args,++i,arg));
                case "--stance" -> stance=true;
                case "--rig-axes" -> rigAxes=true;
                case "--hinge" -> hinge=requireValue(args,++i,arg);
                case "--hinge-degrees" -> hingeDegrees=parseFinite(requireValue(args,++i,arg),arg);
                case "--help", "-h", "--usage" -> help = true;
                case "--capture" -> capture = Path.of(requireValue(args, ++i, arg));
                case "--sequence" -> sequence = Path.of(requireValue(args, ++i, arg));
                case "--animation-sequence" -> animationSequence = Path.of(requireValue(args, ++i, arg));
                case "--animation-time" -> { animationTime = parseFinite(requireValue(args, ++i, arg), arg); animationTimeSet = true; }
                case "--animation-duration" -> animationDuration = parseFinite(requireValue(args, ++i, arg), arg);
                case "--animation-frames" -> animationFrames = parseInt(requireValue(args, ++i, arg), arg);
                case "--animation-track" -> animationTrack = requireValue(args, ++i, arg);
                case "--look-yaw" -> lookYaw = parseFinite(requireValue(args, ++i, arg), arg);
                case "--look-pitch" -> lookPitch = parseFinite(requireValue(args, ++i, arg), arg);
                case "--move-factor" -> moveFactor = parseFinite(requireValue(args, ++i, arg), arg);
                case "--movement" -> movement = requireValue(args, ++i, arg);
                case "--yaw" -> yaw = parseFinite(requireValue(args, ++i, arg), arg);
                case "--pitch" -> pitch = parseFinite(requireValue(args, ++i, arg), arg);
                case "--zoom" -> zoom = parseFinite(requireValue(args, ++i, arg), arg);
                case "--yaw-step" -> yawStep = parseFinite(requireValue(args, ++i, arg), arg);
                case "--item" -> item = requireValue(args, ++i, arg);
                case "--frames" -> frames = parseInt(requireValue(args, ++i, arg), arg);
                case "--width" -> width = parseInt(requireValue(args, ++i, arg), arg);
                case "--height" -> height = parseInt(requireValue(args, ++i, arg), arg);
                default -> {
                    String name = arg;
                    String value = null;
                    int eq = arg.indexOf('=');
                    if (eq > 0) {
                        name = arg.substring(0, eq);
                        value = arg.substring(eq + 1);
                    }
                    switch (name) {
                        case "--capture" -> capture = Path.of(requireEqualsValue(value, arg));
                        case "--clip" -> clip = requireEqualsValue(value, arg);
                        case "--sequence" -> sequence = Path.of(requireEqualsValue(value, arg));
                        case "--animation-sequence" -> animationSequence = Path.of(requireEqualsValue(value, arg));
                        case "--animation-time" -> { animationTime = parseFinite(requireEqualsValue(value, arg), arg); animationTimeSet = true; }
                        case "--animation-duration" -> animationDuration = parseFinite(requireEqualsValue(value, arg), arg);
                        case "--animation-frames" -> animationFrames = parseInt(requireEqualsValue(value, arg), arg);
                        case "--animation-track" -> animationTrack = requireEqualsValue(value, arg);
                        case "--look-yaw" -> lookYaw = parseFinite(requireEqualsValue(value, arg), arg);
                        case "--look-pitch" -> lookPitch = parseFinite(requireEqualsValue(value, arg), arg);
                        case "--move-factor" -> moveFactor = parseFinite(requireEqualsValue(value, arg), arg);
                        case "--movement" -> movement = requireEqualsValue(value, arg);
                        case "--yaw" -> yaw = parseFinite(requireEqualsValue(value, arg), arg);
                        case "--pitch" -> pitch = parseFinite(requireEqualsValue(value, arg), arg);
                        case "--zoom" -> zoom = parseFinite(requireEqualsValue(value, arg), arg);
                        case "--yaw-step" -> yawStep = parseFinite(requireEqualsValue(value, arg), arg);
                        case "--item" -> item = requireEqualsValue(value, arg);
                        case "--frames" -> frames = parseInt(requireEqualsValue(value, arg), arg);
                        case "--width" -> width = parseInt(requireEqualsValue(value, arg), arg);
                        case "--height" -> height = parseInt(requireEqualsValue(value, arg), arg);
                        default -> throw new IllegalArgumentException("Unknown model-preview argument: " + arg + ". See --help.");
                    }
                }
            }
        }

        if (help) return new ModelPreviewArgs(null, null, null, animationTime, animationDuration,
                animationFrames, animationTrack, animationTimeSet, lookYaw, lookPitch, moveFactor, yaw, pitch, zoom, item, frames, yawStep, width, height, true, "walk");
        int captureModes = (capture != null ? 1 : 0) + (sequence != null ? 1 : 0) + (animationSequence != null ? 1 : 0) + (rigProbeDir != null ? 1 : 0) + (walkCheckDir!=null?1:0);
        if (captureModes > 1)
            throw new IllegalArgumentException("Use only one of --capture, --sequence or --animation-sequence");
        if (animationTimeSet && capture == null)
            throw new IllegalArgumentException("--animation-time needs --capture; use --animation-sequence for timed series");
        if (!Float.isFinite(lookYaw) || !Float.isFinite(lookPitch))
            throw new IllegalArgumentException("--look-yaw/--look-pitch must be finite numbers");
        if (!Float.isFinite(moveFactor) || moveFactor < 0f || moveFactor > 1f)
            throw new IllegalArgumentException("--move-factor must be a finite number from 0 to 1");
        if (pitch < ModelPreviewView.MIN_PITCH || pitch > ModelPreviewView.MAX_PITCH)
            throw new IllegalArgumentException("--pitch must be between -80 and 80");
        if (zoom < ModelPreviewView.MIN_ZOOM || zoom > ModelPreviewView.MAX_ZOOM)
            throw new IllegalArgumentException("--zoom must be between 0.5 and 4");
        if (!ModelPreviewItems.contains(item)) throw new IllegalArgumentException("Unknown --item: " + item);
        if (frames < 1 || frames > 60) throw new IllegalArgumentException("--frames must be between 1 and 60");
        if (yawStep < -180f || yawStep > 180f) throw new IllegalArgumentException("--yaw-step must be between -180 and 180");
        if (width < 16 || width > 4096 || height < 16 || height > 4096)
            throw new IllegalArgumentException("--width/--height must be between 16 and 4096");
        if (sequence != null && sequence.toString().isBlank()) throw new IllegalArgumentException("--sequence needs a directory path");
        if (animationSequence != null && animationSequence.toString().isBlank())
            throw new IllegalArgumentException("--animation-sequence needs a directory path");
        if (!"diagnostic".equals(animationTrack) && !"look".equals(animationTrack) && !"idle".equals(animationTrack)
                && !myau.render.model.GlaceonActionMotion.isActionTrack(animationTrack))
            throw new IllegalArgumentException("Unknown --animation-track: " + animationTrack);
        try {
            myau.render.model.AnimationSampler.requireDuration(animationDuration);
            myau.render.model.AnimationSampler.requireCount(animationFrames);
            if (!Float.isFinite(animationTime)) throw new IllegalArgumentException("Animation time must be a finite number");
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException(failure.getMessage());
        }
        if (capture != null && !capture.toString().endsWith(".png")) throw new IllegalArgumentException("--capture needs a .png file path");
        if (!java.util.Set.of("none", "walk", "sprint", "jump", "sneak").contains(movement))
            throw new IllegalArgumentException("Unknown --movement: " + movement);
        ModelPreviewArgs result = new ModelPreviewArgs(capture, sequence, animationSequence, animationTime, animationDuration,
                animationFrames, animationTrack, animationTimeSet, lookYaw, lookPitch, moveFactor, yaw, pitch, zoom, item, frames, yawStep, width, height, false, clip);
        if(hinge!=null && !java.util.Set.of("elbow.R","elbow.L","knee.R","knee.L").contains(hinge)) throw new IllegalArgumentException("Unknown hinge: "+hinge);
        if(hinge==null && hingeDegrees!=0) throw new IllegalArgumentException("--hinge-degrees requires --hinge");
        if(rigAxes && !stance && hinge==null) throw new IllegalArgumentException("--rig-axes requires --stance or --hinge");
        result.walkCheckDir=walkCheckDir;
        result.rigProbeDir=rigProbeDir;
        result.stance=stance||hinge!=null; result.hinge=hinge; result.hingeDegrees=hingeDegrees; result.rigAxes=rigAxes;
        result.movement = movement;
        return result;
    }

    private static String requireValue(String[] args, int i, String name) {
        if (i >= args.length || args[i].startsWith("--")) throw new IllegalArgumentException(name + " needs a value");
        return args[i];
    }

    private static String requireEqualsValue(String value, String arg) {
        if (value == null || value.isEmpty()) throw new IllegalArgumentException("Missing value: " + arg);
        return value;
    }

    private static float parseFinite(String value, String name) {
        try {
            float parsed = Float.parseFloat(value);
            if (!Float.isFinite(parsed)) throw new IllegalArgumentException(name + " must be a finite number");
            return parsed;
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException(name + " must be a finite number");
        }
    }

    private static int parseInt(String value, String name) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
    }
}
