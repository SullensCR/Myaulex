package myau.render.menu;

import java.io.IOException;
import myau.Myau;
import myau.account.AccountManager;
import myau.config.Config;
import myau.render.ui.UiRenderer;
import myau.render.ui.UiSounds;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiOptions;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.GuiConnecting;
import org.apache.logging.log4j.LogManager;

/** One landing screen with a persisted Welcome gate; its local account does not replace the game session. */
public final class MenuScreen extends GuiScreen {
    private final GuestShortcut guestShortcut = new GuestShortcut();
    private final MenuState state = new MenuState(Myau.settings());
    private final String startupServer;
    private final int startupPort;
    private boolean pendingConnection;
    private MenuScene scene;
    private boolean renderFailed;
    private MenuState.Layout presented;
    private long presentedAt;

    public MenuScreen() { this(null, 0); }

    public MenuScreen(String startupServer, int startupPort) {
        this.startupServer = startupServer;
        this.startupPort = startupPort;
        pendingConnection = startupServer != null;
    }

    @Override public void initGui() { state.enter(System.nanoTime()); state.releaseInput();presented=null; }

    @Override public void updateScreen() {
        long now = System.nanoTime();
        syncAccount(now);
        if (pendingConnection && state.welcomeCompleted()) {
            pendingConnection = false;
            state.cancelPending();
            mc.displayGuiScreen(new GuiConnecting(this, mc, startupServer, startupPort));
            return;
        }
        finishNavigation(state.update(now));
    }

    @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        if (renderFailed) return;
        UiRenderer ui = Myau.renderer();
        boolean frame = false;
        ui.enterSurface(UiRenderer.Surface.SCREEN, this);
        try {
            if (scene == null) scene = new MenuScene();
            MenuState.Layout layout = state.layout(mc.displayWidth, mc.displayHeight);
            ui.beginFrame(mc.displayWidth, mc.displayHeight, layout.width(), layout.height());
            frame = true;
            long now = System.nanoTime();
            layout=scene.render(ui,state,layout,physicalX(mouseX)/layout.scale(),physicalY(mouseY)/layout.scale(),now);
            presented=layout;presentedAt=now;
        } catch (RuntimeException | LinkageError failure) {
            failed(failure);
        } finally {
            try { if (frame) ui.endFrame(); }
            catch (RuntimeException failure) { failed(failure); }
            finally { ui.leaveSurface(); }
        }
        if (renderFailed) mc.displayGuiScreen(new GuiMainMenu(true));
        else finishNavigation(state.update(System.nanoTime()));
    }

    @Override protected void mouseClicked(int x, int y, int button) throws IOException {
        if(presented==null) return;
        long now=System.nanoTime();
        act(state.click(presented,physicalX(x)/presented.scale(),physicalY(y)/presented.scale(),button,presentedAt,now),now);
    }

    @Override protected void keyTyped(char character, int code) {
        if(presented==null || state.busy()) return;
        if (code == myau.platform.Keyboard.KEY_ESCAPE && Myau.account() != null && Myau.account().isWaiting()) {
            Myau.account().cancelLogin();
            guestShortcut.reset();
            UiSounds.play(UiSounds.Cue.TAP);
            return;
        }
        long now = System.nanoTime();
        if (!state.loggedIn() && code == myau.platform.Keyboard.KEY_ESCAPE) {
            if (guestShortcut.press(now, myau.platform.Keyboard.isRepeatEvent())) {
                mc.displayGuiScreen(new net.minecraft.client.gui.GuiYesNo((yes, id) -> {
                    if (yes && Myau.account() != null) Myau.account().useGuest();
                    mc.displayGuiScreen(this);
                }, "Continue without an account?", "Guest mode stays enabled until you choose sign-in from the account label above Myaulex V2. Guest sessions are unverified.", "Use guest mode", "Keep sign-in", 0));
            }
            return;
        }
        guestShortcut.reset();
        MenuState.Action action = state.key(presented, code, isShiftKeyDown(), now);
        if (action != null) act(action, now);
        else if (code == myau.platform.Keyboard.KEY_TAB || code == myau.platform.Keyboard.KEY_UP
                || code == myau.platform.Keyboard.KEY_DOWN) UiSounds.play(UiSounds.Cue.TAP);
    }

    @Override protected void mouseReleased(int x, int y, int button) {
        super.mouseReleased(x, y, button);
        state.releasePress(System.nanoTime());
    }

    private void act(MenuState.Action action, long now) {
        if (action == null || renderFailed || state.busy()) return;
        switch (action) {
            case LOGIN -> {
                AccountManager account = Myau.account();
                if (account == null) return;
                if (account.isWaiting()) {
                    account.cancelLogin();
                    UiSounds.play(UiSounds.Cue.TAP);
                } else {
                    account.login();
                    UiSounds.play(UiSounds.Cue.ON);
                }
                state.releaseInput();
            }
            case LOGOUT -> {
                AccountManager account = Myau.account();
                if (account != null) {
                    if (account.isGuest() || account.isOffline()) account.openLogin();
                    else account.logout();
                }
                Myau.settings().setWelcomeCompleted(false);
                Myau.settings().clearAccount();
                Config.savePersistent();
                state.beginAccountSwap(false, Myau.settings().username(), now);
                UiSounds.play(UiSounds.Cue.OFF);
                state.releaseInput();
            }
            case PLAY, SETTINGS, QUIT, CLICKGUI, LAB -> {
                state.beginNavigation(action, now);
                UiSounds.play(action == MenuState.Action.QUIT ? UiSounds.Cue.CLOSE : UiSounds.Cue.OPEN);
            }
        }
        if (Myau.settings().reduceMotion.getValue()) finishNavigation(state.update(now));
    }

    private void syncAccount(long now) {
        AccountManager account = Myau.account();
        if (account == null) return;
        AccountManager.Snapshot snapshot = account.snapshot();
        switch (snapshot.status()) {
            case SIGNED_IN, OFFLINE, GUEST -> {
                if (state.busy()) return;
                if (!state.loggedIn()) {
                    state.beginAccountSwap(true, snapshot.username(), now);
                    state.releaseInput();
                } else {
                    state.updateAccountName(snapshot.username());
                }
            }
            case SIGNED_OUT, ERROR, RESTRICTED -> {
                if (state.busy()) return;
                if (state.loggedIn()) {
                    Myau.settings().setWelcomeCompleted(false);
                    Myau.settings().clearAccount();
                    Config.savePersistent();
                    state.beginAccountSwap(false, Myau.settings().username(), now);
                    state.releaseInput();
                } else {
                    state.updateAccountName(Myau.settings().username());
                }
            }
            case RESTORING, WAITING -> { }
        }
    }

    private void finishNavigation(MenuState.Action action) {
        if (action == null) return;
        switch (action) {
            case PLAY -> mc.displayGuiScreen(new myau.render.serverlist.ServerListScreen(this));
            case SETTINGS -> mc.displayGuiScreen(new GuiOptions(this, mc.gameSettings));
            case QUIT -> mc.shutdown();
            case CLICKGUI -> mc.displayGuiScreen(new myau.render.clickgui.ClickGuiScreen(this));
            case LAB -> mc.displayGuiScreen(new myau.render.lab.RendererLabScreen(this));
            default -> { }
        }
    }

    private float physicalX(int x) { return x * mc.displayWidth / (float) Math.max(1, width); }
    private float physicalY(int y) { return y * mc.displayHeight / (float) Math.max(1, height); }
    private void failed(Throwable failure) {
        if (!renderFailed) LogManager.getLogger("Myaulex-Menu").error("Client menu failed; using vanilla menu fallback", failure);
        renderFailed = true;
    }
    @Override public void cancelInput() { super.cancelInput(); state.cancelPending();guestShortcut.reset();presented=null; }
    @Override public void onGuiClosed() { state.cancelPending();presented=null; }
    @Override public boolean doesGuiPauseGame() { return false; }
}
