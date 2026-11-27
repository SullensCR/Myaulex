package myau.render.accounts;

import java.util.ArrayList;
import java.util.List;
import myau.render.ui.UiDialog;
import myau.render.ui.UiMotion;
import myau.render.ui.UiRect;
import myau.render.ui.UiScroll;

/** Screen-owned panel/dialog state. Account data and sessions stay in the account service. */
public final class AccountPanelState {
    public enum Modal { NONE, METHOD, TOKEN, REFRESH, OAUTH, PROGRESS, DELETE, RENAME, EXPORT, OFFLINE_CUSTOM, OFFLINE_RANDOM, SKINS }

    public enum Action {
        CLOSE, CANCEL, TAB, CARD, LOGIN, ADD, DELETE, REFRESH, RENAME, SKIN, EXPORT,
        METHOD_ACCESS, METHOD_REFRESH, METHOD_OAUTH, OFFLINE_NAME, OFFLINE_RANDOM, OFFLINE_GENERATE,
        TOKEN_LOGIN, REFRESH_LOGIN, OAUTH_LINK, PROGRESS_CANCEL, PROGRESS_FINISH,
        DELETE_CLOSE, DELETE_CONFIRM, RENAME_CANCEL, RENAME_CHANGE,
        EXPORT_CANCEL, EXPORT_CONTINUE, OFFLINE_CANCEL, OFFLINE_ADD,
        SKIN_CANCEL, SKIN_APPLY, SKIN_SOURCE, SKIN_TILE, SKIN_SEARCH, SKIN_FILE,
        INPUT, SCROLL
    }

    public record Control(Action action, int index, UiRect bounds, boolean enabled) {}

    public final UiMotion motion = new UiMotion();
    public final List<Control> controls = new ArrayList<>();
    public boolean open;
    public Modal modal = Modal.NONE;
    public Modal fading = Modal.NONE;
    public int filter;
    public float scroll;
    public final UiScroll smoothScroll = new UiScroll();
    public String error = "";
    public int focus = -1;
    public int inputClick = -1;
    public float inputClickX;
    public UiRect panel = new UiRect(0, 0, 0, 0);
    public UiRect list = new UiRect(0, 0, 0, 0);
    public UiRect dialog = new UiRect(0, 0, 0, 0);
    public float slide;
    public float dialogScale = 1;
    public int skinSource = 1;
    public int skinSelected = -1;
    public String toast = "";
    public long toastUntil;
    public long nameChangeAt;
    public boolean nameChangeChecked;
    public boolean nameChangeLoading;
    public final AccountLoginProgress progress = new AccountLoginProgress();
    public String oauthUrl = "";
    public String skinUsernameError = "";

    public AccountPanelState() { motion.reset("slide", 0); }

    public boolean visible(long now) {
        return open || motion.value("slide", open ? 1 : 0, 180, true, now) > .001f;
    }

    public void openPanel() {
        open = true;
        modal = Modal.NONE;
        fading = Modal.NONE;
        error = "";
        scroll = 0;
        smoothScroll.snap(0, 0);
        motion.reset("slide", 0);
        UiDialog.resetAnimation(motion, "dialog", false);
    }

    public void close() {
        open = false;
        modal = Modal.NONE;
        fading = Modal.NONE;
        releaseInput();
    }

    public void toggle() {
        if (open) close(); else openPanel();
    }

    public void setModal(Modal next) {
        if (next == Modal.NONE && modal != Modal.NONE) fading = modal;
        else {
            if (modal != Modal.NONE || next != fading) UiDialog.resetAnimation(motion, "dialog", false);
            fading = Modal.NONE;
        }
        modal = next;
        focus = -1;
        error = "";
        releaseInput();
        nameChangeChecked = false;
        nameChangeLoading = false;
        nameChangeAt = 0;
    }

    public void releaseInput() { inputClick = -1; }

    public Control hit(float x, float y) {
        for (int i = controls.size() - 1; i >= 0; i--) {
            Control control = controls.get(i);
            if (control.enabled() && control.bounds().contains(x, y)) return control;
        }
        return null;
    }

    public void add(Action action, int index, UiRect bounds, boolean enabled) {
        controls.add(new Control(action, index, bounds, enabled));
    }

    public static int tabFilter(int tab) {
        return tab == 2 ? 2 : tab;
    }
}
