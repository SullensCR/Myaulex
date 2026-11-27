package myau.render.ui;

import myau.render.font.TextEngine;
import java.util.Map;

/**
 * One shared dialog and popup system for the ClickGUI, Account Manager and Server List.
 * It owns the chrome every modal repeats: the dimmed blurred backdrop, centred geometry,
 * the surfaced panel with its inside stroke and shadow, the header and footer rules,
 * button chrome with hover and focus, the open/close fade and zoom, and their settle check.
 * Screens keep their own modal bookkeeping and content; changing the chrome, the layout
 * rule or the timing here changes it everywhere.
 */
public final class UiDialog {
    public static TextEngine.Style font(float size, float weight) {
        return new TextEngine.Style("google-sans-flex", size, Map.of("opsz",18f,"wdth",100f,
                "wght",weight,"GRAD",0f,"ROND",0f,"slnt",0f));
    }
    public static final TextEngine.Style TITLE = font(12,700), DESCRIPTION = font(10,400),
            LABEL = new TextEngine.Style("varela",11,Map.of()), INPUT = font(10,400),
            PLACEHOLDER = font(10,200), BUTTON_TEXT = font(10.844444f,400);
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

    /** Screen dimming is separate from the panel's uniform, silhouette-clipped blur. */
    public record Overlay(int dim, int backdropBlurLevels, float backdropBlurMix,
                          int panelBlurLevels, float panelBlurMix) {
        public static final Overlay DIM = new Overlay(0x55000000, 0, 0, 0, 0);
        public static final Overlay SCREEN = new Overlay(0x55000000, 0, 0, 0, 0);
        public static final Overlay PANEL = new Overlay(0x55000000, 0, 0, 0, 0);
    }

    /**
     * Shared modal frame rules: header baselines, content inset and a footer that pins a pair
     * of content-sized buttons to the bottom. Both scales follow the same rules; each screen
     * picks the one that matches its type size.
     */
    public record Frame(float padding, float title, float subtitle, float content,
                        float buttonHeight, float buttonGap, float footerInset) {
        /** ClickGUI dialogs. */
        public static final Frame PANEL = new Frame(17, 40, 65, 81, 40, 8, 17);
        /** Account Manager and Server List dialogs. */
        public static final Frame COMPACT = new Frame(14, 24, 43, 60, 20, 8, 18);

        public float contentWidth(UiRect panel) {
            return panel.width() - 2 * padding;
        }

        public float footerTop(UiRect panel) {
            return panel.y() + panel.height() - footerInset - buttonHeight;
        }

        public Frame withButtonScale(float scale) {
            return new Frame(padding,title,subtitle,content,BUTTON_HEIGHT*scale,COMPACT.buttonGap()*scale,footerInset);
        }

        public float buttonWidth(float textWidth) { return textWidth + buttonHeight; }

        /** Cancel on the left, the confirming action on the right. */
        public ButtonPair footer(UiRect panel, float cancelTextWidth, float primaryTextWidth) {
            float cancelWidth = buttonWidth(cancelTextWidth);
            float primaryWidth = buttonWidth(primaryTextWidth);
            float x = panel.x() + (panel.width() - cancelWidth - primaryWidth - buttonGap) / 2;
            return new ButtonPair(new UiRect(x, footerTop(panel), cancelWidth, buttonHeight),
                    new UiRect(x + cancelWidth + buttonGap, footerTop(panel), primaryWidth, buttonHeight));
        }

        /** Ten points per side at the reference 20-point height, following the frame scale. */
        public UiRect action(UiRect panel, float textWidth) {
            float width = buttonWidth(textWidth);
            return new UiRect(panel.x() + (panel.width() - width) / 2, footerTop(panel), width, buttonHeight);
        }
    }

    public record ButtonPair(UiRect cancel, UiRect primary) {}

    /** The one dialog surface: translucent ink, inset stroke and a soft drop shadow. */
    public static final float RADIUS = 15f;
    public static final Surface DIALOG = Surface.outlined(RADIUS, 0xbf000000,
            0x40ffffff, 0x40ffffff, 40.666664f, 0, 0x4d000000);
    /** The one list popup surface: dropdowns and attached selectors. */
    public static final Surface POPUP = Surface.gradient(8, 0xff2e2f4b, 0xff1d1e33,
            0xff4a4b78, 12, 0x99000000);

    public static final Button PRIMARY = Button.solid(0xff007aff);
    public static final Button SECONDARY = Button.solid(0xff34343a);
    public static final Button DANGER = Button.solid(0xffe44848);
    public static final Button POSITIVE = Button.solid(0xff007aff);
    public static final Button DISABLED = Button.solid(0xff303148);

    public static final float FIELD_RADIUS = 4f;
    public static final int FIELD_FILL = 0x40ffffff, FIELD_BORDER = 0x40ffffff;
    public static final float HIGHLIGHT_STROKE = .7f;
    public static final int FOCUS = 0x73ffffff;
    public static final long OPEN_MILLIS = 180, CLOSE_MILLIS = 140;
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
        if (panel.empty()) return;
        if (style == DIALOG) {
            var masks = UiDialogSkin.masks(panel, ui.pixelScale(), true, false);
            ui.blurMaskPoints(masks.fill(), panel, 20);
            float pad = masks.shadowPadding();
            ui.fillMask(masks.shadow(),panel.x()-pad,panel.y()-pad,
                    masks.shadow().getWidth()*2f,masks.shadow().getHeight()*2f,0x4d000000);
            ui.fillMask(masks.fill(),panel.x(),panel.y(),panel.width(),panel.height(),0xb3757597);
            ui.fillMask(masks.fill(),panel.x(),panel.y(),panel.width(),panel.height(),0xbf000000);
            ui.fillMask(masks.border(),panel.x(),panel.y(),panel.width(),panel.height(),0x40ffffff);
            return;
        }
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
        titleStyle = frame == Frame.PANEL ? font(24,700) : TITLE;
        subtitleStyle = frame == Frame.PANEL ? font(20,400) : DESCRIPTION;
        float x = panel.x() + panel.width()/2, max = frame.contentWidth(panel);
        centeredText(ui, fit(ui, title, titleStyle, max), x, panel.y() + frame.title(), titleStyle, 0xffffffff);
        if (subtitle != null && !subtitle.isEmpty())
            centeredText(ui, fit(ui, subtitle, subtitleStyle, max), x, panel.y() + frame.subtitle(),
                    subtitleStyle, subtitleColor);
    }

    public record Appearance(float alpha, float scale) {
        public Appearance over(Appearance parent) {
            return new Appearance(alpha * parent.alpha, scale * parent.scale);
        }
    }
    private record DialogScale(Object channel) {}

    public static void resetAnimation(UiMotion motion, Object channel, boolean shown) {
        motion.reset(channel, shown ? 1 : 0);
        motion.reset(new DialogScale(channel), shown ? 1 : .90f);
    }

    public static Appearance animate(UiMotion motion, Object channel, boolean open, long now) {
        long duration = open ? OPEN_MILLIS : CLOSE_MILLIS;
        float alpha = motion.value(channel, open ? 1 : 0, duration, false, now);
        float scale = motion.value(new DialogScale(channel), open ? 1 : 1.10f, duration, true, now, true);
        return new Appearance(alpha, motion.mode() == UiMotion.Mode.FULL ? scale : 1);
    }

    public static float unscale(float coordinate, float extent, float scale) {
        return extent/2 + (coordinate-extent/2)/scale;
    }

    /** True once a closing dialog has fully faded and its content can be dropped. */
    public static boolean settled(UiMotion motion, Object channel, long now) {
        return motion.isSettled(channel, now);
    }

    public static float referenceScale(float width, float height) { return Math.min(width/854f,height/480f); }

    public static final float BUTTON_HEIGHT = 20, ICON_SIZE = 14, ICON_GAP = 6, BUTTON_PADDING = 10;
    public static final float ICON_BUTTON_WIDTH = ICON_SIZE + 2*BUTTON_PADDING;
    private record ButtonHover(Object action) {}
    private record ButtonAvailability(Object action) {}

    public static float buttonHover(UiMotion motion, Object action, boolean hovered, long now) {
        return motion.value(new ButtonHover(action),hovered ? 1 : 0,100,false,now);
    }

    public static float actionWidth(UiRenderer ui, String label, boolean hasIcon) {
        return 2*BUTTON_PADDING+(label.isEmpty()?0:ui.textWidth(label,BUTTON_TEXT))
                +(hasIcon?ICON_SIZE+(label.isEmpty()?0:ICON_GAP):0);
    }

    public static float buttonAvailability(UiMotion motion, Object action, boolean enabled, long now) {
        return motion.value(new ButtonAvailability(action),enabled ? 1 : 0,100,false,now);
    }

    /** Button chrome only; callers draw their own label so type and alignment stay local. */
    public static void button(UiRenderer ui, UiRect r, Button style, float hover, boolean focusRing) {
        button(ui,r,style,hover,focusRing,1);
    }

    private static void button(UiRenderer ui, UiRect r, Button style, float hover, boolean focusRing, float availability) {
        button(ui, r, style, hover, focusRing, availability, r.height()/2);
    }

    public static void button(UiRenderer ui, UiRect r, Button style, float hover, boolean focusRing,
                              float availability, float radius) {
        if (r.empty()) return;
        int top=mixColor(DISABLED.fillTop(),style.fillTop(),availability);
        int bottom=mixColor(DISABLED.fillBottom(),style.fillBottom(),availability);
        boolean sculpted = style == PRIMARY || style == SECONDARY || style == DANGER
                || style == POSITIVE || style == DISABLED;
        float effectScale=sculpted?r.height()/BUTTON_HEIGHT:1;
        boolean rectangular = radius < r.height()/2;
        var masks = sculpted ? UiDialogSkin.buttonMasks(r, ui.pixelScale(), radius) : null;
        ui.shadow(r.x(), r.y(), r.width(), r.height(), radius, 0,
                sculpted ? 3*effectScale : 2, 0, sculpted ? 0 : 2, sculpted ? 0x66000000 : 0x60000000);
        if (rectangular && masks != null && top == bottom)
            ui.fillMask(masks.fill(),r.x(),r.y(),r.width(),r.height(),top);
        else if (top == bottom)
            ui.rect(r.x(), r.y(), r.width(), r.height(), radius, top);
        else
            ui.gradient(r.x(), r.y(), r.width(), r.height(), radius, top, bottom);
        if (sculpted) {
            if (style == SECONDARY) {
                ui.fillMask(masks.top(),r.x(),r.y(),r.width(),r.height(),UiMotion.alpha(0x4dffffff,1-availability));
                ui.fillMask(masks.softTop(),r.x(),r.y(),r.width(),r.height(),UiMotion.alpha(0x1affffff,availability));
            } else ui.fillMask(masks.top(),r.x(),r.y(),r.width(),r.height(),0x4dffffff);
            ui.fillMask(masks.bottom(),r.x(),r.y(),r.width(),r.height(),0x4d000000);
        }
        if (hover > 0f) {
            int wash = UiMotion.alpha(HOVER_WASH, hover * availability);
            if (rectangular && masks != null) ui.fillMask(masks.fill(),r.x(),r.y(),r.width(),r.height(),wash);
            else ui.rect(r.x(), r.y(), r.width(), r.height(), radius, wash);
        }
        if ((style.borderTop() >>> 24) != 0 || (style.borderBottom() >>> 24) != 0)
            ui.border(r.x(), r.y(), r.width(), r.height(), radius, effectScale,
                    mixColor(DISABLED.borderTop(),style.borderTop(),availability),
                    mixColor(DISABLED.borderBottom(),style.borderBottom(),availability));
        if (focusRing || hover > 0) {
            int outline = UiMotion.alpha(FOCUS,Math.max(focusRing?1:0,hover)*availability);
            if (rectangular && masks != null) ui.fillMask(masks.border(),r.x(),r.y(),r.width(),r.height(),outline);
            else ui.border(r.x(),r.y(),r.width(),r.height(),radius,HIGHLIGHT_STROKE*effectScale,outline);
        }
    }

    /** Standard footer action: shared chrome and a centred label, dimmed while unavailable. */
    public static void footerButton(UiRenderer ui, UiRect r, Button style, String label,
                                    TextEngine.Style textStyle, boolean enabled, float hover,
                                    boolean focusRing) {
        footerButton(ui,r,style,label,textStyle,enabled ? 1f : 0f,hover,focusRing);
    }

    public static void footerButton(UiRenderer ui, UiRect r, Button style, String label,
                                    TextEngine.Style textStyle, float availability, float hover,
                                    boolean focusRing) {
        contentButton(ui,r,style,label,textStyle,null,0,availability,hover,focusRing);
    }

    public static void actionButton(UiRenderer ui, UiRect r, Button style, String label,
                                    java.awt.image.BufferedImage icon, float rotation,
                                    float availability, float hover, boolean focusRing) {
        contentButton(ui,r,style,label,BUTTON_TEXT,icon,rotation,availability,hover,focusRing);
    }

    private static void contentButton(UiRenderer ui, UiRect r, Button style, String label,
                                    TextEngine.Style textStyle, java.awt.image.BufferedImage icon, float rotation,
                                    float availability, float hover, boolean focusRing) {
        button(ui,r,style,hover,focusRing,availability);
        textStyle=font(textStyle.size(),400);
        float textWidth=label.isEmpty()?0:ui.textWidth(label,textStyle);
        float contentWidth=textWidth+(icon==null?0:ICON_SIZE+(label.isEmpty()?0:ICON_GAP));
        float x=r.x()+(r.width()-contentWidth)/2;
        if(icon!=null) {
            float scale=ICON_SIZE/Math.max(icon.getWidth(),icon.getHeight());
            float w=icon.getWidth()*scale,h=icon.getHeight()*scale;
            ui.image(icon,x+(ICON_SIZE-w)/2,r.y()+(r.height()-h)/2,w,h,rotation,.35f+.65f*availability);
            x+=ICON_SIZE+(label.isEmpty()?0:ICON_GAP);
        }
        if(!label.isEmpty()) ui.text(label,x,r.y()+r.height()/2+textStyle.size()*.335f,textStyle,
                mixColor(0xff9a98aa,0xffffffff,availability));
    }

    /** Standard form field chrome, shared by every dialog input in the client. */
    public static void field(UiRenderer ui, UiRect r, boolean focused) {
        if (r.empty()) return;
        var masks = UiDialogSkin.masks(r, ui.pixelScale(), false, true);
        ui.fillMask(masks.fill(),r.x(),r.y(),r.width(),r.height(),FIELD_FILL);
        ui.fillMask(masks.top(),r.x(),r.y(),r.width(),r.height(),0x66000000);
        if (focused) ui.fillMask(masks.border(),r.x(),r.y(),r.width(),r.height(),FOCUS);
    }

    public static void highlight(UiRenderer ui, UiRect r, float radius, float amount) {
        ui.border(r.x(),r.y(),r.width(),r.height(),radius,HIGHLIGHT_STROKE,UiMotion.alpha(FOCUS,amount));
    }

    /** Horizontal centring around {@code centerX} at the given baseline. */
    public static void centeredText(UiRenderer ui, String text, float centerX, float baseline,
                                    TextEngine.Style style, int color) {
        ui.text(text, centerX - ui.textWidth(text, style) / 2, baseline, style, color);
    }

    private static int mixColor(int from, int to, float amount) {
        int result=0;
        for(int shift=0;shift<=24;shift+=8)
            result|=Math.round(((from>>>shift)&255)*(1-amount)+((to>>>shift)&255)*amount)<<shift;
        return result;
    }

    private static String fit(UiRenderer ui, String text, TextEngine.Style style, float maxWidth) {
        if (ui.textWidth(text, style) <= maxWidth) return text;
        int end = text.length();
        while (end > 0 && ui.textWidth(text.substring(0, end) + "…", style) > maxWidth)
            end = text.offsetByCodePoints(end, -1);
        return end == 0 ? "…" : text.substring(0, end) + "…";
    }
}
