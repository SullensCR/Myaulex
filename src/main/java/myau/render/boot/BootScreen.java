package myau.render.boot;

import myau.Myau;
import myau.render.ui.UiRenderer;
import myau.render.ui.UiMotion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import org.apache.logging.log4j.LogManager;
import myau.platform.Display;
import org.lwjgl.opengl.GL11;

/** Client-thread startup adapter; all boot resources are released when initialization finishes. */
public final class BootScreen {
    private static Minecraft minecraft;
    private static boolean available;
    private static boolean starting;
    private static boolean failureLogged;
    private static String message = "Starting Minecraft";
    private static int percent;
    private static long lastRenderNanos;
    private static final long FADE_DURATION_NANOS = 250_000_000L;

    private BootScreen() {}

    public static void start(Minecraft client) {
        minecraft = client;
        available = true;
        starting = true;
        failureLogged = false;
        lastRenderNanos = 0L;
        draw("Starting Minecraft", 0, System.nanoTime());
    }

    public static void progress(String label, int completed, int total) {
        if (!starting || !minecraft.isCallingFromMinecraftThread()) return;
        draw("Starting Minecraft", milestonePercent(completed, total), System.nanoTime());
    }

    public static void complete() {
        if (!starting) return;
        try {
            long duration = fadeDurationNanos();
            if (duration > 0) {
                progress("Starting Minecraft", 1, 1);
                fadeOut(duration);
            }
        } catch (RuntimeException | LinkageError failure) {
            disable(failure);
        } finally {
            starting = false;
            available = false;
            minecraft = null;
            message = "Starting Minecraft";
            percent = 0;
            lastRenderNanos = 0;
            BootScene.release();
            // Startup is the only renderer consumer so far; later screens initialize it lazily again.
            Myau.renderer().invalidateResources();
        }
    }

    public static boolean isActive() {
        return available;
    }

    /** Redraws the current real milestone so long startup callbacks keep the spinner moving. */
    public static boolean pulse() {
        if (!available || !starting || !minecraft.isCallingFromMinecraftThread()) return false;
        long now = System.nanoTime();
        return now - lastRenderNanos < 16_000_000L || draw(message, percent, now);
    }

    static int milestonePercent(int completed, int total) {
        return total <= 0 ? -1 : (int)(Math.min(total, Math.max(0L, completed)) * 100L / total);
    }

    static long fadeDurationNanos() {
        boolean reduceMotion = Myau.ready() && Myau.settings().reduceMotion.getValue();
        return fadeDurationNanos(reduceMotion);
    }

    static long fadeDurationNanos(boolean reduceMotion) {
        return UiMotion.duration(UiMotion.policy(reduceMotion), 250, false) * 1_000_000L;
    }

    static float fadeAlpha(long elapsedNanos) { return fadeAlpha(elapsedNanos, FADE_DURATION_NANOS); }

    static float fadeAlpha(long elapsedNanos, long durationNanos) {
        if (durationNanos <= 0) return 0;
        float t = Math.max(0, Math.min(1, elapsedNanos / (float)durationNanos));
        return 1 - t * t * (3 - 2 * t);
    }

    private static void fadeOut(long durationNanos) {
        if (!available || !Display.isCreated() || !minecraft.isCallingFromMinecraftThread()) return;
        long startedAt = System.nanoTime();
        while (available && Display.isCreated() && !Display.isCloseRequested()) {
            long now = System.nanoTime();
            float opacity = fadeAlpha(now - startedAt, durationNanos);
            if (!draw(message, percent, now, opacity) || opacity == 0) return;
        }
    }

    private static boolean draw(String label, int value, long now) {
        return draw(label, value, now, 1f);
    }

    private static boolean draw(String label, int value, long now, float loadingOpacity) {
        if (!available || minecraft == null) return false;
        boolean entered = false;
        int framebuffer = 0;
        boolean framebufferSaved = false;
        try {
            if (OpenGlHelper.framebufferSupported) {
                framebuffer = GL11.glGetInteger(0x8CA6);
                framebufferSaved = true;
            }
            message = label;
            percent = value;
            UiRenderer renderer = Myau.renderer();
            if (renderer.surface() == null) {
                renderer.enterSurface(UiRenderer.Surface.BOOT, minecraft);
                entered = true;
            }
            if (OpenGlHelper.framebufferSupported) {
                OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, 0);
            }
            int width = minecraft.displayWidth;
            int height = minecraft.displayHeight;
            if (starting && Display.isCreated()) {
                width = Math.max(1, Display.getWidth());
                height = Math.max(1, Display.getHeight());
            }
            BootScene.render(renderer, width, height,
                    message, percent, now, loadingOpacity);
            minecraft.updateBootDisplay();
            lastRenderNanos = now;
        } catch (RuntimeException | LinkageError failure) {
            disable(failure);
            return false;
        } finally {
            if (framebufferSaved) {
                try {
                    OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, framebuffer);
                } catch (RuntimeException | LinkageError failure) {
                    disable(failure);
                }
            }
            if (entered) {
                try {
                    Myau.renderer().leaveSurface();
                } catch (RuntimeException | LinkageError failure) {
                    disable(failure);
                }
            }
        }
        return available;
    }

    private static void disable(Throwable failure) {
        available = false;
        if (!failureLogged) {
            failureLogged = true;
            LogManager.getLogger("Myaulex").warn("Boot renderer failed; keeping vanilla splash fallback", failure);
        }
    }
}
