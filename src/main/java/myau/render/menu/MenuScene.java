package myau.render.menu;

import myau.render.ui.UiTooltip;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.Map;
import javax.imageio.ImageIO;
import myau.Myau;
import myau.account.AccountManager;
import myau.render.font.TextEngine;
import myau.render.boot.BootArtwork;
import myau.render.ui.UiRect;
import myau.render.ui.UiRenderer;
import myau.render.ui.UiMotion;

/** Welcome + Main menu, Figma 107:3. Text and controls remain native renderer content. */
public final class MenuScene {
    private static final TextEngine.Style WELCOME = new TextEngine.Style("sn-pro", 20, Map.of("wght", 700f));
    private static final TextEngine.Style BUTTON = new TextEngine.Style("varela-round", 13, Map.of());
    private static final TextEngine.Style HINT = new TextEngine.Style("varela-round", 9, Map.of());
    private static final TextEngine.Style ACCOUNT = new TextEngine.Style("google-sans-flex", 10, Map.of("opsz", 18f, "wght", 400f));
    private static final TextEngine.Style VERSION = new TextEngine.Style("fredoka", 10, Map.of("wght", 400f));
    private BufferedImage cat, shadow;
    private int catPixels;
    private final BufferedImage discord = image("discord.png"), close = image("close.png");
    private final myau.render.ui.UiTooltipGroup logoutTooltip = new myau.render.ui.UiTooltipGroup();

    public MenuState.Layout render(UiRenderer ui,MenuState state,MenuState.Layout layout,float mouseX,float mouseY,long nowNanos) {
        AccountManager account=Myau.account();
        String accountLabel=account!=null&&account.isGuest()?"Guest · MyaulexUser"
                :account!=null&&account.isOffline()?"Offline · MyaulexUser":"Logged in as "+state.username();
        layout=state.accountLayout(layout,ui.textWidth(accountLabel,ACCOUNT));
        ui.beginLayer(0);
        ui.gradient(0, 0, layout.width(), layout.height(), 0, 0xff191b2a, 0xff141628);
        UiRect slot = layout.cat();
        int pixels = Math.max(1, Math.min(1816, Math.round(slot.height() * layout.scale())));
        if (cat == null || catPixels != pixels) {
            cat = BootArtwork.cat(pixels);
            shadow = BootArtwork.catShadow(pixels);
            catPixels = pixels;
        }
        float artworkScale = slot.height() / catPixels;
        int padding = (int) Math.ceil(3 * (2.5f * catPixels / 150f));
        ui.image(shadow, slot.x() - padding * artworkScale, slot.y() - padding * artworkScale,
                shadow.getWidth() * artworkScale, shadow.getHeight() * artworkScale, 0);
        ui.image(cat, slot.x(), slot.y(), slot.width(), slot.height(), 0);
        MenuState.Control hover = state.hit(layout, mouseX, mouseY, nowNanos);
        float offset = state.controlOffset(nowNanos);
        ui.beginComposite(state.panelOpacity(nowNanos));
        try {
        if (!state.loggedIn()) {
            String title = "Welcome to Myaulex!";
            float x = layout.centerX() - ui.textWidth(title, WELCOME) / 2, baseline = layout.contentY() + 101;
            ui.textShadow(title, x, baseline, WELCOME, 5.5f, 0x87d5d7ff);
            ui.text(title, x, baseline, WELCOME, 0xffd5d7ff);
        }
        for (MenuState.Control control : layout.controls()) {
            MenuState.Action action = control.action();
            UiRect original = control.bounds();
            boolean hovered = hover != null && hover.action() == action || state.keyboardFocus() && action==state.focused(layout);
            float hoverAmount = state.hoverProgress(action, hovered, nowNanos);
            float pressAmount = state.pressProgress(action, nowNanos);
            UiRect r = moved(original, offset);
            if (action == MenuState.Action.LOGOUT) {
                centered(ui, accountLabel, layout.centerX(), layout.footerBaseline() - 18.5f + offset, ACCOUNT, 0x80a6aaff);
            } else {
                boolean play = action == MenuState.Action.PLAY, quit = action == MenuState.Action.QUIT;
                ui.shadow(r.x(), r.y(), r.width(), r.height(), r.height() / 2, 0, 2, 0, 2*(1-pressAmount), UiMotion.alpha(0x60000000,.65f+.35f*hoverAmount));
                ui.gradient(r.x(), r.y(), r.width(), r.height(), r.height() / 2,
                        quit ? 0xff292c4e : play ? 0xff8083d5 : 0xff8589e1,
                        quit ? 0xff212346 : play ? 0xffbbbeff : 0xff6d6fa9);
                ui.rect(r.x(),r.y(),r.width(),r.height(),r.height()/2,UiMotion.alpha(0x16ffffff,hoverAmount));
                ui.rect(r.x(),r.y(),r.width(),r.height(),r.height()/2,UiMotion.alpha(0x60151b3a,pressAmount));
                if (quit) ui.image(close, r.x() + 5, r.y() + 5, 18, 18, 0);
                else if (action == MenuState.Action.LOGIN) {
                    if (account != null && account.isWaiting()) {
                        centered(ui, "Cancel login", r.x() + r.width() / 2, r.y() + 13.5f, BUTTON, 0xff121339);
                    } else {
                        ui.image(discord, r.x() + 20, r.y() + 5, 12, 9, 0);
                        ui.text("Login with Discord", r.x() + 37, r.y() + 13.5f, BUTTON, 0xff121339);
                    }
                } else centered(ui, play ? "Play" : "Settings", r.x() + r.width() / 2, r.y() + 13.5f, BUTTON, 0xff121339);
            }
            if (hoverAmount > 0) ui.border(r.x() - 1, r.y() - 1, r.width() + 2, r.height() + 2,
                    r.height() / 2 + 1, 1, UiMotion.alpha(0xaab8baff, hoverAmount));

        }
        if (!state.loggedIn()) {
            AccountManager.Snapshot snapshot=account==null?null:account.snapshot();
            String message=accountMessage(snapshot);
            if (message != null) {
                int color=snapshot!=null
                        && (snapshot.status()==AccountManager.Status.ERROR
                        || snapshot.status()==AccountManager.Status.SIGNED_OUT)
                        ? 0xffff9aa8 : 0xff8d91ce;
                centered(ui, message, layout.centerX(), layout.contentY() + 332 + offset, HINT, color);
            }
        }
        boolean logoutHover=state.loggedIn() && !state.busy() && (hover!=null && hover.action()==MenuState.Action.LOGOUT
                || state.keyboardFocus() && state.focused(layout)==MenuState.Action.LOGOUT);
        String logoutLabel=account!=null&&(account.isGuest()||account.isOffline())?"Click to sign in":"Click to logout";
        if (logoutHover) logoutTooltip.label(MenuState.Action.LOGOUT,logoutLabel,
                layout.centerX(),layout.footerBaseline()-22+offset,true);
        logoutTooltip.update(nowNanos,state.motionMode());
        if (logoutTooltip.visible()) {
            ui.beginLayer(1);
            logoutTooltip.draw(ui,layout.width(),layout.height());
        }
        } finally { ui.endComposite(); }
        TextEngine.Style version = new TextEngine.Style(VERSION.font(), VERSION.size() * layout.brandScale(), VERSION.axes());
        centered(ui,"Myaulex "+Myau.displayVersion,layout.centerX(),layout.footerBaseline(),version,0xff5f6586);
        return layout;
    }

    private static String accountMessage(AccountManager.Snapshot account) {
        if (account == null || account.status() == AccountManager.Status.SIGNED_IN) {
            return null;
        }
        if (account.status() == AccountManager.Status.RESTORING) {
            return "Checking saved sign-in...";
        }
        return account.message();
    }

    private static UiRect moved(UiRect r, float dy) { return new UiRect(r.x(), r.y() + dy, r.width(), r.height()); }

    private static void centered(UiRenderer ui, String text, float x, float baseline, TextEngine.Style style, int color) {
        ui.text(text, x - ui.textWidth(text, style) / 2, baseline, style, color);
    }

    private static BufferedImage image(String name) {
        try (var input = MenuScene.class.getResourceAsStream("/assets/myau/menu/" + name)) {
            if (input == null) throw new IllegalStateException("Missing menu asset: " + name);
            BufferedImage bitmap = ImageIO.read(input);
            if (bitmap == null) throw new IllegalStateException("Invalid menu asset: " + name);
            return bitmap;
        } catch (IOException failure) { throw new IllegalStateException("Cannot read menu asset: " + name, failure); }
    }
}
