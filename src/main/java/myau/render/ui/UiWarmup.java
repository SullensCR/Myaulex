package myau.render.ui;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import myau.Myau;
import myau.render.boot.BootScreen;
import myau.render.font.TextEngine;
import net.minecraft.client.Minecraft;

/** The boot screen remains visible until CPU preparation and render-thread uploads finish. */
public final class UiWarmup {
    private static List<String> paths = List.of();
    private static CompletableFuture<Void> decoded;
    private UiWarmup() {}

    public static void start() {
        paths = UiAssets.essentialImages();
        decoded = CompletableFuture.allOf(paths.stream().map(UiAssets::request).toArray(CompletableFuture[]::new));
    }

    public static void run(Minecraft client) {
        if (decoded == null) start();
        while (!decoded.isDone()) {
            BootScreen.pulse();
            java.util.concurrent.locks.LockSupport.parkNanos(2_000_000L);
        }
        decoded.join();
        var accounts = myau.render.accounts.AccountAssets.shared();
        var fallback = accounts.prepareFallback();
        while (!fallback.isDone()) {
            BootScreen.pulse();
            java.util.concurrent.locks.LockSupport.parkNanos(2_000_000L);
        }
        accounts.acceptFallback(fallback.join());
        var panels = new java.util.ArrayList<UiRect>();
        for (int height : new int[]{95, 142, 163, 188, 232, 342}) panels.add(new UiRect(0, 0, 244, height));
        panels.add(new UiRect(0, 0, 280, 284));
        panels.add(new UiRect(0, 0, 320, 431));
        var masks = CompletableFuture.allOf(panels.stream()
                .map(panel -> UiDialogSkin.prepare(panel, client.displayHeight / 480f, true, false))
                .toArray(CompletableFuture[]::new));
        while (!masks.isDone()) {
            BootScreen.pulse();
            java.util.concurrent.locks.LockSupport.parkNanos(2_000_000L);
        }
        masks.join();
        UiRenderer ui = Myau.renderer();
        ui.enterSurface(UiRenderer.Surface.BOOT, client);
        try {
            for (String path : paths) {
                ui.beginFrame(client.displayWidth, client.displayHeight, 854, 480);
                try { ui.image(UiAssets.image(path), 0, 0, 1, 1, 0); }
                finally { ui.endFrame(); }
                BootScreen.progress("Starting Minecraft", 6, 7);
            }
            ui.beginFrame(client.displayWidth, client.displayHeight, 854, 480);
            try {
                myau.render.accounts.AccountPanelScene.warmupFonts(ui);
                myau.render.serverlist.ServerListScene.warmupFonts(ui);
                myau.render.clickgui.ClickGuiScene.warmupFonts(ui);
                for (TextEngine.Style style : List.of(UiDialog.TITLE, UiDialog.DESCRIPTION,
                        UiDialog.LABEL, UiDialog.INPUT, UiDialog.BUTTON_TEXT)) font(ui, style);
                for (UiRect panel : panels) UiDialog.surface(ui, panel, UiDialog.DIALOG);
                ui.image(fallback.join(), 0, 0, 26, 26, 0);
            } finally { ui.endFrame(); }
            BootScreen.progress("Starting Minecraft", 1, 1);
        } finally { ui.leaveSurface(); decoded = null; paths = List.of(); }
    }

    public static void font(UiRenderer ui, TextEngine.Style style) {
        ui.text("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789 .,:;!?+-_/()[]%", 0, 32, style, 0xffffffff);
    }
}
