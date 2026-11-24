package myau.render.menu;

import java.util.List;
import myau.config.ClientSettings;
import myau.platform.Keyboard;
import myau.render.boot.BootScene;
import myau.render.ui.UiMotion;
import myau.render.ui.UiRect;

/** Layout, input and time-based presentation state for Welcome and Main. */
public final class MenuState {
    public enum Action { LOGIN, PLAY, SETTINGS, LOGOUT, QUIT, CLICKGUI, LAB }
    public record Control(Action action, UiRect bounds) {}
    public record Layout(float width, float height, float scale, float centerX, float contentY,
                         UiRect cat, float brandScale, float footerBaseline, List<Control> controls) {}
    private enum Track { ENTRY_ALPHA, ENTRY_POSITION, EXIT_ALPHA, EXIT_POSITION, ACCOUNT_ALPHA, HOVER, PRESS }
    private record TrackKey(Track track, Action action) {}
    private enum AccountStage { NONE, OUT, IN }

    private final ClientSettings settings;
    private final UiMotion motion = new UiMotion();
    private int focus;
    private boolean keyboardFocus;
    private boolean entered;
    private boolean presentationLoggedIn;
    private String presentationUsername;
    private AccountStage accountStage = AccountStage.NONE;
    private boolean swapToLoggedIn;
    private String swapUsername;
    private Action pressedAction;
    private Action pendingNavigation;
    private boolean exiting;
    private long keyboardReleaseAt=Long.MAX_VALUE;

    public MenuState(ClientSettings settings) {
        this.settings = settings;
        for(Action action:Action.values()) {motion.reset(key(Track.HOVER,action),0);motion.reset(key(Track.PRESS,action),0);}
        presentationLoggedIn = settings.welcomeCompleted();
        presentationUsername = settings.username();
    }

    public void enter(long now) {
        if (entered) return;
        entered = true;
        presentationLoggedIn = settings.welcomeCompleted();
        presentationUsername = settings.username();
        syncMode();
        motion.reset(Track.ENTRY_ALPHA, 0);
        motion.reset(Track.ENTRY_POSITION, 0);
        motion.value(Track.ENTRY_ALPHA, 1, 180, false, now);
        motion.value(Track.ENTRY_POSITION, 1, 180, true, now);
    }

    public Layout layout(int physicalWidth, int physicalHeight) {
        if (physicalWidth < 1 || physicalHeight < 1) throw new IllegalArgumentException("Invalid menu viewport");
        float scale = Math.min(physicalWidth / 352f, physicalHeight / 480f);
        float width = physicalWidth / scale, height = physicalHeight / scale;
        BootScene.Layout boot = BootScene.layout(physicalWidth, physicalHeight);
        float brandScale = boot.scale() / scale;
        float center = boot.centerX() * brandScale, y = (height - 480) / 2;
        float footer = boot.footerBaseline() * brandScale;
        List<Control> controls = loggedIn() ? List.of(
                new Control(Action.PLAY, new UiRect(center - 33, y + 277, 67, 19)),
                new Control(Action.SETTINGS, new UiRect(center - 45, y + 306, 91, 19)),
                new Control(Action.LOGOUT, new UiRect(center - 54, footer - 30, 108, 18)),
                new Control(Action.QUIT, new UiRect(width - 33, 4, 28, 28)))
                : List.of(new Control(Action.LOGIN, new UiRect(center - 85, y + 296, 172, 19)));
        focus = Math.min(focus, controls.size() - 1);
        return new Layout(width, height, scale, center, y,
                new UiRect(center - 45.5f * brandScale, boot.catY() * brandScale, 91 * brandScale, 150 * brandScale),
                brandScale, footer, controls);
    }

    public Layout accountLayout(Layout layout,float textWidth) {
        if(!Float.isFinite(textWidth)||textWidth<0) throw new IllegalArgumentException("Invalid account text width");
        float width=Math.min(layout.width()-24,textWidth+16);
        List<Control> controls=layout.controls().stream().map(c->c.action()==Action.LOGOUT
                ?new Control(c.action(),new UiRect(layout.centerX()-width/2,layout.footerBaseline()-32,width,20)):c).toList();
        return new Layout(layout.width(),layout.height(),layout.scale(),layout.centerX(),layout.contentY(),layout.cat(),layout.brandScale(),layout.footerBaseline(),controls);
    }
    public Control hit(Layout layout, float x, float y) {
        return hit(layout, x, y, System.nanoTime());
    }

    public Control hit(Layout layout, float x, float y, long now) {
        float offset = controlOffset(now);
        return layout.controls().stream().filter(c -> new UiRect(c.bounds().x(), c.bounds().y() + offset,
                c.bounds().width(), c.bounds().height()).containsRounded(x, y,
                c.action() == Action.LOGOUT ? 0 : c.bounds().height() / 2)).findFirst().orElse(null);
    }

    public Action click(Layout layout, float x, float y, int button) { return click(layout, x, y, button, System.nanoTime()); }
    public Action click(Layout layout, float x, float y, int button, long now) {return click(layout,x,y,button,now,now);}
    public Action click(Layout layout,float x,float y,int button,long presentedAt,long now) {
        if(busy()) return null;
        keyboardFocus = false;
        Control control = hit(layout, x, y, presentedAt);
        if (button != 0 || control == null) return null;
        pressedAction = control.action();
        motion.reset(key(Track.PRESS, pressedAction), 0);
        motion.value(key(Track.PRESS, pressedAction), 1, 60, false, now);
        return control.action();
    }

    public void releasePress(long now) {
        if (pressedAction != null) motion.value(key(Track.PRESS, pressedAction), 0, 100, false, now);
        pressedAction = null;
    }

    public Action key(Layout layout, int code, boolean shift) { return key(layout, code, shift, System.nanoTime()); }
    public Action key(Layout layout, int code, boolean shift, long now) {
        if(busy()) return null;
        if (loggedIn() && code == Keyboard.KEY_F8) return Action.LAB;
        if (loggedIn() && code == Keyboard.KEY_RSHIFT) return Action.CLICKGUI;
        if (code == Keyboard.KEY_TAB || code == Keyboard.KEY_UP || code == Keyboard.KEY_DOWN) {
            int direction = code == Keyboard.KEY_UP || code == Keyboard.KEY_TAB && shift ? -1 : 1;
            if (!keyboardFocus) focus = direction > 0 ? 0 : layout.controls().size() - 1;
            else focus = Math.floorMod(focus + direction, layout.controls().size());
            keyboardFocus = true;
        } else if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_SPACE) {
            pressedAction=layout.controls().get(focus).action();
            motion.reset(key(Track.PRESS,pressedAction),0);motion.value(key(Track.PRESS,pressedAction),1,60,false,now);
            keyboardReleaseAt=now+60_000_000L;
            return pressedAction;
        }
        return null;
    }

    public void updateAccountName(String username) {
        if (username != null && !username.isBlank()) {
            presentationUsername = username;
        }
    }

    public void beginAccountSwap(boolean loggedIn, String username, long now) {
        if(busy()) return;
        syncMode();
        float visible=panelOpacity(now);
        motion.reset(Track.ENTRY_ALPHA,1);
        swapToLoggedIn = loggedIn;
        swapUsername = username;
        accountStage = AccountStage.OUT;
        motion.reset(Track.ACCOUNT_ALPHA,visible);
        motion.value(Track.ACCOUNT_ALPHA, 0, 80, false, now);
    }

    public void beginNavigation(Action action, long now) {
        if (action == null || busy()) return;
        pendingNavigation = action;
        exiting = true;
        syncMode();
        motion.reset(Track.EXIT_ALPHA, 1);
        motion.reset(Track.EXIT_POSITION, 1);
        motion.value(Track.EXIT_ALPHA, 0, 120, false, now);
        motion.value(Track.EXIT_POSITION, 0, 120, true, now);
    }

    /** Updates account phases and returns a navigation action once its exit has finished. */
    public Action update(long now) {
        syncMode();
        if(now>=keyboardReleaseAt) {releasePress(now);keyboardReleaseAt=Long.MAX_VALUE;}
        if (accountStage == AccountStage.OUT) {
            float opacity = motion.value(Track.ACCOUNT_ALPHA, 0, 80, false, now);
            if (opacity == 0) {
                presentationLoggedIn = swapToLoggedIn;
                presentationUsername = swapUsername;
                accountStage = AccountStage.IN;
                motion.reset(Track.ACCOUNT_ALPHA, 0);
                if(motion.value(Track.ACCOUNT_ALPHA,1,100,false,now)==1) accountStage=AccountStage.NONE;
            }
        } else if (accountStage == AccountStage.IN) {
            if (motion.value(Track.ACCOUNT_ALPHA, 1, 100, false, now) == 1) accountStage = AccountStage.NONE;
        }
        if (exiting && motion.value(Track.EXIT_ALPHA, 0, 120, false, now) == 0) {
            Action action = pendingNavigation;
            pendingNavigation = null;
            exiting = false;
            return action;
        }
        return null;
    }

    public float panelOpacity(long now) {
        syncMode();
        float alpha = entered ? motion.value(Track.ENTRY_ALPHA, 1, 180, false, now) : 1;
        if (accountStage == AccountStage.OUT) alpha *= motion.value(Track.ACCOUNT_ALPHA, 0, 80, false, now);
        else if (accountStage == AccountStage.IN) alpha *= motion.value(Track.ACCOUNT_ALPHA, 1, 100, false, now);
        if (exiting) alpha *= motion.value(Track.EXIT_ALPHA, 0, 120, false, now);
        return alpha;
    }

    public float controlOffset(long now) {
        syncMode();
        if (!motion.mode().equals(UiMotion.Mode.FULL)) return 0;
        float position = entered ? motion.value(Track.ENTRY_POSITION, 1, 180, true, now) : 1;
        if (exiting) position = Math.min(position, motion.value(Track.EXIT_POSITION, 0, 120, true, now));
        return 7 * (1 - position);
    }

    public float hoverProgress(Action action, boolean hovered, long now) {
        syncMode();
        return motion.value(key(Track.HOVER, action), hovered ? 1 : 0, 120, false, now);
    }

    public float pressProgress(Action action, long now) {
        syncMode();
        return motion.value(key(Track.PRESS, action), pressedAction == action ? 1 : 0,
                pressedAction == action ? 60 : 100, false, now);
    }

    public boolean busy() {return exiting || accountStage!=AccountStage.NONE;}
    public UiMotion.Mode motionMode() { return motion.mode(); }
    public boolean welcomeCompleted() { return settings.welcomeCompleted(); }
    public boolean loggedIn() { return entered ? presentationLoggedIn : settings.welcomeCompleted(); }
    public String username() { return entered ? presentationUsername : settings.username(); }
    public Action focused(Layout layout) { return layout.controls().get(focus).action(); }
    public boolean keyboardFocus() { return keyboardFocus; }
    public void releaseInput() { focus = 0; keyboardFocus = false; }

    public void cancelPending() {
        pendingNavigation = null;
        exiting = false;
        entered = false;
        accountStage = AccountStage.NONE;
        presentationLoggedIn = settings.welcomeCompleted();
        presentationUsername = settings.username();
        pressedAction = null;keyboardReleaseAt=Long.MAX_VALUE;
        motion.clear();
        for(Action action:Action.values()) {motion.reset(key(Track.HOVER,action),0);motion.reset(key(Track.PRESS,action),0);}
        releaseInput();
    }

    private void syncMode() { motion.setMode(UiMotion.policy(settings.reduceMotion.getValue())); }
    private static TrackKey key(Track track, Action action) { return new TrackKey(track, action); }
}
