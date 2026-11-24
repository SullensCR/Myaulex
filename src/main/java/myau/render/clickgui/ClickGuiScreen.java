package myau.render.clickgui;

import java.io.IOException;
import myau.Myau;
import myau.platform.Keyboard;
import myau.platform.Mouse;
import myau.render.ui.UiRenderer;
import myau.render.ui.UiMotion;
import myau.render.ui.UiSounds;
import net.minecraft.client.gui.GuiScreen;
import org.apache.logging.log4j.LogManager;

/** The first finished client menu, using the same renderer as boot and Renderer Lab. */
public final class ClickGuiScreen extends GuiScreen {
    private final GuiScreen parent;
    private final ClickGuiState state;
    private ClickGuiScene scene;
    private String rendererError;
    private ClickGuiState.Layout presented;
    private float presentedFit=1;

    public ClickGuiScreen(GuiScreen parent) {
        this.parent = parent;
        state = new ClickGuiState(Myau.modules(), Myau.properties(), Myau.settings().properties(), ClickGuiMemory.shared());
        state.feedback(UiSounds::play);
    }

    @Override public void initGui() { state.cancelCapture();presented=null; }

    @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        if (rendererError != null) { drawFailure(); return; }
        UiRenderer renderer = Myau.renderer();
        boolean frame = false;
        renderer.enterSurface(UiRenderer.Surface.SCREEN, this);
        try {
            if (scene == null) scene = new ClickGuiScene();
            float fit = ClickGuiState.fit(width, height);
            renderer.beginFrame(mc.displayWidth, mc.displayHeight, width / fit, height / fit);
            frame = true;
            long now=System.nanoTime();
            state.frame(now, UiMotion.policy(Myau.settings().reduceMotion.getValue()));
            ClickGuiState.Layout layout=scene.layout(renderer,state,width/fit,height/fit);
            renderer.beginComposite(state.opacity());
            scene.render(renderer,state,layout,mouseX/fit,mouseY/fit,now);
            renderer.endComposite();presented=layout;presentedFit=fit;
        } catch (RuntimeException | LinkageError failure) {
            failed(failure);
        } finally {
            try { if (frame) renderer.endFrame(); }
            catch (RuntimeException failure) { failed(failure); }
            finally { renderer.leaveSurface(); }
        }
        if (rendererError != null) drawFailure();
        if(state.closeReady()) {state.teardown();mc.displayGuiScreen(parent);}
    }

    @Override protected void mouseClicked(int x, int y, int button) {
        if(rendererError!=null||presented==null) return;
        state.click(presented,x/presentedFit,y/presentedFit,button);
    }

    @Override protected void mouseClickMove(int x, int y, int button, long elapsed) {
        if(presented!=null) state.drag(presented,x/presentedFit,y/presentedFit);
    }

    @Override protected void mouseReleased(int x, int y, int button) { state.releasePointer(); }

    @Override public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        if (rendererError != null) return;
        int wheel = Mouse.getEventDWheel();
        if(wheel==0||presented==null) return;
        float fit=presentedFit;
        float x = Mouse.getEventX() * (float) width / mc.displayWidth / fit;
        float y = (height - Mouse.getEventY() * (float) height / mc.displayHeight - 1) / fit;
        state.wheel(presented,x,y,-Integer.signum(wheel));
    }

    @Override protected void keyTyped(char character, int code) {
        if (rendererError != null) {
            if (code == Keyboard.KEY_ESCAPE) mc.displayGuiScreen(parent);
            return;
        }
        if (state.searching() && isCtrlKeyDown()) {
            if (code == Keyboard.KEY_V) state.pasteSearch(getClipboardString());
            return;
        }
        if(state.key(character,code)) {
            UiSounds.play(UiSounds.Cue.CLOSE);state.requestClose();
            if(state.closeReady()) {state.teardown();mc.displayGuiScreen(parent);}
        }
    }

    /** Native focus loss is not a dismissal: keep the screen, page and popups, drop stranded input. */
    @Override public void cancelInput() { super.cancelInput(); state.cancelCapture(); }
    @Override public void onGuiClosed() { state.teardown();presented=null;if(scene!=null) scene.clear(); }
    @Override public boolean doesGuiPauseGame() { return false; }
    /** While the search field is open, letters are query text instead of movement keys. */
    @Override public boolean myauCapturesTextInput() { return state.searching(); }

    private void failed(Throwable failure) {
        if (rendererError == null) LogManager.getLogger("Myaulex-ClickGUI").error("ClickGUI renderer failed", failure);
        String message = failure.getMessage();
        rendererError = message == null ? failure.getClass().getSimpleName() : message.replace('\n', ' ').replace('\r', ' ');
        if (rendererError.length() > 160) rendererError = rendererError.substring(0, 157) + "…";
        state.teardown();presented=null;if(scene!=null) scene.clear();
    }

    private void drawFailure() {
        drawDefaultBackground();
        drawCenteredString(fontRendererObj, "ClickGUI unavailable", width / 2, height / 2 - 30, 0xffffffff);
        int y = height / 2 - 10;
        for (String line : fontRendererObj.listFormattedStringToWidth(rendererError, Math.max(1, width - 32))) {
            drawCenteredString(fontRendererObj, line, width / 2, y, 0xffc7c5d2); y += 12;
        }
        drawCenteredString(fontRendererObj, "Press Escape to return", width / 2, y + 12, 0xffa7a6b5);
    }
}
