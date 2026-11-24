package myau.render.character.preview;

import java.nio.file.Path;
import myau.render.model.preview.ModelPreviewItems;

final class PreviewArgs {
    Path capture, sequence, animationSequence;
    String clip = "auto", action, item = "diamond_sword";
    float yaw, pitch = 10, zoom = 1, yawStep = 30, lookYaw, lookPitch, time, duration = 2, warmupSeconds = 2;
    int width = 800, height = 800, frames = 4, animationFrames = 4;
    boolean help;

    static PreviewArgs parse(String[] args) {
        PreviewArgs result = new PreviewArgs();
        for (int i = 0; i < args.length; i++) {
            String key = args[i];
            if (key.equals("--help") || key.equals("-h") || key.equals("--usage")) { result.help = true; continue; }
            int equals = key.indexOf('=');
            String value;
            if (equals > 0) { value = key.substring(equals + 1); key = key.substring(0, equals); }
            else {
                if (i + 1 >= args.length || args[i + 1].startsWith("--")) throw new IllegalArgumentException("Missing value for " + key);
                value = args[++i];
            }
            try {
                switch (key) {
                    case "--capture" -> result.capture = Path.of(value);
                    case "--sequence" -> result.sequence = Path.of(value);
                    case "--animation-sequence" -> result.animationSequence = Path.of(value);
                    case "--clip" -> result.clip = value;
                    case "--action" -> result.action = value.equalsIgnoreCase("none") ? null : value;
                    case "--item" -> result.item = value;
                    case "--yaw" -> result.yaw = Float.parseFloat(value);
                    case "--yaw-step" -> result.yawStep = Float.parseFloat(value);
                    case "--pitch" -> result.pitch = Float.parseFloat(value);
                    case "--zoom" -> result.zoom = Float.parseFloat(value);
                    case "--look-yaw" -> result.lookYaw = Float.parseFloat(value);
                    case "--look-pitch" -> result.lookPitch = Float.parseFloat(value);
                    case "--animation-time" -> result.time = Float.parseFloat(value);
                    case "--animation-duration" -> result.duration = Float.parseFloat(value);
                    case "--spring-warmup" -> result.warmupSeconds = Float.parseFloat(value);
                    case "--frames" -> result.frames = Integer.parseInt(value);
                    case "--animation-frames" -> result.animationFrames = Integer.parseInt(value);
                    case "--width" -> result.width = Integer.parseInt(value);
                    case "--height" -> result.height = Integer.parseInt(value);
                    default -> throw new IllegalArgumentException("Unknown option: " + key);
                }
            } catch (NumberFormatException ex) { throw new IllegalArgumentException("Invalid number for " + key); }
        }
        if (result.help) return result;
        if (result.clip.equalsIgnoreCase("auto")) result.clip = "auto";
        int modes = (result.capture != null ? 1 : 0) + (result.sequence != null ? 1 : 0) + (result.animationSequence != null ? 1 : 0);
        if (modes > 1) throw new IllegalArgumentException("Choose one of --capture, --sequence or --animation-sequence");
        if (result.sequence != null && result.sequence.toString().isBlank()) throw new IllegalArgumentException("--sequence needs a directory");
        if (result.animationSequence != null && result.animationSequence.toString().isBlank()) throw new IllegalArgumentException("--animation-sequence needs a directory");
        if (result.capture != null && !result.capture.toString().toLowerCase(java.util.Locale.ROOT).endsWith(".png"))
            throw new IllegalArgumentException("--capture needs a .png path");
        if (!ModelPreviewItems.contains(result.item)) throw new IllegalArgumentException("Unknown item: " + result.item);
        if (!finite(result.yaw, result.pitch, result.zoom, result.yawStep, result.lookYaw, result.lookPitch, result.time, result.duration, result.warmupSeconds)
                || result.pitch < -80 || result.pitch > 80 || result.zoom < .5f || result.zoom > 4
                || result.yawStep < -180 || result.yawStep > 180 || result.time < 0 || result.duration <= 0 || result.duration > 60
                || result.warmupSeconds < 0 || result.warmupSeconds > 60)
            throw new IllegalArgumentException("Invalid camera or animation timing");
        if (result.width < 16 || result.width > 4096 || result.height < 16 || result.height > 4096)
            throw new IllegalArgumentException("Preview dimensions must be between 16 and 4096");
        if (result.frames < 1 || result.frames > 60 || result.animationFrames < 1 || result.animationFrames > 120)
            throw new IllegalArgumentException("Frame count is outside its supported range");
        return result;
    }

    private static boolean finite(float... values) {
        for (float value : values) if (!Float.isFinite(value)) return false;
        return true;
    }
}
