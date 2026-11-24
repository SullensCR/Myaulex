package myau.module.modules.visuals;

import myau.module.Module;
import net.minecraft.client.Minecraft;

/**
 * Camera zoom: enabling targets the minimum FOV while the wheel nudges the
 * target, and the rendered FOV eases toward it in both directions.
 */
public final class Zoom extends Module {
    /** Vanilla's minimum FOV slider value. */
    private static final float MIN_FOV = 30.0F;
    private static final float SCROLL_STEP = 5.0F;
    private static final float EASE_RATE = 16.0F;
    private static final long MAX_STEP_NANOS = 100_000_000L;

    private float targetFov = MIN_FOV;
    private float renderedFov = Float.NaN;
    private long lastNanos;

    public Zoom() { super("Zoom", false); }

    @Override
    public void onEnabled() {
        targetFov = MIN_FOV;
        lastNanos = 0L;
    }

    @Override
    public void onDisabled() {
        lastNanos = 0L;
    }

    @Override
    public void resetSession() {
        super.resetSession();
        targetFov = MIN_FOV;
        renderedFov = Float.NaN;
        lastNanos = 0L;
    }

    /** Renderer hook; returning the configured FOV leaves the camera untouched. */
    public float cameraFov(float configuredFov) {
        if (!Float.isFinite(configuredFov)) return configuredFov;
        long now = System.nanoTime();
        if (Float.isNaN(renderedFov)) {
            renderedFov = configuredFov;
            lastNanos = now;
            return configuredFov;
        }

        float target = isOperational() ? targetFov : configuredFov;
        long previous = lastNanos;
        lastNanos = now;
        double elapsed = previous == 0L ? 0.0D
                : Math.min(MAX_STEP_NANOS, Math.max(0L, now - previous)) * 1.0e-9D;
        renderedFov += (target - renderedFov) * (float) (1.0D - Math.exp(-EASE_RATE * elapsed));

        if (!isOperational() && Math.abs(renderedFov - configuredFov) < 0.01F) {
            renderedFov = Float.NaN;
            return configuredFov;
        }
        return renderedFov;
    }

    /** @return true when the wheel notch adjusted the zoom instead of the hotbar. */
    public boolean scroll(int direction) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (!isOperational() || direction == 0 || minecraft == null) return false;
        float maximum = Math.max(MIN_FOV, minecraft.gameSettings.fovSetting);
        targetFov = Math.max(MIN_FOV, Math.min(maximum,
                targetFov - Math.signum(direction) * SCROLL_STEP));
        return true;
    }

    @Override
    public String[] getSuffix() {
        return new String[]{Math.round(targetFov) + "°"};
    }
}
