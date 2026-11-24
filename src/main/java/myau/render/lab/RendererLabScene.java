package myau.render.lab;

import java.util.Map;
import myau.render.font.TextEngine;
import myau.render.ui.UiRenderer;

/**
 * Representative renderer component probe, usable by the screen or a real-GL probe.
 * This Lab does not claim that ordinary Minecraft screens have been reskinned.
 * Caller owns the frame and renderer surface lifecycle.
 */
public final class RendererLabScene {
    private static final int INK = 0xfff4f3fa;
    private static final int MUTED = 0xffa7a6b5;
    private static final int PANEL = 0xd21b1b25;
    private static final int ACCENT = 0xffb29cff;
    private static final TextEngine.Style BODY = new TextEngine.Style("sn-pro", 12,
            Map.of("wght", 400f));
    private static final TextEngine.Style HEAVY = new TextEngine.Style("sn-pro", 14,
            Map.of("wght", 650f));
    private RendererLabScene() { }

    public static void render(UiRenderer ui, LabUiState state, float width, float height, long nowNanos,
                              int mouseX, int mouseY) {
        LabUiState.Layout l = state.layout(width, height, nowNanos);
        state.rebuildHits(l, nowNanos);
        state.pointer(mouseX,mouseY,nowNanos);

        ui.beginLayer(0);
        ui.rect(0, 0, width, height, 0, 0xff101017);
        ui.gradient(0, 0, width, 46, 0, 0xff1b1b27, 0xff14141d);
        String title = "MYAULEX  /  RENDERER LAB";
        text(ui, title, 24, 29, HEAVY, INK);
        String headerHint = width < 760 ? "F8  ·  LAB" : "F8  ·  LIVE COMPONENTS";
        float hintX = width - ui.textWidth(headerHint, BODY) - 24;
        if (hintX > 24 + ui.textWidth(title, HEAVY) + 12)
            text(ui, headerHint, hintX, 28, BODY, MUTED);
        ui.pushClip(l.viewport().x(), l.viewport().y(), l.viewport().width(), l.viewport().height());

        drawBackdropPattern(ui, l.backPanel());
        float blurMix = .82f * state.blurMix(nowNanos);
        if (blurMix > .01f) ui.blur(l.backPanel().x(), l.backPanel().y(), l.backPanel().width(),
                l.backPanel().height(), 18, 3, blurMix);
        panel(ui, l.backPanel(), "COMPOSITION", "Layered surface", state.shadowsEnabled());
        text(ui, "Overlapping panels", l.backPanel().x() + 18, l.backPanel().y() + 75, HEAVY, INK);
        text(ui, "Hover and drag the floating card", l.backPanel().x() + 18, l.backPanel().y() + 98, BODY, MUTED);
        ui.rect(l.backPanel().x() + 18, l.backPanel().y() + 120, l.backPanel().width() - 36, 54, 12, 0xff292936);
        text(ui, "Sample surface  ·  92%", l.backPanel().x() + 30, l.backPanel().y() + 153, BODY, INK);
        ui.rect(l.backPanel().x() + 30, l.backPanel().y() + 188, 76, 25, 13, 0xff413958);
        text(ui, "POPOVER", l.backPanel().x() + 40, l.backPanel().y() + 205, BODY, 0xffe0d7ff);
        control(ui,state,"modal-open",new LabRect(l.backPanel().x()+18,l.backPanel().y()+224,146,30),"Open modal preview",false,nowNanos);

        panel(ui, l.typePanel(), "TYPE SPECIMEN", state.selectedFont(), state.shadowsEnabled());
        ui.pushClip(l.typePanel().x(), l.typePanel().y(), l.typePanel().width(), l.typePanel().height());
        String[] samples = {"9 px · Small type", "10 px · Small type",
                "11 px · AV To Wa · ffi", "12 px · cafe\u0301 / A\u030A",
                "14 px · abc אבג 123", "16 px · Display",
                "20 px · Display", "12 px · Coverage probe Ω 😀"};
        float sampleY = l.typePanel().y() + 74;
        for (int i = 0; i < samples.length; i++) {
            float size = new float[]{9, 10, 11, 12, 14, 16, 20, 12}[i];
            float sampleWeight = i == 5 ? state.weight() : i == 6 ? 650f : 400f;
            String font = state.selectedFont().equals("SN Pro") ? "sn-pro" : "google-sans-flex";
            TextEngine.Style style = new TextEngine.Style(font, size,
                    Map.of("wght", sampleWeight));
            text(ui, samples[i], l.typePanel().x() + 18, sampleY, style, i < 2 ? MUTED : INK);
            sampleY += 21;
        }
        float controlY = l.typePanel().y() + 280;
        control(ui,state,"dropdown", l.menu(), state.selectedFont() + "  /  Regular", false,nowNanos);
        chevron(ui, l.menu(), state.openMenu() == null);
        text(ui, "Google Sans Flex axis samples", l.typePanel().x() + 18,
                controlY + 18, BODY, MUTED);
        axisSample(ui, l.typePanel().x() + 18, controlY + 36, "opsz 10 · wdth 88 · wght 400", "GRAD 0 · ROND 0 · slnt 0",
                10, 88, 400, 0, 0, 0);
        axisSample(ui, l.typePanel().x() + 18, controlY + 64, "opsz 24 · wdth 100 · wght 650", "GRAD 45 · ROND 50 · slnt 0",
                24, 100, 650, 45, 50, 0);
        axisSample(ui, l.typePanel().x() + 18, controlY + 92, "opsz 48 · wdth 120 · wght 850", "GRAD 80 · ROND 90 · slnt -8",
                48, 120, 850, 80, 90, -8);
        ui.popClip();
        panel(ui, l.effectsPanel(), "EFFECTS", "Tune the surface", state.shadowsEnabled());
        ui.pushClip(l.effectsPanel().x(), l.effectsPanel().y(), l.effectsPanel().width(), l.effectsPanel().height());
        control(ui,state,"blur-toggle", new LabRect(l.effectsPanel().x() + 20, l.effectsPanel().y() + 90, 122, 28),
                "Blur  " + (state.blurEnabled() ? "On" : "Off"), state.blurEnabled(),nowNanos);
        control(ui,state,"shadow-toggle", new LabRect(l.effectsPanel().x() + 20, l.effectsPanel().y() + 128, 132, 28),
                "Soft shadow  " + (state.shadowsEnabled() ? "On" : "Off"), state.shadowsEnabled(),nowNanos);
        text(ui, "SN Pro weight  " + Math.round(state.weight()), l.effectsPanel().x() + 20,
                l.effectsPanel().y() + 188, BODY, MUTED);
        LabRect slider = new LabRect(l.effectsPanel().x() + 20, l.effectsPanel().y() + 203,
                l.effectsPanel().width() - 40, 5);
        ui.rect(slider.x(), slider.y(), slider.width(), slider.height(), 3, 0xff484653);
        float knob = slider.x() + slider.width() * (state.weight() - 200) / 700;
        ui.rect(slider.x(), slider.y(), knob - slider.x(), slider.height(), 3, ACCENT);
        ui.rect(knob - 5, slider.y() - 5, 10, 15, 5, 0xffe5dcff);
        ui.icon(l.effectsPanel().x() + 23, l.effectsPanel().y() + 246, 26, INK, state.shadowsEnabled());
        text(ui, "Rounded vector stroke", l.effectsPanel().x() + 60,
                l.effectsPanel().y() + 263, BODY, MUTED);
        if (state.diagnosticsDue(nowNanos)) state.sampleDiagnostics(ui.status(), nowNanos);
        float statusWidth = Math.max(1, l.effectsPanel().width() - 40);
        java.util.List<String> statusLines = wrap(state.diagnosticsSnapshot(), BODY, statusWidth, 2, ui);
        for (int i = 0; i < statusLines.size(); i++) {
            text(ui, statusLines.get(i), l.effectsPanel().x() + 20,
                    l.effectsPanel().y() + 300 + i * 14, BODY, MUTED);
        }
        ui.popClip();
        drawTextComparison(ui, state, l.textPanel());
        ui.popClip();

        if ("font".equals(state.openMenu()) && state.menuProgress(nowNanos) > .01f) {
            ui.pushClip(l.viewport().x(), l.viewport().y(), l.viewport().width(), l.viewport().height());
            ui.beginLayer(1);
            LabRect menu = state.menuBounds(l,nowNanos);
            ui.beginComposite(state.menuProgress(nowNanos));
            float reveal = 84;
            if (state.shadowsEnabled()) ui.shadow(menu.x(), menu.y(), menu.width(), reveal, 12, 8, 16, 0, 4, 0x99000000);
            ui.pushClip(menu.x(), menu.y(), menu.width(), reveal);
            ui.rect(menu.x(), menu.y(), menu.width(), reveal, 12, 0xff292936);
            if (reveal >= 42) text(ui, "SN Pro", menu.x() + 14, menu.y() + 28, BODY, INK);
            if (reveal >= 84) text(ui, "Google Sans Flex", menu.x() + 14, menu.y() + 70, BODY, INK);
            ui.popClip();
            ui.endComposite();
            ui.popClip();
        }

        if (state.modalProgress(nowNanos) > .001f) {
            float p = state.modalProgress(nowNanos);
            ui.beginLayer(2);
            ui.beginComposite(p);
            ui.rect(0, 0, width, height, 0, 0x69000000);
            LabRect m = state.modalBounds(l, nowNanos);
            if (state.shadowsEnabled()) ui.shadow(m.x(), m.y(), m.width(), m.height(), 18, 10, 24, 0, 7, 0xaa000000);
            ui.blur(m.x(),m.y(),m.width(),m.height(),18,3,1);
            ui.rect(m.x(), m.y(), m.width(), m.height(), 18, 0xdd242430);
            text(ui, "Modal surface", m.x() + 24, m.y() + 38, HEAVY, INK);
            text(ui, "The lower screen is blocked while open.", m.x() + 24, m.y() + 68, BODY, MUTED);
            text(ui, "Escape or close", m.x() + 24, m.y() + 101, BODY, MUTED);
            LabRect modalMenu = new LabRect(m.x() + 24, m.y() + 143, 156, 30);
            control(ui,state,"modal-dropdown", modalMenu, "Modal menu", false,nowNanos);
            chevron(ui, modalMenu, true);
            control(ui,state,"modal-close", new LabRect(m.x() + m.width() - 90, m.y() + 18, 66, 28), "Close  ×", false,nowNanos);
        if (state.modalProgress(nowNanos) > .01f && "modal".equals(state.openMenu())) {
            ui.pushClip(l.viewport().x(), l.viewport().y(), l.viewport().width(), l.viewport().height());
            ui.beginLayer(3);
            ui.beginComposite(state.menuProgress(nowNanos));
            float reveal = 52;
            LabRect modal = state.modalBounds(l, nowNanos);
            LabRect menu = state.menuBounds(l,nowNanos);
            if (state.shadowsEnabled()) ui.shadow(menu.x(), menu.y(), menu.width(), menu.height(), 10, 7, 12, 0, 3, 0x99000000);
            ui.pushClip(menu.x(), menu.y(), menu.width(), menu.height());
            ui.rect(menu.x(), menu.y(), menu.width(), menu.height(), 10, 0xff31313e);
            if (reveal >= 26) text(ui, "Sample A", menu.x() + 12, menu.y() + 19, BODY, INK);
            if (reveal >= 52) text(ui, "Sample B", menu.x() + 12, menu.y() + 44, BODY, INK);
            ui.popClip();
            ui.endComposite();
            ui.popClip();
        }
            ui.endComposite();
        }

        ui.beginLayer(4);
        String footer = width < 500 ? "Renderer Lab  ·  Coverage in Effects"
                : "Renderer Lab  ·  glyph coverage probe shown in Effects";
        text(ui, footer, 18, height - 12, BODY, 0xffb7b5c4);
    }

    private static void drawTextComparison(UiRenderer ui, LabUiState state, LabRect r) {
        panel(ui, r, "TEXT ALIGNMENT", state.selectedFont() + " · wght " + Math.round(state.weight()),
                state.shadowsEnabled());
        ui.pushClip(r.x(), r.y(), r.width(), r.height());
        boolean stacked = r.width() < 640;
        float columnWidth = stacked ? r.width() : r.width() * .5f;
        String font = state.selectedFont().equals("SN Pro") ? "sn-pro" : "google-sans-flex";
        float[] sizes = {10, 12, 16};
        String[] samples = {"10 px · Myaulex V2", "12 px · Sullens · AV fi", "16 px · PacketAnalyzer"};
        float[] baselines = {108, 136, 168};
        for (int column = 0; column < 2; column++) {
            float x = r.x() + (stacked ? 0 : column * columnWidth);
            float y = r.y() + (stacked ? column * 116 : 0);
            text(ui, column == 0 ? "Fractional placement" : "Pixel aligned", x + 18, y + 82, BODY, ACCENT);
            ui.pushClip(x + 12, y + 88, columnWidth - 24, 90);
            for (int i = 0; i < samples.length; i++) {
                TextEngine.Style style = new TextEngine.Style(font, sizes[i], Map.of("wght", state.weight()));
                // A fixed fractional offset makes the alignment comparison visible at integer GUI scales too.
                if (column == 0) ui.textFractional(samples[i], x + 18.35f, y + baselines[i] + .35f, style, INK);
                else ui.text(samples[i], x + 18.35f, y + baselines[i] + .35f, style, INK);
            }
            ui.popClip();
        }
        text(ui, "Same font · same smoothing", r.x() + 18, r.y() + r.height() - 18, BODY, MUTED);
        ui.popClip();
    }

    private static void panel(UiRenderer ui, LabRect r, String eyebrow, String title, boolean shadow) {
        if (shadow) ui.shadow(r.x(), r.y(), r.width(), r.height(), 16, 7, 18, 0, 3, 0x70000000);
        ui.rect(r.x(), r.y(), r.width(), r.height(), 16, PANEL);
        ui.border(r.x(), r.y(), r.width(), r.height(), 16, 1, 0x337d7b91);
        text(ui, eyebrow, r.x() + 18, r.y() + 27, BODY, ACCENT);
        text(ui, title, r.x() + 18, r.y() + 52, HEAVY, INK);
    }

    private static void control(UiRenderer ui,LabUiState state,String id,LabRect r,String label,boolean active,long now) {
        float hover=state.hover(id,now),press=state.press(id,now),selection=state.selected(id,active,now);
        if(state.shadowsEnabled()) ui.shadow(r.x(),r.y(),r.width(),r.height(),r.height()/2,0,3,0,2*(1-press),myau.render.ui.UiMotion.alpha(0x50000000,.6f+.4f*hover));
        ui.rect(r.x(),r.y(),r.width(),r.height(),r.height()/2,0xff2b2b37);
        ui.rect(r.x(),r.y(),r.width(),r.height(),r.height()/2,myau.render.ui.UiMotion.alpha(0xff413958,selection));
        ui.rect(r.x(),r.y(),r.width(),r.height(),r.height()/2,myau.render.ui.UiMotion.alpha(0x18ffffff,hover));
        ui.rect(r.x(),r.y(),r.width(),r.height(),r.height()/2,myau.render.ui.UiMotion.alpha(0x40000000,press));
        text(ui, label, r.x() + 11, r.y() + r.height() * .67f, BODY, active ? 0xffe0d7ff : INK);
    }

    private static void chevron(UiRenderer ui, LabRect r, boolean down) {
        float cx = r.x() + r.width() - 15;
        float cy = r.y() + r.height() * .5f;
        float dy = down ? 1.5f : -1.5f;
        ui.line(cx - 3, cy - dy, cx, cy + dy, 1.6f, 0xffd8d5e2);
        ui.line(cx, cy + dy, cx + 3, cy - dy, 1.6f, 0xffd8d5e2);
    }

    private static java.util.List<String> wrap(String value, TextEngine.Style style, float maxWidth,
                                                int maxLines, UiRenderer ui) {
        java.util.ArrayList<String> lines = new java.util.ArrayList<>(maxLines);
        StringBuilder current = new StringBuilder();
        String[] words = value.split("\\s+");
        for (int i = 0; i < words.length; i++) {
            String candidate = current.length() == 0 ? words[i] : current + " " + words[i];
            if (ui.textWidth(candidate, style) <= maxWidth) {
                current.setLength(0);
                current.append(candidate);
                continue;
            }
            if (current.length() == 0) {
                StringBuilder oversized = new StringBuilder(words[i]);
                while (oversized.length() > 0 && ui.textWidth(oversized + "…", style) > maxWidth) oversized.setLength(oversized.length() - 1);
                lines.add(oversized + "…");
                return lines;
            }
            lines.add(current.toString());
            current.setLength(0);
            if (lines.size() == maxLines - 1) {
                StringBuilder last = new StringBuilder();
                for (int j = i; j < words.length; j++) {
                    if (last.length() > 0) last.append(' ');
                    last.append(words[j]);
                }
                while (last.length() > 0 && ui.textWidth(last + "…", style) > maxWidth) last.setLength(last.length() - 1);
                lines.add(last + "…");
                return lines;
            }
            current.append(words[i]);
        }
        if (current.length() > 0 && lines.size() < maxLines) lines.add(current.toString());
        return lines;
    }

    private static void text(UiRenderer ui, String s, float x, float baseline, TextEngine.Style style, int color) {
        ui.text(s, x, baseline, style, color);
    }

    private static void drawBackdropPattern(UiRenderer ui, LabRect panel) {
        int[] colors = {0x776d7bff, 0x5560d7f2, 0x665fdfa5, 0x775c76e8, 0x5554d0c8};
        for (int i = 0; i < colors.length; i++) {
            float x = panel.x() + 18 + i * (panel.width() - 54) / (colors.length - 1);
            ui.gradient(x, panel.y() + 32, 30, panel.height() - 64, 15,
                    colors[i], (colors[i] & 0x00ffffff) | 0x22000000);
        }
    }

    private static void axisSample(UiRenderer ui, float x, float baseline, String upper, String lower,
                                   float opsz, float wdth, float wght, float grad, float rond, float slnt) {
        TextEngine.Style style = new TextEngine.Style("google-sans-flex", 8,
                Map.of("opsz", opsz, "wdth", wdth, "wght", wght, "GRAD", grad, "ROND", rond, "slnt", slnt));
        text(ui, upper, x, baseline, style, INK);
        text(ui, lower, x, baseline + 12, style, MUTED);
    }
}
