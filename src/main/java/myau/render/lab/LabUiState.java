package myau.render.lab;

import java.util.ArrayList;
import java.util.List;
import myau.render.ui.UiTransition;
import myau.render.ui.UiMotion;

/** Pure interaction and responsive layout state for Renderer Lab. */
public final class LabUiState {
    public enum Region { SCREEN, POPOVER, MODAL, MODAL_POPOVER, GLOBAL }
    public enum EscapeResult { CLOSED_MODAL, CLOSED_MENU, WAITING_FOR_TRANSITION, CLOSE_SCREEN }

    public record Hit(String id, Region region, LabRect bounds, LabRect clip, String owner) {
        public boolean accepts(float x, float y) {
            return bounds.contains(x, y) && (clip == null || clip.contains(x, y));
        }
    }

    public record Layout(LabRect viewport, LabRect contentClip, LabRect backPanel,
                         LabRect typePanel, LabRect effectsPanel, LabRect textPanel, LabRect menu,
                         LabRect modal, LabRect scrollContent, float scrollMax) { }

    private final List<Hit> hits = new ArrayList<>();
    private final UiTransition modalTransition = new UiTransition(180_000_000L, 0);
    private final UiTransition menuTransition = new UiTransition(180_000_000L, 0);
    private final UiTransition blurTransition = new UiTransition(180_000_000L, 1);
    private final UiMotion feedback=new UiMotion();
    public LabUiState() {
        for(String id:new String[]{"dropdown","blur-toggle","shadow-toggle","modal-open","modal-close","modal-dropdown"}) feedback.reset("hover:"+id,0);
    }
    private final UiTransition scrollTransition=new UiTransition(120_000_000L,0);
    private float scrollTarget;
    private String hover,pressed;
    private long keyReleaseAt=Long.MAX_VALUE;
    public void releaseKey(long now) {keyReleaseAt=now+60_000_000L;}
    public void pointer(float x,float y,long now) { hover=hitTest(x,y,now); }
    public void beginPress(String id,long now) { pressed=id;feedback.reset("press:"+id,0);feedback.value("press:"+id,1,60,false,now); }
    public float hover(String id,long now) {return feedback.value("hover:"+id,id.equals(hover)||id.equals(focused)?1:0,120,false,now);}
    public float press(String id,long now) {return feedback.value("press:"+id,id.equals(pressed)?1:0,id.equals(pressed)?60:100,false,now);}
    public float selected(String id,boolean selected,long now) {return feedback.value("selected:"+id,selected?1:0,140,false,now);}
    public boolean closingContent(long now) {return !modalShown&&modalVisible(now)||!menuShown&&menuProgress(now)>.01f;}
    private UiMotion.Mode mode = UiMotion.Mode.FULL;
    private Layout presented;
    private long presentedAt;
    public void mode(UiMotion.Mode next) {
        if(mode!=next) { modalTransition.finish();menuTransition.finish();blurTransition.finish();scrollTransition.finish();mode=next;feedback.setMode(next); }
    }
    public Layout presented() { return presented; }
    public long presentedAt() { return presentedAt; }
    private void transition(UiTransition transition,boolean shown,long millis,long now) {
        transition.set(shown?1:0,UiMotion.duration(mode,millis,false)*1_000_000L,now);
    }
    private String openMenu;
    private boolean menuShown;
    private boolean modalShown;
    private String focused;
    private String captured;
    private float scroll;
    private float dragOffsetX;
    private float dragOffsetY;
    private float panelX = Float.NaN;
    private float panelY = Float.NaN;
    private boolean blurEnabled = true;
    private boolean shadowsEnabled = true;
    private float weight = 560;
    private String selectedFont = "SN Pro";
    private String diagnosticsSnapshot = "Collecting frame diagnostics…";
    private long diagnosticsSampledAt = Long.MIN_VALUE;

    public Layout layout(float width, float height, long nowNanos) {
        scroll=scrollTransition.value(nowNanos);
        float margin = Math.max(14, Math.min(30, width * .035f));
        float top = 54;
        float bottom = 22;
        LabRect viewport = new LabRect(margin, top, Math.max(1, width - margin * 2), Math.max(1, height - top - bottom));
        float contentHeight = Math.max(540, viewport.height() + 170);
        LabRect contentClip = new LabRect(viewport.x(), viewport.y(), viewport.width(), viewport.height());
        float y = viewport.y() + 12 - scroll;
        float leftW = Math.min(288, Math.max(235, viewport.width() * .32f));
        float rightW = Math.min(330, Math.max(260, viewport.width() * .36f));
        float centerW = Math.max(260, viewport.width() - leftW - rightW - 34);
        if (Float.isNaN(panelX)) panelX = viewport.x();
        if (Float.isNaN(panelY)) panelY = 0;
        LabRect back = new LabRect(panelX, y + panelY, leftW, 355);
        LabRect type = new LabRect(viewport.x() + leftW - 24, y + 40, centerW, 410);
        LabRect effects = new LabRect(viewport.x() + viewport.width() - rightW, y + 15, rightW, 360);
        if (viewport.width() < 760) {
            leftW = viewport.width();
            back = new LabRect(panelX, y + panelY, leftW, 270);
            type = new LabRect(viewport.x() + 14, y + 292, leftW - 14, 410);
            effects = new LabRect(viewport.x() + 28, y + 720, leftW - 28, 340);
            // Keep the last diagnostics row and the panel's bottom padding reachable
            // at maximum scroll, including on compact 854x480-style GUI layouts.
            contentHeight = 12 + 720 + effects.height() + 12;
        }
        float textTop = viewport.width() < 760 ? 1080 : 470;
        LabRect text = new LabRect(viewport.x(), y + textTop, viewport.width(),
                viewport.width() < 640 ? 330 : 214);
        contentHeight = Math.max(contentHeight, 12 + textTop + text.height() + 12);
        LabRect menu = new LabRect(type.x() + 18, type.y() + 244, 188, 38);
        LabRect modal = new LabRect(width * .5f - 178, height * .5f - 104, 356, 208);
        float scrollMax = Math.max(0, contentHeight - viewport.height());
        if(scroll>scrollMax) {
            float correction=scroll-scrollMax;
            back=back.translate(0,correction);type=type.translate(0,correction);effects=effects.translate(0,correction);
            text=text.translate(0,correction);menu=menu.translate(0,correction);
            scroll=scrollTarget=scrollMax;scrollTransition.snap(scroll);
        } else if(scrollTarget>scrollMax) {
            scrollTarget=scrollMax;
            scrollTransition.set(scrollTarget,UiMotion.duration(mode,120,true)*1_000_000L,nowNanos);
        }
        return new Layout(viewport, contentClip, back, type, effects, text, menu, modal,
                new LabRect(viewport.x(), viewport.y(), viewport.width(), contentHeight), scrollMax);
    }

    public void rebuildHits(Layout l, long nowNanos) {
        if(nowNanos>=keyReleaseAt) {pressed=null;keyReleaseAt=Long.MAX_VALUE;}
        presented=l; presentedAt=nowNanos;
        hits.clear();
        float modalAlpha = modalTransition.value(nowNanos);
        float menuAlpha = menuTransition.value(nowNanos);
        if (menuAlpha <= .01f && !menuShown) openMenu = null;
        hits.add(new Hit("panel:composition", Region.SCREEN, l.backPanel(), l.contentClip(), null));
        hits.add(new Hit("screen", Region.SCREEN, l.typePanel(), l.contentClip(), null));
        hits.add(new Hit("screen", Region.SCREEN, l.effectsPanel(), l.contentClip(), null));
        hits.add(new Hit("blur-toggle", Region.SCREEN,
                new LabRect(l.effectsPanel().x() + 20, l.effectsPanel().y() + 90, 122, 28), l.contentClip(), null));
        hits.add(new Hit("shadow-toggle", Region.SCREEN,
                new LabRect(l.effectsPanel().x() + 20, l.effectsPanel().y() + 128, 132, 28), l.contentClip(), null));
        hits.add(new Hit("modal-open", Region.SCREEN,
                new LabRect(l.backPanel().x() + 18, l.backPanel().y() + 224, 146, 30), l.contentClip(), null));
        hits.add(new Hit("weight-slider", Region.SCREEN,
                new LabRect(l.effectsPanel().x() + 20, l.effectsPanel().y() + 194, l.effectsPanel().width() - 40, 20), l.contentClip(), null));
        hits.add(new Hit("dropdown", Region.SCREEN, l.menu(), l.contentClip(), "type-panel"));
        hits.add(new Hit("screen", Region.SCREEN, l.textPanel(), l.contentClip(), null));
        if (menuAlpha > .01f && openMenu != null) {
            LabRect menuBounds = menuBounds(l,nowNanos);
            float revealed = 84;
            if (openMenu.equals("font")) {
                if (revealed >= 42) hits.add(new Hit("menu:sn-pro", Region.POPOVER,
                        new LabRect(menuBounds.x(), menuBounds.y(), menuBounds.width(), 42), l.viewport(), openMenu));
                if (revealed >= 84) hits.add(new Hit("menu:google-sans-flex", Region.POPOVER,
                        new LabRect(menuBounds.x(), menuBounds.y() + 42, menuBounds.width(), 42), l.viewport(), openMenu));
            }
        }
        if (modalAlpha > .01f) {
            LabRect modal = modalBounds(l, nowNanos);
            hits.add(new Hit("modal", Region.MODAL, modal, null, null));
            hits.add(new Hit("modal-close", Region.MODAL,
                    new LabRect(modal.x() + modal.width() - 90, modal.y() + 18, 66, 28), modal, null));
            hits.add(new Hit("modal-dropdown", Region.MODAL,
                    new LabRect(modal.x() + 24, modal.y() + 143, 156, 30), modal, "modal"));
            if (openMenu != null && openMenu.equals("modal")) {
                LabRect b = menuBounds(l,nowNanos);
                if (menuAlpha > .01f) hits.add(new Hit("modal-menu:sample-a", Region.MODAL_POPOVER,
                        new LabRect(b.x(), b.y(), b.width(), 26), l.viewport(), "modal"));
                if (menuAlpha > .01f) hits.add(new Hit("modal-menu:sample-b", Region.MODAL_POPOVER,
                        new LabRect(b.x(), b.y() + 26, b.width(), 26), l.viewport(), "modal"));
            }
            // A modal owns its own menu layer; background popovers are hidden above it.
            if (openMenu != null) hits.removeIf(hit -> hit.region() == Region.POPOVER);
        }
        hits.add(new Hit("diagnostics", Region.GLOBAL,
                new LabRect(l.viewport().x() + l.viewport().width() - 34, 12, 28, 28), null, null));
    }

    public String hitTest(float x, float y, long nowNanos) {
        if(closingContent(nowNanos)) return "transition-block";
        boolean modalActive = modalShown || modalTransition.value(nowNanos) > .01f;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit hit = hits.get(i);
            if (modalActive && hit.region() != Region.MODAL && hit.region() != Region.MODAL_POPOVER && hit.region() != Region.GLOBAL) continue;
            if(menuShown && hit.region()!=Region.GLOBAL && hit.region()!=("modal".equals(openMenu)?Region.MODAL_POPOVER:Region.POPOVER)) continue;
            if (hit.accepts(x, y)) return hit.id();
        }
        return modalActive ? "modal-block" : null;
    }

    public void showModal(boolean show, long nowNanos) {
        modalShown = show;focused=null;captured=null;
        transition(modalTransition,show,show?180:120,nowNanos);
        if (!show) {
            releaseCaptureAndFocus();
            if ("modal".equals(openMenu)) closeMenu(nowNanos);
        }
    }
    public void toggleMenu(String owner, long nowNanos) {
        boolean show = !menuShown || !owner.equals(openMenu);
        focused=null;captured=null;
        if (show) openMenu = owner;
        menuShown = show;
        transition(menuTransition,show,show?180:120,nowNanos);
    }
    public void closeMenu(long nowNanos) { menuShown = false; transition(menuTransition,false,120,nowNanos); }
    public String openMenu() { return openMenu; }
    public boolean menuShown() { return menuShown; }
    public boolean modalShown() { return modalShown; }
    public float modalProgress(long nowNanos) { return modalTransition.value(nowNanos); }
    public boolean modalVisible(long nowNanos) { return modalProgress(nowNanos) > .01f; }
    public LabRect modalBounds(Layout layout, long nowNanos) {
        return layout.modal().translate(0, mode==UiMotion.Mode.FULL ? 8 * (1 - modalProgress(nowNanos)) : 0);
    }
    public LabRect menuBounds(Layout layout,long now) {
        float offset=mode==UiMotion.Mode.FULL?8*(1-menuProgress(now)):0;
        if("modal".equals(openMenu)) {LabRect m=modalBounds(layout,now);return new LabRect(m.x()+24,m.y()+184+offset,178,52);}
        return layout.menu().translate(160,offset);
    }
    public float menuProgress(long nowNanos) { return menuTransition.value(nowNanos); }
    public float blurMix(long nowNanos) { return blurTransition.value(nowNanos); }
    public float scroll() { return scroll; }
    public boolean blurEnabled() { return blurEnabled; }
    public boolean shadowsEnabled() { return shadowsEnabled; }
    public float weight() { return weight; }
    public String selectedFont() { return selectedFont; }
    public boolean diagnosticsDue(long nowNanos) {
        return diagnosticsSampledAt == Long.MIN_VALUE || nowNanos - diagnosticsSampledAt >= 1_000_000_000L;
    }
    public void sampleDiagnostics(String value, long nowNanos) {
        diagnosticsSnapshot = value == null ? "" : value;
        diagnosticsSampledAt = nowNanos;
    }
    public String diagnosticsSnapshot() { return diagnosticsSnapshot; }

    public void activate(String id, float mouseX, Layout layout, long nowNanos) {
        if (id == null || closingContent(nowNanos)) return;
        switch (id) {
            case "blur-toggle" -> { blurEnabled = !blurEnabled; transition(blurTransition,blurEnabled,140,nowNanos); }
            case "shadow-toggle" -> shadowsEnabled = !shadowsEnabled;
            case "modal-open" -> showModal(modalProgress(nowNanos) < .5f, nowNanos);
            case "dropdown" -> toggleMenu("font", nowNanos);
            case "modal-dropdown" -> toggleMenu("modal", nowNanos);
            case "modal-close" -> showModal(false, nowNanos);
            case "weight-slider" -> weight = 200 + 700 * Math.max(0, Math.min(1,
                    (mouseX - (layout.effectsPanel().x() + 20)) / (layout.effectsPanel().width() - 40)));
            case "menu:sn-pro" -> { selectedFont = "SN Pro"; closeMenu(nowNanos); }
            case "menu:google-sans-flex" -> { selectedFont = "Google Sans Flex"; closeMenu(nowNanos); }
            case "modal-menu:sample-a", "modal-menu:sample-b" -> closeMenu(nowNanos);
            default -> { }
        }
    }

    public void setWeightFromPointer(float mouseX, Layout layout) {
        weight = 200 + 700 * Math.max(0, Math.min(1,
                (mouseX - (layout.effectsPanel().x() + 20)) / (layout.effectsPanel().width() - 40)));
    }

    public void scrollBy(float delta, Layout layout) { scrollTarget=scroll = Math.max(0, Math.min(layout.scrollMax(), scroll + delta));scrollTransition.snap(scroll); }

    public boolean onScroll(float delta, Layout layout, long nowNanos) {
        if (modalShown || modalVisible(nowNanos) || menuShown || menuProgress(nowNanos)>.01f) return false;
        scrollTarget=Math.max(0,Math.min(layout.scrollMax(),scrollTarget+delta));
        scrollTransition.set(scrollTarget,UiMotion.duration(mode,120,true)*1_000_000L,nowNanos);
        scroll=scrollTransition.value(nowNanos);
        return true;
    }

    public EscapeResult onEscape(long nowNanos) {
        if (modalShown && "modal".equals(openMenu)) {
            if (menuShown) {
                closeMenu(nowNanos);
                return EscapeResult.CLOSED_MENU;
            }
            if (menuProgress(nowNanos) > .01f) return EscapeResult.WAITING_FOR_TRANSITION;
        }
        if (modalShown) {
            showModal(false, nowNanos);
            return EscapeResult.CLOSED_MODAL;
        }
        if (menuShown) {
            closeMenu(nowNanos);
            return EscapeResult.CLOSED_MENU;
        }
        if (modalVisible(nowNanos) || menuProgress(nowNanos) > .01f) return EscapeResult.WAITING_FOR_TRANSITION;
        return EscapeResult.CLOSE_SCREEN;
    }

    public void beginDrag(String id, float mouseX, float mouseY, float x, float y) {
        captured = id;
        focused = null;
        dragOffsetX = mouseX - x;
        dragOffsetY = mouseY - y;
    }

    public LabRect dragTo(float mouseX, float mouseY, LabRect bounds, LabRect viewport) {
        if (captured == null) return bounds;
        float x = Math.max(viewport.x(), Math.min(viewport.x() + viewport.width() - bounds.width(), mouseX - dragOffsetX));
        float y = Math.max(viewport.y(), Math.min(viewport.y() + viewport.height() - bounds.height(), mouseY - dragOffsetY));
        panelX = x; panelY = y - (viewport.y() + 12 - scroll);
        return new LabRect(x, y, bounds.width(), bounds.height());
    }

    public void focusNext() {
        List<Hit> available=hits.stream().filter(h->!h.id().equals("screen")&&!h.id().equals("diagnostics")&&!h.id().equals("modal")&&!h.id().startsWith("panel:") && (h.clip()==null||(h.bounds().intersect(h.clip()).width()>0 && h.bounds().intersect(h.clip()).height()>0)) && (!modalShown||h.region()==Region.MODAL||h.region()==Region.MODAL_POPOVER) && (!menuShown||h.region()==("modal".equals(openMenu)?Region.MODAL_POPOVER:Region.POPOVER))).toList();
        if(available.isEmpty()) return;
        int index=-1;for(int i=0;i<available.size();i++) if(available.get(i).id().equals(focused)) index=i;
        focus(available.get((index+1)%available.size()).id());
    }
    public boolean adjustWeight(int direction) {float before=weight;weight=Math.max(200,Math.min(900,weight+direction*10));return before!=weight;}
    public void focus(String id) { focused = id; captured = null; }
    public String focused() { return focused; }
    public String captured() { return captured; }
    public void teardown() {
        releaseCaptureAndFocus(); openMenu=null;menuShown=modalShown=false;
        menuTransition.snap(0);modalTransition.snap(0);scrollTransition.finish();feedback.clear();hover=pressed=null;hits.clear();presented=null;
    }
    public void releaseCaptureAndFocus() { focused = null; captured = null; pressed=null; }
    public void releasePointer() { captured = null; pressed=null; }
}
