package myau.render.accounts;

import myau.render.ui.UiTooltip;
import myau.render.ui.UiTooltipGroup;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import myau.accounts.Account;
import myau.accounts.AccountService;
import myau.accounts.AccountType;
import myau.render.font.TextEngine;
import myau.render.ui.UiDialog;
import myau.render.ui.UiMotion;
import myau.render.ui.UiRect;
import myau.render.ui.UiRenderer;
import net.minecraft.client.gui.GuiTextField;
import static myau.render.accounts.AccountPanelState.Action.*;
import static myau.render.accounts.AccountPanelState.Modal;

/** Figma page "Account Manager": the docked panel, account rows and every supplied dialog. */
public final class AccountPanelScene implements AutoCloseable {
    private static final TextEngine.Style PANEL_TITLE = font(16, 700), TAB_TEXT = font(11.5f, 600),
            CARD_NAME = font(11, 700), CARD_SUB = font(8, 400), DIALOG_TITLE = font(14, 700),
            DIALOG_SUB = font(10, 400),
            BODY = font(10, 700), BODY_REGULAR = font(11, 400), LABEL = font(11, 400),
            INPUT_TEXT = font(11, 400), BUTTON = font(10.844f, 700), SMALL = font(8, 400),
            METHOD_HEADER = font(11, 400), METHOD_ROW = font(13, 700),
            EXPORT_TEXT = font(11, 400), EXPORT_BOLD = font(11, 700), EMPTY_TITLE = font(13.5f, 700);
    private static final UiDialog.Frame MODAL = UiDialog.Frame.COMPACT;
    /** Popup overlay outline (Figma Rectangle 123): 1 px inside, #c7c7ff over #000000, both at 40%. */
    private static final int PANEL_OUTLINE_TOP = 0x66c7c7ff, PANEL_OUTLINE_BOTTOM = 0x66000000;
    private static final int PANEL = 0xff24243d, CARD_FILL = 0xff1b1b2d, WHITE = 0xfff4f4ff,
            TITLE = 0xffe6e6ff, DIALOG_TITLE_COLOR = 0xffd6d8f8, MUTED = 0xff8f8f8f,
            BODY_COLOR = 0xffb4b4b8, PURPLE = 0xff2a2a4a, TOOLTIP_TEXT = 0xffb6b3ca,
            RED = 0xffff6062, MUTED_TEXT = 0xff928c8c, INFO_COLOR = 0xff68686d,
            PLACEHOLDER = 0xff4b4b58,             CARD_SUB_COLOR = 0xffffffff;
    private static final float CARD_X = 35, CARD_Y = 62, CARD_W = 189, LIST_H = 230;
    private final AccountAssets assets;
    private final boolean ownsAssets;
    private final SkinLibrary skins = new SkinLibrary();
    private final LinkedHashMap<String, java.awt.image.BufferedImage> busts = new LinkedHashMap<>(32, .75f, true);
    private UiRenderer ui;
    private AccountPanelState state;
    private AccountService service;
    private GuiTextField[] fields;
    private float width, height, mx, my;
    private long now;
    private String qrText;
    private java.awt.image.BufferedImage qrImage;
    private final UiTooltipGroup panelTips = new UiTooltipGroup();
    private final UiTooltip dialogTooltip = new UiTooltip();
    private String tipText;
    private float tipX, tipY;

    private static TextEngine.Style font(float size, int weight) {
        return new TextEngine.Style("sn-pro", size, Map.of("wght", (float) weight));
    }

    public AccountPanelScene() { this(AccountAssets.shared(), false); }

    AccountPanelScene(AccountAssets assets) { this(assets, true); }

    private AccountPanelScene(AccountAssets assets, boolean ownsAssets) { this.assets = assets; this.ownsAssets = ownsAssets; }

    public SkinLibrary skins() { return skins; }

    public void close() { if (ownsAssets) assets.close(); }

    public void render(UiRenderer renderer, AccountPanelState s, float screenWidth, float screenHeight,
                       AccountService accounts, GuiTextField[] textFields, float mouseX, float mouseY, long time) {
        ui = renderer;
        state = s;
        service = accounts;
        fields = textFields;
        width = screenWidth;
        height = screenHeight;
        mx = mouseX;
        my = mouseY;
        now = time;
        s.controls.clear();
        tipText = null;
        if (s.modal != Modal.SKINS) dialogTooltip.reset();
        float slide = s.motion.value("slide", s.open ? 1 : 0, 180, true, time);
        s.slide = slide;
        if (!s.open && slide <= .001f) return;
        float x = -260 + 284 * slide, y = 62;
        s.panel = new UiRect(x, y, 260, 340);
        ui.beginLayer(1);
        if (s.modal != Modal.NONE || s.fading != Modal.NONE) { mx = Float.NEGATIVE_INFINITY; my = Float.NEGATIVE_INFINITY; }
        panel(x, y);
        mx = mouseX; my = mouseY;
        if (s.modal != Modal.NONE || s.fading != Modal.NONE) dialogs();
    }

    private void panel(float x, float y) {
        state.panel = new UiRect(x, y, 260, 340);
        ui.shadow(x, y, 260, 340, 5, 0, 5, 0, 3, 0x59000000);
        ui.pushRoundedClip(x, y, 260, 340, 5);
        ui.rect(x, y, 260, 340, 0, PANEL);
        ui.shadow(x, y, 260, 26, 0, 0, 4, 0, 2, 0x40000000);
        ui.gradient(x, y, 260, 26, 0, 0xff5f5f8c, 0xff464667);
        centered("Accounts", x + 130, y + 18.36f, PANEL_TITLE, TITLE);
        closeIcon(x + 244, y + 10);
        state.add(CLOSE, 0, new UiRect(x + 236, y + 2, 22, 22), true);

        tabs(x, y);

        state.list = new UiRect(x + CARD_X, y + CARD_Y, CARD_W, LIST_H);
        List<Account> entries = entries();
        float content = contentHeight(entries);
        state.scroll = state.smoothScroll.value(content - LIST_H, state.motion.mode(), now);
        ui.pushClip(state.list.x(), state.list.y(), state.list.width(), state.list.height());
        float cursor = state.list.y() - state.scroll;
        for (int i = 0; i < entries.size(); i++) {
            Account account = entries.get(i);
            float cardHeight = account.type() == AccountType.OFFLINE ? 30 : 38;
            UiRect row = new UiRect(state.list.x(), cursor, CARD_W, cardHeight);
            if (row.y() + row.height() > state.list.y() - 1 && row.y() < state.list.y() + LIST_H + 1) card(account, i, row);
            cursor += cardHeight + 2;
        }
        ui.popClip();
        if (entries.isEmpty()) centered("No accounts yet", x + 130, y + 184, BODY, 0xff6f6d84);
        if (content > LIST_H) scrollbar(content);

        bar(x, y);
        if (!state.toast.isEmpty() && now < state.toastUntil) {
            ui.rect(x + 10, y + 266, 240, 24, 4, 0xff2a1a1a);
            ui.border(x + 10, y + 266, 240, 24, 4, 1, 0xff8f5757);
            centered(fit(state.toast, 226, SMALL), x + 130, y + 282, SMALL, 0xffffc0c0);
        }
        // The header, tabs, list and footer overlap, so the popup is outlined once, on top of all of them.
        ui.border(x, y, 260, 340, 5, 1, PANEL_OUTLINE_TOP, PANEL_OUTLINE_BOTTOM);
        ui.popClip();
        // Tooltips are overlays: they may extend past the panel's clip when the trigger sits near its edge.
        // Each trigger keeps its own fade, so switching targets does not cut the previous one short.
        if (tipText != null) panelTips.wrapped(tipText, tipText, tipX, tipY, true, 244);
        panelTips.update(now, state.motion.mode());
        panelTips.draw(ui, width, height);
    }

    private void tabs(float x, float y) {
        ui.horizontalGradient(x + 10, y + 34, 240, 20, 10, 0xff1a1a25, 0xff111119);
        int[] widths = {74, 83, 75};
        String[] labels = {"Microsoft", "Offline", "Bedrock"};
        float left = x + 12;
        for (int i = 0; i < 3; i++) {
            boolean selected = state.filter == i;
            if (selected) ui.gradient(left, y + 36, widths[i], 16, 10, 0xff36364b, 0xff282838);
            centered(labels[i], left + widths[i] / 2, y + 47.5f , TAB_TEXT,
                    i == 2 ? MUTED : 0xffffffff);
            if (i != 2) state.add(TAB, i, new UiRect(left, y + 34, widths[i], 20), true);
            left += widths[i] + 2;
        }
    }

    private void card(Account account, int index, UiRect r) {
        boolean selected = service != null && service.selected().map(a -> a.id().equals(account.id())).orElse(false);
        boolean active = service != null && service.active().map(a -> a.id().equals(account.id())).orElse(false);
        boolean hovered = r.contains(mx, my) && state.modal == Modal.NONE;
        boolean banned = account.banned();
        if (selected) ui.gradient(r.x(), r.y(), r.width(), r.height(), 4, 0xff22223a, 0xff161625);
        else if (banned) ui.gradient(r.x(), r.y(), r.width(), r.height(), 4, 0xff3a2222, 0xff251616);
        else if (active) ui.rect(r.x(), r.y(), r.width(), r.height(), 4, CARD_FILL);
        else ui.gradient(r.x(), r.y(), r.width(), r.height(), 4, CARD_FILL, 0xff151522);
        // The active session owns the bright outline; selection is a flat tint, hover stays subtle.
        if (active) ui.border(r.x(), r.y(), r.width(), r.height(), 4, 1, 0xff8f8ffb, 0xffc6c6ed);
        else if (selected) ui.border(r.x(), r.y(), r.width(), r.height(), 4, 1, 0xff6666b2);
        else if (banned) ui.border(r.x(), r.y(), r.width(), r.height(), 4, 1, 0xff570001, 0xffaa3d3e);
        else if (hovered) ui.border(r.x(), r.y(), r.width(), r.height(), 4, 1, 0xff464676);

        boolean offline = account.type() == AccountType.OFFLINE;
        if (!offline) {
            ui.pushRoundedClip(r.x() + 6, r.y() + 6, 26, 26, 1);
            ui.image(assets.head(account), r.x() + 6, r.y() + 6, 26, 26, 0);
            ui.popClip();
            ui.text(fit(account.name(), 118, CARD_NAME), r.x() + 38, r.y() + 16, CARD_NAME, WHITE);
            ui.text(fit("Last login: " + AccountService.lastLoginLabel(account, System.currentTimeMillis()),
                    118, CARD_SUB), r.x() + 38, r.y() + 27, CARD_SUB, CARD_SUB_COLOR);
        } else {
            ui.text(fit(account.name(), 148, CARD_NAME), r.x() + 6, r.y() + 13, CARD_NAME, WHITE);
            ui.text(fit("Last login: " + AccountService.lastLoginLabel(account, System.currentTimeMillis()),
                    148, CARD_SUB), r.x() + 6, r.y() + 27, CARD_SUB, CARD_SUB_COLOR);
        }

        AccountService.LoginState login = service == null ? AccountService.LoginState.IDLE : service.loginState(account);
        float iconY = r.y() + (offline ? 7 : 11);
        UiRect icon = new UiRect(r.x() + 161, iconY, 16, 16);
        if (login.status() == AccountService.LoginStatus.FAILED) {
            icon("invalid", icon, 1);
            if (icon.contains(mx, my) && state.modal == Modal.NONE) {
                tipText = login.message();
                tipX = icon.x() + icon.width() / 2;
                tipY = icon.y() - 3;
            }
        } else if (!offline && (login.status() == AccountService.LoginStatus.LOGGING || login.status() == AccountService.LoginStatus.IDLE)) {
            var image = assets.icon("loader");
            if (image != null) ui.image(image, icon.x(), icon.y(), 16, 16,
                    state.motion.mode() == UiMotion.Mode.FULL ? (float) (now / 1e9 * 4.2) : 0);
        } else if (!active && (offline || login.status() == AccountService.LoginStatus.READY)) icon("login", icon, 1);

        state.add(CARD, index, r, true);
        state.add(LOGIN, index, icon, login.status() == AccountService.LoginStatus.FAILED
                || !active && (offline || login.status() == AccountService.LoginStatus.READY));
    }

    private void bar(float x, float y) {
        ui.rect(x, y + 301, 260, 39, 0, 0xff111119);
        Account selected = service == null ? null : service.selected().orElse(null);
        boolean hasMicrosoft = service != null && !service.accounts(AccountType.MICROSOFT).isEmpty();
        boolean any = service != null && !service.accounts().isEmpty();
        action(ADD, 13, x, y, "add", true, "Add account");
        action(DELETE, 45, x, y, "remove", selected != null, "Remove account");
        action(REFRESH, 77, x, y, "refresh", hasMicrosoft, "Refresh tokens");
        action(SKIN, 109, x, y, "skin", selected != null, "Change skin");
        action(RENAME, 141, x, y, "rename", selected != null, "Change name");
        action(EXPORT, 221, x, y, "export", any, "Export accounts");
    }

    private void action(AccountPanelState.Action action, float iconX, float panelX, float panelY,
                        String icon, boolean enabled, String label) {
        UiRect r = new UiRect(panelX + iconX, panelY + 310, 20, 20);
        icon(icon, r, enabled ? 1 : .35f);
        UiRect hit = new UiRect(panelX + iconX - 6, panelY + 302, 32, 36);
        state.add(action, 0, hit, enabled);
        if (enabled && hit.contains(mx, my) && state.modal == Modal.NONE) {
            tipText = label;
            tipX = panelX + iconX + 10;
            tipY = panelY + 306;
        }
    }

    private void scrollbar(float content) {
        float trackX = state.list.x() + state.list.width() + 2;
        float h = Math.max(20, state.list.height() * state.list.height() / content);
        ui.rect(trackX, state.list.y(), 3, state.list.height(), 1.5f, 0xff24243b);
        float offset = (state.list.height() - h) * state.scroll / Math.max(1, content - state.list.height());
        ui.rect(trackX, state.list.y() + offset, 3, h, 1.5f, 0xff6a68a5);
        state.add(SCROLL, 0, new UiRect(trackX - 4, state.list.y(), 11, state.list.height()), true);
    }

    private void dialogs() {
        boolean showing = state.modal != Modal.NONE;
        boolean fadingOut = !showing && state.fading != Modal.NONE;
        state.controls.clear();
        ui.beginLayer(2);
        float alpha = UiDialog.fade(state.motion, "dialog", showing, now);
        UiDialog.backdrop(ui, width, height, alpha);
        ui.beginComposite(alpha);
        try {
            switch (showing ? state.modal : state.fading) {
                case METHOD -> method();
                case TOKEN -> token();
                case REFRESH -> refresh();
                case OAUTH -> oauth();
                case PROGRESS -> progress();
                case DELETE -> deletion();
                case RENAME -> rename();
                case EXPORT -> export();
                case OFFLINE_CUSTOM -> offlineCustom();
                case OFFLINE_RANDOM -> offlineRandom();
                case SKINS -> skinManager();
                default -> { }
            }
        } finally {
            ui.endComposite();
        }
        if (fadingOut && UiDialog.settled(state.motion, "dialog", now)) state.fading = Modal.NONE;
    }

    private void method() {
        UiRect d = dialog(244, 342);
        float x = d.x() + MODAL.padding(), y = d.y();
        ui.text("Microsoft Account", x, y + 20, METHOD_HEADER, DIALOG_TITLE_COLOR);
        methodRow(METHOD_ACCESS, d, y + 25.858f, "key", "Access Token", true);
        methodRow(METHOD_REFRESH, d, y + 69.858f, "key", "Refresh Token", true);
        methodRow(METHOD_OAUTH, d, y + 113.858f, "mslogo", "Microsoft OAuth Login", true);
        methodRow(null, d, y + 159, "cart", "Alt Shops", false);
        ui.rect(d.x() + 134, y + 171, 77, 16, 2, 0xff204c71);
        centered("Coming Soon!", d.x() + 172.5f, y + 182.5f, BODY, 0xffffffff);
        ui.text("Offline Account", x, y + 213.5f, METHOD_HEADER, DIALOG_TITLE_COLOR);
        methodRow(OFFLINE_NAME, d, y + 218.858f, "userpen", "Username", true);
        methodRow(OFFLINE_RANDOM, d, y + 262.858f, "dices", "Random Username", true);
        button(CANCEL, MODAL.action(d), "Cancel", true, UiDialog.SECONDARY);
    }

    private void methodRow(AccountPanelState.Action action, UiRect d, float y, String icon, String label, boolean enabled) {
        float x = d.x() + MODAL.padding(), w = MODAL.contentWidth(d);
        ui.rect(x, y, w, 40, 6, 0xff24242c);
        icon(icon, new UiRect(x + 9, y + 8.14f, 24, 24), enabled ? 1 : .45f);
        ui.text(label, x + 44, y + 24.5f, METHOD_ROW, enabled ? 0xffffffff : 0xff6a6a6e);
        if (action != null) state.add(action, 0, new UiRect(x, y, w, 40), true);
    }

    private void token() {
        UiRect d = dialog(244, 163);
        float x = d.x(), y = d.y();
        UiDialog.header(ui, MODAL, d, "Access Token", DIALOG_TITLE,
                "Paste the access token you got into the field", DIALOG_SUB, DIALOG_TITLE_COLOR, BODY_COLOR);
        ui.text("Token", x + MODAL.padding(), y + 60, LABEL, DIALOG_TITLE_COLOR);
        input(0, new UiRect(x + MODAL.padding(), y + 66, MODAL.contentWidth(d), 25), "eyJra...");
        List<String> info = state.error.isEmpty()
                ? List.of("This account will automatically be removed", "in less than 24 hours once it's invalid")
                : wrap(state.error, 200, BODY);
        int color = state.error.isEmpty() ? INFO_COLOR : 0xffff9aa8;
        for (int i = 0; i < Math.min(2, info.size()); i++)
            centered(fit(info.get(i), 210, state.error.isEmpty() ? BODY_REGULAR : BODY), x + 122, y + 108.5f + i * 12, state.error.isEmpty() ? BODY_REGULAR : BODY, color);
        UiDialog.ButtonPair footer = MODAL.footer(d);
        button(CANCEL, footer.cancel(), "Cancel", true, UiDialog.SECONDARY);
        boolean ready = !field(0).getText().trim().isEmpty();
        button(TOKEN_LOGIN, footer.primary(), "Login", ready, UiDialog.PRIMARY);
    }

    private void refresh() {
        UiRect d = dialog(244, 142);
        float x = d.x(), y = d.y();
        UiDialog.header(ui, MODAL, d, "Refresh Token", DIALOG_TITLE,
                "Paste the refresh token you got into the field", DIALOG_SUB, DIALOG_TITLE_COLOR, BODY_COLOR);
        ui.text("Token", x + MODAL.padding(), y + 62.5f, LABEL, DIALOG_TITLE_COLOR);
        input(1, new UiRect(x + MODAL.padding(), y + 69, MODAL.contentWidth(d), 25), "M.XXX_XXX.X.X.MsaArtifacts");
        if (!state.error.isEmpty()) centered(fit(state.error, 210, SMALL), x + 122, MODAL.footerTop(d) - 6, SMALL, 0xffff9aa8);
        UiDialog.ButtonPair footer = MODAL.footer(d);
        button(CANCEL, footer.cancel(), "Cancel", true, UiDialog.SECONDARY);
        boolean ready = !field(1).getText().trim().isEmpty();
        button(REFRESH_LOGIN, footer.primary(), "Login", ready, UiDialog.PRIMARY);
    }

    private void oauth() {
        UiRect d = dialog(244, 232);
        float x = d.x(), y = d.y();
        UiDialog.header(ui, MODAL, d, "Microsoft OAuth Login", DIALOG_TITLE,
                "Scan the QR Code or open the link", DIALOG_SUB, DIALOG_TITLE_COLOR, BODY_COLOR);
        ui.rect(x + 58, y + 56, 128, 128, 5, 0xffffffff);
        if (state.oauthUrl == null || state.oauthUrl.isBlank()) {
            List<String> reason = wrap("Waiting for authorization", 106, SMALL);
            for (int i = 0; i < reason.size(); i++)
                centered(reason.get(i), x + 122, y + 112 + i * 10.5f, SMALL, 0xff6a6a76);
        } else {
            java.awt.image.BufferedImage qr = qrCode(state.oauthUrl);
            if (qr != null) {
                ui.pushRoundedClip(x + 58, y + 56, 128, 128, 5);
                ui.image(qr, x + 58, y + 56, 128, 128, 0);
                ui.popClip();
            }
            else centered("QR unavailable", x + 122, y + 120, SMALL, 0xff6a6a76);
        }
        UiDialog.ButtonPair footer = MODAL.footer(d);
        button(CANCEL, footer.cancel(), "Cancel", true, UiDialog.SECONDARY);
        boolean link = state.oauthUrl != null && !state.oauthUrl.isBlank();
        button(OAUTH_LINK, footer.primary(), "Open Link", link, UiDialog.PRIMARY);
    }

    private void progress() {
        AccountLoginProgress progress = state.progress;
        UiMotion.Mode mode = state.motion.mode();
        int count = progress.visible(now, mode);
        float revealed = count == 0 ? 1 : Math.max(1, count - 1 + progress.alpha(count - 1, now, mode));
        List<String> errors = progress.error().isEmpty() ? List.of() : wrap(progress.error(), 204, BODY);
        float extra = errors.isEmpty() ? 0 : errors.size() * 14 + 12;
        float h = 96 + revealed * 20 + extra;
        UiRect d = dialog(244, h);
        float x = d.x(), y = d.y();
        UiDialog.header(ui, MODAL, d, progress.title(), DIALOG_TITLE,
                "Please wait", DIALOG_SUB, DIALOG_TITLE_COLOR, BODY_COLOR);
        for (int i = 0; i < count; i++) {
            var stage = progress.stage(i);
            float alpha = progress.alpha(i, now, mode);
            float offset = mode == UiMotion.Mode.FULL && i > 0 ? 20 * (1 - alpha) : 0;
            float baseline = y + 65 + i * 20 - offset;
            String label = AccountLoginProgress.label(stage);
            boolean success = stage == myau.accounts.MicrosoftAccounts.Stage.FINISHED;
            ui.beginComposite(alpha);
            try {
                ui.text(label, x + 28, baseline, BODY, success ? 0xffffffff : 0xff686868);
                if (progress.active(i)) activeStepText(label, x + 28, baseline);
                UiRect r = new UiRect(x + 204, baseline - 9, 12, 12);
                if (success) icon("circlecheck", r, 1);
                else if (!progress.error().isEmpty() && i == count - 1) icon("invalid", r, 1);
                else {
                    var loader = assets.icon("loader");
                    if (loader != null) ui.image(loader, r.x(), r.y(), 12, 12,
                            progress.active(i) && mode == UiMotion.Mode.FULL ? (float) (now / 1e9 * 4.2) : 0);
                }
            } finally { ui.endComposite(); }
        }
        for (int i = 0; i < errors.size(); i++) centered(errors.get(i), x + 122, y + h - 48 - (errors.size()-1-i)*14, BODY, 0xffff9aa8);
        boolean finished = progress.finished(now, mode);
        button(finished ? PROGRESS_FINISH : PROGRESS_CANCEL, MODAL.action(d),
                finished ? "Finish" : "Cancel", true, finished ? UiDialog.PRIMARY : UiDialog.SECONDARY);
    }

    private void activeStepText(String label, float x, float baseline) {
        if (state.motion.mode() != UiMotion.Mode.FULL) { ui.text(label, x, baseline, BODY, 0xffffffff); return; }
        float width = ui.textWidth(label, BODY), band = 20;
        float center = -band + (float) ((now % 2_000_000_000L) / 2e9) * (width + band * 2);
        // Clip the full shaped line so the highlight never changes kerning or text-cache keys.
        for (int i = 0; i < 9; i++) {
            float span = band - i * 1.5f;
            float alpha = 1f / (9 - i);
            ui.pushClip(x + center - span / 2, baseline - 18, span, 28);
            ui.textShadow(label, x, baseline, BODY, 2, UiMotion.alpha(0xffffffff, alpha * .7f));
            ui.text(label, x, baseline, BODY, UiMotion.alpha(0xffffffff, alpha));
            ui.popClip();
        }
    }

    private void deletion() {
        UiRect d = dialog(244, 95);
        float x = d.x(), y = d.y();
        Account account = selected();
        UiDialog.header(ui, MODAL, d, account == null ? "" : account.name(), DIALOG_TITLE,
                "Are you sure you wish to remove this alt?", DIALOG_SUB, DIALOG_TITLE_COLOR, BODY_COLOR);
        if (!state.error.isEmpty()) centered(fit(state.error, 222, SMALL), x + 122, MODAL.footerTop(d) - 4, SMALL, 0xffff9aa8);
        UiDialog.ButtonPair footer = MODAL.footer(d);
        button(CANCEL, footer.cancel(), "Close", true, UiDialog.SECONDARY);
        button(DELETE_CONFIRM, footer.primary(), "Confirm", true, UiDialog.DANGER);
    }

    private void rename() {
        UiRect d = dialog(244, 142);
        float x = d.x(), y = d.y();
        Account account = selected();
        String body = account == null ? "Current name: " : "Current name: " + account.name();
        int color = BODY_COLOR;
        boolean locked = state.nameChangeAt > System.currentTimeMillis();
        if (state.nameChangeLoading) body = "Checking name change…";
        else if (locked) {
            long remaining = state.nameChangeAt - System.currentTimeMillis();
            long days = remaining / 86_400_000L, hours = remaining / 3_600_000L % 24;
            body = days > 0 ? "Available in " + days + "d " + hours + "h" : "Available in " + Math.max(1, hours) + "h";
            color = 0xffffb060;
        } else if (account != null && account.type() != AccountType.OFFLINE && state.nameChangeChecked && !state.error.isEmpty()) {
            body = state.error;
            color = RED;
        }
        UiDialog.header(ui, MODAL, d, "Change Name", DIALOG_TITLE, body, DIALOG_SUB, DIALOG_TITLE_COLOR, color);
        ui.text("New name", x + MODAL.padding(), y + 62.5f, LABEL, DIALOG_TITLE_COLOR);
        input(2, new UiRect(x + MODAL.padding(), y + 69, MODAL.contentWidth(d), 25), "gaysoftpaws");
        boolean ready = !locked && !state.nameChangeLoading && field(2).getText().trim().length() >= 3;
        UiDialog.ButtonPair footer = MODAL.footer(d);
        button(RENAME_CANCEL, footer.cancel(), "Cancel", true, UiDialog.SECONDARY);
        button(RENAME_CHANGE, footer.primary(), "Change", ready, UiDialog.PRIMARY);
    }

    private void offlineCustom() {
        UiRect d = dialog(244, 142);
        float x = d.x(), y = d.y();
        UiDialog.header(ui, MODAL, d, "Custom Username", DIALOG_TITLE,
                "Set any name you want lol", DIALOG_SUB, DIALOG_TITLE_COLOR, BODY_COLOR);
        ui.text("Username", x + MODAL.padding(), y + 63, LABEL, DIALOG_TITLE_COLOR);
        input(3, new UiRect(x + MODAL.padding(), y + 69, MODAL.contentWidth(d), 25), "SullensCR");
        if (!state.error.isEmpty()) centered(fit(state.error, 210, SMALL), x + 122, MODAL.footerTop(d) - 6, SMALL, 0xffff9aa8);
        UiDialog.ButtonPair footer = MODAL.footer(d);
        button(CANCEL, footer.cancel(), "Cancel", true, UiDialog.SECONDARY);
        boolean ready = field(3).getText().trim().length() >= 3;
        button(OFFLINE_ADD, footer.primary(), "Add", ready, UiDialog.PRIMARY);
    }

    private void offlineRandom() {
        UiRect d = dialog(244, 188);
        float x = d.x(), y = d.y();
        UiDialog.header(ui, MODAL, d, "Custom Username", DIALOG_TITLE,
                "Randomized names", DIALOG_SUB, DIALOG_TITLE_COLOR, BODY_COLOR);
        ui.text("Generator", x + MODAL.padding(), y + 61, LABEL, DIALOG_TITLE_COLOR);
        UiRect generator = new UiRect(x + MODAL.padding(), y + 68, 143, 25);
        UiDialog.field(ui, generator, false);
        ui.text("RandomCharacters", generator.x() + 7, y + 84.5f, INPUT_TEXT, 0xffffffff);
        icon("chevron", new UiRect(generator.x() + 119.478f, y + 69.867f, 21, 21), 1);
        state.add(OFFLINE_GENERATE, 0, generator, true);
        ui.text("Username", x + MODAL.padding(), y + 107.5f, LABEL, DIALOG_TITLE_COLOR);
        input(3, new UiRect(x + MODAL.padding(), y + 113, MODAL.contentWidth(d), 25), "Ab_kfj_5i2n");
        if (!state.error.isEmpty()) centered(fit(state.error, 210, SMALL), x + 122, MODAL.footerTop(d) - 6, SMALL, 0xffff9aa8);
        UiDialog.ButtonPair footer = MODAL.footer(d);
        button(CANCEL, footer.cancel(), "Cancel", true, UiDialog.SECONDARY);
        boolean ready = field(3).getText().trim().length() >= 3;
        button(OFFLINE_ADD, footer.primary(), "Add", ready, UiDialog.PRIMARY);
    }

    private void export() {
        UiRect d = dialog(280, 284);
        float x = d.x(), y = d.y();
        UiDialog.header(ui, MODAL, d, "Warning!", DIALOG_TITLE, null, BODY, 0xfff8d6d7, BODY_COLOR);
        String[][] lines = {
                {"You’re about to save all your Minecraft accounts", "r", "52"},
                {"stored on Myaulex as a plain text file.", "r", "66"},
                {"Said file contains the credentials needed to", "b", "93.5"},
                {"LOG INTO YOUR MINECRAFT ACCOUNTS", "b", "108"},
                {"Do NOT share the file unless you explicitly WANT", "b", "135.5"},
                {"to share the accounts with someone else.", "b", "150"},
                {"Your accounts are already backed up on", "m", "178"},
                {"your system’s keyring.", "m", "192"},
                {"Deleting Myaulex doesn’t delete your accounts", "m", "205.5"},
                {"Absolutely sure you want to continue?", "a", "233.5"},
        };
        for (String[] line : lines) {
            int color = switch (line[1]) {
                case "b" -> 0xffffffff;
                case "m" -> MUTED_TEXT;
                case "a" -> 0xffff4e4e;
                default -> 0xffe5e4e4;
            };
            var style = line[1].equals("b") || line[1].equals("a") ? EXPORT_BOLD : EXPORT_TEXT;
            centered(line[0], x + 140, y + Float.parseFloat(line[2]), style, color);
        }
        UiDialog.ButtonPair footer = MODAL.footer(d);
        button(EXPORT_CANCEL, footer.cancel(), "Cancel", true, UiDialog.SECONDARY);
        button(EXPORT_CONTINUE, footer.primary(), "Continue", true, UiDialog.DANGER);
    }

    private void skinManager() {
        UiRect d = dialog(320, 431);
        float x = d.x(), y = d.y();
        UiDialog.header(ui, MODAL, d, "Skin Manager", DIALOG_TITLE, null, BODY, DIALOG_TITLE_COLOR, BODY_COLOR);
        List<SkinLibrary.Entry> entries = skins.entries();
        if (entries.isEmpty()) {
            centered("No skins found", x + 160, y + 162, EMPTY_TITLE, 0xffe6e6ee);
            String path = skins.directory() == null ? SkinLibrary.root(state.skinSource).toString() : skins.directory().toString();
            centered(fit(path, 280, BODY_REGULAR), x + 160, y + 175.5f, BODY_REGULAR, 0xff6e6e7e);
            centered(fit(skins.error().isEmpty() ? "This directory has no skins" : skins.error(), 280, font(11, 700)),
                    x + 160, y + 190.5f, font(11, 700), 0xff8a8a92);
        } else {
            for (int i = 0; i < Math.min(9, entries.size()); i++) {
                float tileX = x + MODAL.padding() + (i % 3) * 101, tileY = y + 40 + (i / 3) * 98;
                ui.gradient(tileX, tileY, 90, 90, 3, 0xff24243a, 0xff161626);
                if (state.skinSelected == i) ui.border(tileX, tileY, 90, 90, 3, 1.5f, 0xff8f8ffb, 0xffc6c6ed);
                var bust = bust(entries.get(i));
                if (bust != null) ui.image(bust, tileX + 15.5f, tileY + 7, 57, 61, 0);
                centered(fit(entries.get(i).label(), 82, LABEL), tileX + 45, tileY + 83, LABEL, 0xffffffff);
                state.add(SKIN_TILE, i, new UiRect(tileX, tileY, 90, 90), true);
            }
        }
        ui.text("Import from username", x + MODAL.padding(), y + 348.5f, LABEL, DIALOG_TITLE_COLOR);
        input(4, new UiRect(x + MODAL.padding(), y + 354, 178, 25), "gaysoftpaws");
        UiRect search = new UiRect(x + 164, y + 360, 14, 14);
        if (skins.searching()) {
            var image = assets.icon("loader");
            if (image != null) ui.image(image, search.x(), search.y(), 14, 14, (float) (now / 1e9 * 4.2));
        } else if (!state.skinUsernameError.isEmpty()) {
            icon("circlex", new UiRect(x + 161, y + 359, 16, 16), 1);
            float error = dialogTooltip.advance(search.contains(mx, my) ? state.skinUsernameError : null, now, state.motion.mode());
            if (error > .001f)
                dialogTooltip.wrapped(ui, x + 184, search.y() - 3, true, state.skinUsernameError, 210, error,
                        d.x(), d.y(), d.x() + d.width(), d.y() + d.height());
        } else icon("search", new UiRect(x + 172.875f, y + 361.75f, 10.25f, 10.25f), .8f);
        state.add(SKIN_SEARCH, 0, new UiRect(x + 164, y + 354, 28, 25), !skins.searching());

        String[] sourceIcons = {"prism", "minecraft", "modrinth", "fileopen"};
        for (int i = 0; i < 4; i++) {
            float bx = x + MODAL.padding() + 178 + 8 + i * 27;
            boolean selected = state.skinSource == i;
            ui.rect(bx, y + 354, 25, 25, 3, selected ? 0xff2a2a4c : 0xff1f1f2b);
            ui.border(bx, y + 354, 25, 25, 3, 2, selected ? 0xff8f8ffb : 0xff353551);
            icon(sourceIcons[i], new UiRect(bx + (i == 0 ? 5 : 4), y + 358, i == 0 ? 15 : 17, 17), 1);
            state.add(SKIN_SOURCE, i, new UiRect(bx, y + 354, 25, 25), true);
        }
        UiDialog.ButtonPair footer = MODAL.footer(d);
        button(SKIN_CANCEL, footer.cancel(), "Cancel", true, UiDialog.SECONDARY);
        boolean canApply = state.skinSelected >= 0 && state.skinSelected < skins.entries().size();
        button(SKIN_APPLY, footer.primary(), "Change", canApply, UiDialog.PRIMARY);
    }

    private java.awt.image.BufferedImage qrCode(String text) {
        if (!java.util.Objects.equals(qrText, text)) { qrText = text; qrImage = createQrCode(text); }
        return qrImage;
    }

    static java.awt.image.BufferedImage createQrCode(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            var matrix = new com.google.zxing.qrcode.QRCodeWriter().encode(text,
                    com.google.zxing.BarcodeFormat.QR_CODE, 0, 0,
                    Map.of(com.google.zxing.EncodeHintType.MARGIN, 4));
            int size = matrix.getWidth() * 4;
            var image = new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < size; y++) for (int x = 0; x < size; x++)
                image.setRGB(x, y, matrix.get(x / 4, y / 4) ? 0xff000000 : 0xffffffff);
            return image;
        } catch (com.google.zxing.WriterException | IllegalArgumentException invalid) { return null; }
    }

    private java.awt.image.BufferedImage bust(SkinLibrary.Entry entry) {
        String key = entry.path().toAbsolutePath() + "@61";
        var cached = busts.get(key);
        if (cached != null) return cached;
        var rendered = SkinBusts.render(entry.image(), 61);
        busts.put(key, rendered);
        while (busts.size() > 64) busts.remove(busts.keySet().iterator().next());
        return rendered;
    }

    private UiRect dialog(float w, float h) {
        UiRect r = UiDialog.centered(width, height, w, h);
        state.dialog = r;
        UiDialog.surface(ui, r, UiDialog.DIALOG);
        return r;
    }

    private void button(AccountPanelState.Action action, UiRect r, String label, boolean enabled,
                        UiDialog.Button style) {
        float hover = state.motion.value("button-" + action + "-" + (int) r.x() + "-" + (int) r.y(),
                enabled && r.contains(mx, my) ? 1 : 0, 100, false, now);
        UiDialog.footerButton(ui, r, style, label, BUTTON, enabled, hover,
                state.focus == state.controls.size());
        state.add(action, 0, r, enabled);
    }

    private void input(int index, UiRect r, String placeholder) {
        GuiTextField field = field(index);
        boolean focused = field != null && field.isFocused();
        UiDialog.field(ui, r, focused);
        String text = field == null ? "" : field.getText();
        int cursor = field == null ? 0 : Math.min(text.length(), field.getCursorPosition());
        float offset = Math.max(0, ui.textWidth(text.substring(0, cursor), INPUT_TEXT) - r.width() + 16);
        if (state.inputClick == index && field != null) {
            float point = state.inputClickX - r.x() - 9 + offset;
            int nearest = 0;
            float previous = 0;
            while (nearest < text.length()) {
                int next = text.offsetByCodePoints(nearest, 1);
                float advance = ui.textWidth(text.substring(0, next), INPUT_TEXT);
                if (point < (previous + advance) / 2) break;
                nearest = next;
                previous = advance;
            }
            field.setCursorPosition(nearest);
            state.inputClick = -1;
            cursor = nearest;
        }
        ui.pushClip(r.x() + 6, r.y() + 3, r.width() - 12, r.height() - 6);
        if (text.isEmpty() && !focused) ui.text(placeholder, r.x() + 9, r.y() + 16, INPUT_TEXT, PLACEHOLDER);
        else {
            int end = field == null ? 0 : Math.min(text.length(), field.getSelectionEnd());
            if (focused && end != cursor) {
                float left = ui.textWidth(text.substring(0, Math.min(cursor, end)), INPUT_TEXT);
                float right = ui.textWidth(text.substring(0, Math.max(cursor, end)), INPUT_TEXT);
                ui.rect(r.x() + 9 - offset + left, r.y() + 5, right - left, 15, 0, 0x665c60aa);
            }
            ui.text(text, r.x() + 9 - offset, r.y() + 16, INPUT_TEXT, 0xffffffff);
            if (focused && (now / 500_000_000L) % 2 == 0) {
                ui.rect(r.x() + 9 - offset + ui.textWidth(text.substring(0, cursor), INPUT_TEXT), r.y() + 6, 1, 13, 0, 0xffffffff);
            }
        }
        ui.popClip();
        state.add(INPUT, index, r, true);
        if (state.focus == state.controls.size() - 1)
            ui.border(r.x() - 2, r.y() - 2, r.width() + 4, r.height() + 4, 5, 1, 0xffb6b3ee);
    }

    private GuiTextField field(int index) {
        return fields == null || index < 0 || index >= fields.length ? null : fields[index];
    }

    private List<Account> entries() {
        if (service == null) return List.of();
        return state.filter == 1 ? service.accounts(AccountType.OFFLINE) : service.accounts(AccountType.MICROSOFT);
    }

    private static float contentHeight(List<Account> entries) {
        float total = 0;
        for (Account account : entries) total += (account.type() == AccountType.OFFLINE ? 30 : 38) + 2;
        return Math.max(0, total - 2);
    }

    private Account selected() {
        return service == null ? null : service.selected().orElse(null);
    }

    private void closeIcon(float x, float y) {
        ui.line(x, y, x + 6, y + 6, 1.3333f, 0xffffffff);
        ui.line(x + 6, y, x, y + 6, 1.3333f, 0xffffffff);
    }

    private void icon(String name, UiRect r, float opacity) {
        var image = assets.icon(name);
        if (image != null) ui.image(image, r.x(), r.y(), r.width(), r.height(), 0, opacity);
    }

    private void centered(String s, float center, float baseline, TextEngine.Style style, int color) {
        ui.text(s, center - ui.textWidth(s, style) / 2, baseline, style, color);
    }

    private String fit(String s, float maxWidth, TextEngine.Style style) {
        if (s == null) return "";
        if (ui.textWidth(s, style) <= maxWidth) return s;
        int end = s.length();
        while (end > 0 && ui.textWidth(s.substring(0, end) + "…", style) > maxWidth) end = s.offsetByCodePoints(end, -1);
        return end == 0 ? "" : s.substring(0, end) + "…";
    }

    private List<String> wrap(String text, float maxWidth, TextEngine.Style style) {
        List<String> lines = new ArrayList<>();
        for (String paragraph : text.split("\n")) {
            String remaining = paragraph;
            while (!remaining.isEmpty()) {
                int end = remaining.length();
                while (end > 0 && ui.textWidth(remaining.substring(0, end), style) > maxWidth) end = remaining.offsetByCodePoints(end, -1);
                if (end == 0) end = remaining.offsetByCodePoints(0, 1);
                if (end < remaining.length()) {
                    int space = remaining.lastIndexOf(' ', end);
                    if (space > 0) end = space;
                }
                lines.add(remaining.substring(0, end));
                remaining = remaining.substring(end).stripLeading();
            }
        }
        return lines.isEmpty() ? List.of("") : lines;
    }
}
