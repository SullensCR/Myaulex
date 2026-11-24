package myau.render.ui;

import myau.render.font.TextEngine;

/**
 * One shared dialog and popup system for the ClickGUI, Account Manager and Server List.
 * It owns the chrome every modal repeats: the dimmed blurred backdrop, centred geometry,
 * the surfaced panel with its inside stroke and shadow, the header and footer rules,
 * button chrome with hover and focus, the open/close fade and its settle check.
 * Screens keep their own modal bookkeeping and content; changing the chrome, the layout
 * rule or the timing here changes it everywhere.
 */
public final class UiDialog {
    /** Surface chrome: radius, vertical fill, 1 px inside stroke and drop shadow. */
    public record Surface(float radius, int fillTop, int fillBottom, int borderTop, int borderBottom,
                          float shadowBlur, float shadowOffsetY, int shadowColor) {
        public static Surface outline(float radius, int fill, int border, float shadowBlur,
                                      int shadowColor) {
            return new Surface(radius, fill, fill, border, border, shadowBlur, 0, shadowColor);
        }

        public static Surface outlined(float radius, int fill, int borderTop, int borderBottom,
                                       float shadowBlur, float shadowOffsetY, int shadowColor) {
            return new Surface(radius, fill, fill, borderTop, borderBottom, shadowBlur,
                    shadowOffsetY, shadowColor);
        }

        public static Surface gradient(float radius, int top, int bottom, int border,
                                       float shadowBlur, int shadowColor) {
            return new Surface(radius, top, bottom, border, border, shadowBlur, 0, shadowColor);
        }

        public Surface withShadowOffset(float offsetY) {
            return new Surface(radius, fillTop, fillBottom, borderTop, borderBottom, shadowBlur,
                    offsetY, shadowColor);
        }
    }

    /** Button chrome; a fully transparent border pair means no stroke. */
    public record Button(int fillTop, int fillBottom, int borderTop, int borderBottom) {
        public static Button solid(int fill) {
            return new Button(fill, fill, 0, 0);
        }

        public static Button gradient(int top, int bottom) {
            return new Button(top, bottom, 0, 0);
        }

        public Button outlined(int top, int bottom) {
            return new Button(fillTop, fillBottom, top, bottom);
        }
    }

    /**
     * The two supplied overlay treatments: the account and server screens frost the whole
     * backdrop, while the ClickGUI dims the screen and blurs only the panel behind each popup.
     * Both share the same dim and live here so the look changes in one place.
     */
    public record Overlay(int dim, int backdropBlurLevels, float backdropBlurMix,
                          int panelBlurLevels, float panelBlurMix) {
        public static final Overlay DIM = new Overlay(0x55000000, 0, 0, 0, 0);
        public static final Overlay SCREEN = new Overlay(0x55000000, 5, .85f, 0, 0f);
        public static final Overlay PANEL = new Overlay(0x55000000, 0, 0f, 3, 1f);
    }

    /**
     * Shared modal frame rules: header baselines, content inset and a footer that pins a pair
     * of equal-width buttons to the bottom. Both scales follow the same rules; each screen
     * picks the one that matches its type size.
     */
    public record Frame(float padding, float title, float subtitle, float content,
                        float buttonHeight, float buttonGap, float footerInset) {
        /** ClickGUI dialogs. */
        public static final Frame PANEL = new Frame(17, 40, 65, 81, 40, 8, 17);
        /** Account Manager and Server List dialogs. */
        public static final Frame COMPACT = new Frame(14, 24, 44, 60, 24, 8, 12);

        public float contentWidth(UiRect panel) {
            return panel.width() - 2 * padding;
        }

        public float footerTop(UiRect panel) {
            return panel.y() + panel.height() - footerInset - buttonHeight;
        }

        /** Cancel on the left, the confirming action on the right. */
        public ButtonPair footer(UiRect panel) {
            float width = (contentWidth(panel) - buttonGap) / 2;
            return new ButtonPair(new UiRect(panel.x() + padding, footerTop(panel), width, buttonHeight),
                    new UiRect(panel.x() + padding + width + buttonGap, footerTop(panel), width, buttonHeight));
        }

        /** A modal with a single action: one button across the content width. */
        public UiRect action(UiRect panel) {
            return new UiRect(panel.x() + padding, footerTop(panel), contentWidth(panel), buttonHeight);
        }
    }

    public record ButtonPair(UiRect cancel, UiRect primary) {}

    /** The one dialog surface: translucent ink, inset stroke and a soft drop shadow. */
    public static final float RADIUS = 14f;
    public static final Surface DIALOG = Surface.outlined(RADIUS, 0xf20a0915,
            0x66c7c7ff, 0x66000000, 24, 2, 0x70000000);
    /** The one list popup surface: dropdowns and attached selectors. */
    public static final Surface POPUP = Surface.gradient(8, 0xff2e2f4b, 0xff1d1e33,
            0xff4a4b78, 12, 0x99000000);

    public static final Button PRIMARY = Button.solid(0xff57588f);
    public static final Button SECONDARY = Button.gradient(0xff3b3b57, 0xff303148);
    public static final Button DANGER = Button.solid(0xff8f5757);
    public static final Button POSITIVE = Button.solid(0xff538f5d);
    public static final Button DISABLED = Button.solid(0xff303148);

    public static final float FIELD_RADIUS = 3f;
    public static final int FIELD_FILL = 0xff11101e, FIELD_BORDER = 0xff424059,
            FIELD_FOCUS = 0xff8d87ce;

    public static final int FOCUS = 0xffb6b3ee;
    public static final long FADE_MILLIS = 120;
    private static final int HOVER_WASH = 0x20ffffff;

    private UiDialog() {}

    /** Screens open and close every modal through this one treatment. */
    public static void backdrop(UiRenderer ui, float width, float height, float alpha) {
        backdrop(ui, width, height, alpha, Overlay.SCREEN);
    }

    public static void backdrop(UiRenderer ui, float width, float height, float alpha,
                                Overlay overlay) {
        if (alpha <= 0f) return;
        if (overlay.backdropBlurLevels() > 0)
            ui.blur(0, 0, width, height, 0, overlay.backdropBlurLevels(),
                    overlay.backdropBlurMix() * alpha);
        ui.rect(0, 0, width, height, 0, UiMotion.alpha(overlay.dim(), alpha));
    }

    /** Centred panel bounds for a dialog of the given size; the screen reuses them for input. */
    public static UiRect centered(float width, float height, float dialogWidth, float dialogHeight) {
        return new UiRect((width - dialogWidth) / 2, (height - dialogHeight) / 2,
                dialogWidth, dialogHeight);
    }

    public static void surface(UiRenderer ui, UiRect panel, Surface style) {
        surface(ui, panel, style, Overlay.SCREEN);
    }

    public static void surface(UiRenderer ui, UiRect panel, Surface style, Overlay overlay) {
        if (overlay.panelBlurLevels() > 0)
            ui.blur(panel.x(), panel.y(), panel.width(), panel.height(), style.radius(),
                    overlay.panelBlurLevels(), overlay.panelBlurMix());
        ui.shadow(panel.x(), panel.y(), panel.width(), panel.height(), style.radius(), 0,
                style.shadowBlur(), 0, style.shadowOffsetY(), style.shadowColor());
        if (style.fillTop() == style.fillBottom())
            ui.rect(panel.x(), panel.y(), panel.width(), panel.height(), style.radius(), style.fillTop());
        else
            ui.gradient(panel.x(), panel.y(), panel.width(), panel.height(), style.radius(),
                    style.fillTop(), style.fillBottom());
        if ((style.borderTop() >>> 24) != 0 || (style.borderBottom() >>> 24) != 0)
            ui.border(panel.x(), panel.y(), panel.width(), panel.height(), style.radius(), 1,
                    style.borderTop(), style.borderBottom());
    }

    /** Every modal names itself the same way: left-aligned title, optional subtitle beneath. */
    public static void header(UiRenderer ui, Frame frame, UiRect panel, String title,
                              TextEngine.Style titleStyle, String subtitle,
                              TextEngine.Style subtitleStyle, int titleColor, int subtitleColor) {
        float x = panel.x() + frame.padding(), max = frame.contentWidth(panel);
        ui.text(fit(ui, title, titleStyle, max), x, panel.y() + frame.title(), titleStyle, titleColor);
        if (subtitle != null && !subtitle.isEmpty())
            ui.text(fit(ui, subtitle, subtitleStyle, max), x, panel.y() + frame.subtitle(),
                    subtitleStyle, subtitleColor);
    }

    /** The shared open/close fade; pass the screen's own channel so tracks stay independent. */
    public static float fade(UiMotion motion, Object channel, boolean open, long now) {
        return motion.value(channel, open ? 1 : 0, FADE_MILLIS, false, now);
    }

    /** True once a closing dialog has fully faded and its content can be dropped. */
    public static boolean settled(UiMotion motion, Object channel, long now) {
        return motion.isSettled(channel, now);
    }

    /** Button chrome only; callers draw their own label so type and alignment stay local. */
    public static void button(UiRenderer ui, UiRect r, Button style, float hover, boolean focusRing) {
        ui.shadow(r.x(), r.y(), r.width(), r.height(), r.height() / 2, 0, 2, 0, 2, 0x60000000);
        if (style.fillTop() == style.fillBottom())
            ui.rect(r.x(), r.y(), r.width(), r.height(), r.height() / 2, style.fillTop());
        else
            ui.gradient(r.x(), r.y(), r.width(), r.height(), r.height() / 2,
                    style.fillTop(), style.fillBottom());
        if (hover > 0f)
            ui.rect(r.x(), r.y(), r.width(), r.height(), r.height() / 2,
                    UiMotion.alpha(HOVER_WASH, hover));
        if ((style.borderTop() >>> 24) != 0 || (style.borderBottom() >>> 24) != 0)
            ui.border(r.x(), r.y(), r.width(), r.height(), r.height() / 2, 1,
                    style.borderTop(), style.borderBottom());
        if (focusRing)
            ui.border(r.x() - 1, r.y() - 1, r.width() + 2, r.height() + 2,
                    r.height() / 2 + 1, 1, FOCUS);
    }

    /** Standard footer action: shared chrome and a centred label, dimmed while unavailable. */
    public static void footerButton(UiRenderer ui, UiRect r, Button style, String label,
                                    TextEngine.Style textStyle, boolean enabled, float hover,
                                    boolean focusRing) {
        button(ui, r, enabled ? style : DISABLED, hover, focusRing);
        centeredText(ui, label, r.x() + r.width() / 2,
                r.y() + r.height() / 2 + textStyle.size() * .335f, textStyle,
                enabled ? 0xffffffff : 0xff9a98aa);
    }

    /** Standard form field chrome, shared by every dialog input in the client. */
    public static void field(UiRenderer ui, UiRect r, boolean focused) {
        ui.rect(r.x(), r.y(), r.width(), r.height(), FIELD_RADIUS, FIELD_FILL);
        ui.border(r.x(), r.y(), r.width(), r.height(), FIELD_RADIUS, focused ? 1.5f : 2,
                focused ? FIELD_FOCUS : FIELD_BORDER);
    }

    /** Horizontal centring around {@code centerX} at the given baseline. */
    public static void centeredText(UiRenderer ui, String text, float centerX, float baseline,
                                    TextEngine.Style style, int color) {
        ui.text(text, centerX - ui.textWidth(text, style) / 2, baseline, style, color);
    }

    private static String fit(UiRenderer ui, String text, TextEngine.Style style, float maxWidth) {
        if (ui.textWidth(text, style) <= maxWidth) return text;
        int end = text.length();
        while (end > 0 && ui.textWidth(text.substring(0, end) + "…", style) > maxWidth)
            end = text.offsetByCodePoints(end, -1);
        return end == 0 ? "…" : text.substring(0, end) + "…";
    }
}
