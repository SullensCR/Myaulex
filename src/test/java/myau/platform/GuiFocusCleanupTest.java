package myau.platform;

import java.lang.reflect.Field;
import myau.render.lab.LabUiState;
import myau.render.lab.RendererLabScreen;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import org.junit.Test;
import static org.junit.Assert.*;

public final class GuiFocusCleanupTest {
    @Test public void focusLossReleasesSelectedWidgetsWithoutDispatchingAClick() throws Exception {
        GuiScreen screen=new GuiScreen() {};
        class Button extends GuiButton {
            boolean released;
            Button(){super(0,0,0,"");}
            @Override public void mouseReleased(int x,int y){released=true;}
        }
        Button button=new Button();field(GuiScreen.class,"selectedButton").set(screen,button);
        field(GuiScreen.class,"eventButton").setInt(screen,0);field(GuiScreen.class,"lastMouseEvent").setLong(screen,123);
        field(GuiScreen.class,"touchValue").setInt(screen,1);
        screen.cancelInput();assertTrue(button.released);
        assertNull(field(GuiScreen.class,"selectedButton").get(screen));
        assertEquals(-1,field(GuiScreen.class,"eventButton").getInt(screen));
        assertEquals(0,field(GuiScreen.class,"touchValue").getInt(screen));
        assertEquals(0,field(GuiScreen.class,"lastMouseEvent").getLong(screen));
    }
    @Test public void containerCancellationDoesNotCommitInventoryDrag() throws Exception {
        class Screen extends GuiContainer {
            boolean released;
            Screen(){super(new Container(){@Override public boolean canInteractWith(EntityPlayer p){return true;}});}
            @Override protected void drawGuiContainerBackgroundLayer(float t,int x,int y){}
            @Override protected void mouseReleased(int x,int y,int b){released=true;}
        }
        Screen screen=new Screen();field(GuiContainer.class,"dragSplitting").setBoolean(screen,true);
        screen.cancelInput();assertFalse(screen.released);
        assertFalse(field(GuiContainer.class,"dragSplitting").getBoolean(screen));
    }
    @Test public void rendererLabReleasesItsPointerCaptureAndFocus() throws Exception {
        RendererLabScreen screen=new RendererLabScreen(null);
        LabUiState state=(LabUiState)field(RendererLabScreen.class,"state").get(screen);
        state.beginDrag("composition",1,2,0,0);state.focus("weight-slider");
        screen.cancelInput();assertNull(state.captured());
    }
    private static Field field(Class<?> type,String name) throws Exception {Field f=type.getDeclaredField(name);f.setAccessible(true);return f;}
}
