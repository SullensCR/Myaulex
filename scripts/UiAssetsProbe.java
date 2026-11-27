package myau.render.ui;

import myau.platform.GlfwProbeContext;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.opengl.GL11;

/** Exercises cache reuse and GPU release without a game, account provider or network. */
public final class UiAssetsProbe {
    public static void main(String[] args) throws Exception {
        try (var context = new GlfwProbeContext(854, 480); var ui = new UiRenderer()) {
            OpenGlHelper.initializeTextures();
            var paths = UiAssets.essentialImages();
            java.util.concurrent.CompletableFuture.allOf(paths.stream().map(UiAssets::request)
                    .toArray(java.util.concurrent.CompletableFuture[]::new)).join();
            draw(ui, paths);
            int uploads = ui.imageUploads();
            draw(ui, paths);
            if (ui.imageUploads() != uploads) throw new AssertionError("Shared images uploaded twice");
            ui.releaseImage(UiAssets.image(paths.get(0)));
            draw(ui, paths);
            if (ui.imageUploads() != uploads + 1) throw new AssertionError("Released image was not uploaded again");
            ui.beginFrame(854, 480, 854, 480);
            try {
                myau.render.accounts.AccountPanelScene.warmupFonts(ui);
                myau.render.serverlist.ServerListScene.warmupFonts(ui);
                myau.render.clickgui.ClickGuiScene.warmupFonts(ui);
                UiDialog.surface(ui, new UiRect(50, 50, 244, 142), UiDialog.DIALOG);
            } finally { ui.endFrame(); }
            if (GL11.glGetError() != GL11.GL_NO_ERROR) throw new AssertionError("UI preparation left an OpenGL error");
            System.out.println("Shared UI cache: " + paths.size() + " images reused; GPU release/re-upload and popup/font warm-up passed");
        } finally { UiAssets.unload(); }
    }
    private static void draw(UiRenderer ui, java.util.List<String> paths) {
        ui.beginFrame(854, 480, 854, 480);
        try { for (String path : paths) ui.image(UiAssets.image(path), 0, 0, 1, 1, 0); }
        finally { ui.endFrame(); }
    }
}
