package myau.render.lab;

import java.io.IOException;
import java.util.List;
import myau.Myau;
import myau.render.ui.UiRenderer;
import myau.render.ui.UiMotion;
import myau.render.ui.UiSounds;
import net.minecraft.client.gui.GuiScreen;
import myau.platform.Keyboard;
import myau.platform.Mouse;

/** Interactive screen for exercising shared renderer components. */
public final class RendererLabScreen extends GuiScreen {
    private final GuiScreen parent;
    private final LabUiState state = new LabUiState();
    private String rendererError;
    private final UiMotion motion = new UiMotion();
    private boolean entering=true,closing;
    private float alpha=1,initialWeight;
    private long presentedAt;

    public RendererLabScreen(GuiScreen parent) { this.parent = parent; }

    @Override public void initGui() {state.teardown();}

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        if (rendererError != null) {
            drawRendererError();
            return;
        }
        UiRenderer renderer = null;
        boolean frameStarted = false;
        boolean surfaceEntered = false;
        try {
            renderer = Myau.renderer();
            renderer.enterSurface(UiRenderer.Surface.SCREEN, this);
            surfaceEntered = true;
            renderer.beginFrame(this.mc.displayWidth, this.mc.displayHeight, this.width, this.height);
            frameStarted = true;
            long now=System.nanoTime();
            UiMotion.Mode policy=Myau.ready()?UiMotion.policy(Myau.settings().reduceMotion.getValue()):UiMotion.Mode.FULL;
            state.mode(policy);motion.setMode(policy);
            if(entering) {motion.reset("screen",0);entering=false;}
            alpha=motion.value("screen",closing?0:1,closing?120:180,false,now);
            renderer.beginComposite(alpha);
            RendererLabScene.render(renderer, state, this.width, this.height, now, mouseX, mouseY);
            renderer.endComposite();presentedAt=now;
        } catch (RuntimeException failure) {
            rendererError = conciseMessage(failure);
        } finally {
            if (frameStarted) {
                try { renderer.endFrame(); }
                catch (RuntimeException failure) { rendererError = conciseMessage(failure); }
            }
            if (surfaceEntered) {
                try { renderer.leaveSurface(); }
                catch (RuntimeException failure) { rendererError = conciseMessage(failure); }
            }
        }
        if (rendererError != null) drawRendererError();
        if(closing && (alpha==0 || rendererError!=null)) {closing=false;mc.displayGuiScreen(parent);}
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (mouseButton != 0 || closing || state.presented()==null) return;
        long now = System.nanoTime();
        LabUiState.Layout layout = state.presented();
        String hit = state.hitTest(mouseX, mouseY, presentedAt);
        if(state.closingContent(now)) return;
        state.beginPress(hit,now);
        if ("panel:composition".equals(hit)) {
            state.beginDrag("composition", mouseX, mouseY, layout.backPanel().x(), layout.backPanel().y());
            return;
        }
        if ("weight-slider".equals(hit)) {
            initialWeight=state.weight();
            state.beginDrag("weight-slider", mouseX, mouseY, layout.effectsPanel().x() + 20,
                    layout.effectsPanel().y() + 194);
            state.setWeightFromPointer(mouseX, layout);
            return;
        }
        if(hit!=null) {
            UiSounds.Cue cue=switch(hit) {
                case "blur-toggle" -> state.blurEnabled()?UiSounds.Cue.OFF:UiSounds.Cue.ON;
                case "shadow-toggle" -> state.shadowsEnabled()?UiSounds.Cue.OFF:UiSounds.Cue.ON;
                case "modal-open","dropdown","modal-dropdown" -> UiSounds.Cue.OPEN;
                case "modal-close" -> UiSounds.Cue.CLOSE;
                case "menu:sn-pro","menu:google-sans-flex","modal-menu:sample-a","modal-menu:sample-b" -> UiSounds.Cue.TAP;
                default -> null;
            };
            if(cue!=null) UiSounds.play(cue);
        }
        state.activate(hit, mouseX, layout, now);
        if (hit == null || "screen".equals(hit)) state.focus(null);
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        LabUiState.Layout layout = state.presented();
        if(closing || layout==null) return;
        if ("composition".equals(state.captured())) {
            state.dragTo(mouseX, mouseY, layout.backPanel(), layout.viewport());
        } else if ("weight-slider".equals(state.captured())) {
            state.setWeightFromPointer(mouseX, layout);
        }
    }

    @Override
    public void cancelInput() {
        super.cancelInput();
        state.teardown();closing=false;motion.clear();
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int stateButton) {
        if("weight-slider".equals(state.captured()) && state.weight()!=initialWeight) UiSounds.play(UiSounds.Cue.TAP);
        state.releasePointer();
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        long now = System.nanoTime();
        if (wheel != 0 && !closing && state.presented()!=null) {
            LabUiState.Layout layout = state.presented();
            state.onScroll(-Integer.signum(wheel) * 42, layout, now);
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if(closing) return;
        if (keyCode == Keyboard.KEY_ESCAPE) {
            long now = System.nanoTime();
            LabUiState.EscapeResult result = state.onEscape(now);
            if (result == LabUiState.EscapeResult.CLOSE_SCREEN) {
                state.releaseCaptureAndFocus();
                UiSounds.play(UiSounds.Cue.CLOSE);
                if(rendererError!=null || motion.mode()==UiMotion.Mode.OFF) mc.displayGuiScreen(parent);
                else {closing=true;motion.value("screen",0,120,false,now);}
            }
            if(result==LabUiState.EscapeResult.CLOSED_MODAL || result==LabUiState.EscapeResult.CLOSED_MENU) UiSounds.play(UiSounds.Cue.CLOSE);
            return;
        }
        if(keyCode==Keyboard.KEY_TAB && !state.closingContent(System.nanoTime())) {state.focusNext();return;}
        if(state.focused()!=null && state.presented()!=null && !state.closingContent(System.nanoTime())) {
            if("weight-slider".equals(state.focused()) && (keyCode==Keyboard.KEY_LEFT||keyCode==Keyboard.KEY_RIGHT)) {
                if(state.adjustWeight(keyCode==Keyboard.KEY_LEFT?-1:1)) UiSounds.play(UiSounds.Cue.TAP);return;
            }
            if((keyCode==Keyboard.KEY_RETURN||keyCode==Keyboard.KEY_SPACE) && !"weight-slider".equals(state.focused())) {
                String id=state.focused();long now=System.nanoTime();state.beginPress(id,now);
                UiSounds.Cue cue=id.equals("blur-toggle")?(state.blurEnabled()?UiSounds.Cue.OFF:UiSounds.Cue.ON):id.equals("shadow-toggle")?(state.shadowsEnabled()?UiSounds.Cue.OFF:UiSounds.Cue.ON):id.equals("modal-close")?UiSounds.Cue.CLOSE:id.contains("menu:")?UiSounds.Cue.TAP:UiSounds.Cue.OPEN;
                state.activate(id,0,state.presented(),now);UiSounds.play(cue);state.releaseKey(now);return;
            }
        }
        super.keyTyped(typedChar, keyCode);
    }

    @Override
    public void onGuiClosed() {
        state.teardown();motion.clear();closing=false;
    }

    public LabUiState state() { return state; }

    private void drawRendererError() {
        drawDefaultBackground();
        String title = "Renderer Lab unavailable";
        String detail = rendererError == null ? "Renderer initialization failed" : rendererError;
        this.fontRendererObj.drawStringWithShadow(title, this.width / 2 - this.fontRendererObj.getStringWidth(title) / 2,
                this.height / 2 - 24, 0xffffffff);
        List<String> lines = this.fontRendererObj.listFormattedStringToWidth(detail, Math.max(1, this.width - 24));
        int y = this.height / 2 - lines.size() * 5;
        for (String line : lines) this.fontRendererObj.drawStringWithShadow(line, 12, y += 10, 0xffc7c5d2);
        String hint = "Press Escape to return";
        this.fontRendererObj.drawStringWithShadow(hint, this.width / 2 - this.fontRendererObj.getStringWidth(hint) / 2,
                y + 18, 0xffa7a6b5);
    }

    private static String conciseMessage(RuntimeException failure) {
        String message = failure.getMessage();
        if (message == null || message.isBlank()) message = failure.getClass().getSimpleName();
        message = message.replace('\n', ' ').replace('\r', ' ');
        return message.length() > 120 ? message.substring(0, 117) + "..." : message;
    }
}
