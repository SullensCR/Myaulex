package myau.render.model.preview;

/** Orbit/zoom state for the hidden model preview. Rendering-free for headless tests. */
public final class ModelPreviewView {
    public static final float DEFAULT_YAW = 0f;
    public static final float DEFAULT_PITCH = 10f;
    public static final float DEFAULT_ZOOM = 1f;
    public static final float MIN_PITCH = -80f;
    public static final float MAX_PITCH = 80f;
    public static final float MIN_ZOOM = 0.5f;
    public static final float MAX_ZOOM = 4f;

    private float yaw;
    private float pitch;
    private float zoom;

    public ModelPreviewView(float yaw, float pitch, float zoom) {
        this.yaw = normalizeYaw(yaw);
        this.pitch = clampPitch(pitch);
        this.zoom = clampZoom(zoom);
    }

    public float yaw() {
        return yaw;
    }

    public float pitch() {
        return pitch;
    }

    public float zoom() {
        return zoom;
    }

    public void orbit(float deltaYaw, float deltaPitch) {
        yaw = normalizeYaw(yaw + deltaYaw);
        pitch = clampPitch(pitch + deltaPitch);
    }

    /** Zoom >1 moves closer; controls pass the next absolute zoom or a factor. */
    public void zoomBy(float factor) {
        if (!Float.isFinite(factor) || factor <= 0) throw new IllegalArgumentException("Zoom factor must be positive");
        zoom = clampZoom(zoom * factor);
    }

    public void zoomTo(float value) {
        zoom = clampZoom(value);
    }

    public void reset() {
        yaw = DEFAULT_YAW;
        pitch = DEFAULT_PITCH;
        zoom = DEFAULT_ZOOM;
    }

    static float normalizeYaw(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Yaw must be a finite number");
        float normalized = ((value + 180f) % 360f + 360f) % 360f - 180f;
        // Keep -180 as 180 for a stable representation of the wrap point.
        return normalized == -180f ? 180f : normalized;
    }

    static float clampPitch(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Pitch must be a finite number");
        return Math.max(MIN_PITCH, Math.min(MAX_PITCH, value));
    }

    static float clampZoom(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Zoom must be a finite number");
        return Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, value));
    }
}
