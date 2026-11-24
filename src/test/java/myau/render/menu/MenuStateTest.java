package myau.render.menu;

import myau.config.ClientSettings;
import myau.platform.Keyboard;
import myau.render.boot.BootScene;
import org.junit.Test;
import static org.junit.Assert.*;

public class MenuStateTest {
    @Test public void firstRunOnlyOffersLoginAndCannotEscapeOrShortcutPastIt() {
        MenuState state = new MenuState(new ClientSettings());
        var layout = state.layout(352, 480);
        assertEquals(1, layout.controls().size());
        assertEquals(MenuState.Action.LOGIN, layout.controls().getFirst().action());
        assertNull(state.key(layout, Keyboard.KEY_ESCAPE, false));
        assertNull(state.key(layout, Keyboard.KEY_RSHIFT, false));
        assertNull(state.key(layout, Keyboard.KEY_F8, false));
        assertEquals(MenuState.Action.LOGIN, state.key(layout, Keyboard.KEY_RETURN, false));
        assertEquals("Sullens", state.username());
    }

    @Test public void completedWelcomeExposesRealMenuActionsAndLogoutHitArea() {
        ClientSettings settings = new ClientSettings();
        MenuState state = new MenuState(settings);
        settings.setWelcomeCompleted(true);
        var layout = state.layout(352, 480);
        assertEquals(4, layout.controls().size());
        for (var c : layout.controls()) {
            float x = c.bounds().x() + c.bounds().width() / 2, y = c.bounds().y() + c.bounds().height() / 2;
            assertEquals(c.action(), state.click(layout, x, y, 0));
            assertNull(state.click(layout, x, y, 1));
        }
        assertEquals(MenuState.Action.PLAY, state.key(layout, Keyboard.KEY_RETURN, false));
        assertEquals(MenuState.Action.LAB, state.key(layout, Keyboard.KEY_F8, false));
        assertEquals(MenuState.Action.CLICKGUI, state.key(layout, Keyboard.KEY_RSHIFT, false));
        settings.setWelcomeCompleted(false);
        assertEquals(1, state.layout(352, 480).controls().size());
    }

    @Test public void keyboardFocusCyclesAndPointerInputClearsItsHighlight() {
        ClientSettings settings = new ClientSettings(); settings.setWelcomeCompleted(true);
        MenuState state = new MenuState(settings);
        var layout = state.layout(352, 480);
        state.key(layout, Keyboard.KEY_TAB, false);
        assertEquals(MenuState.Action.PLAY, state.focused(layout));
        state.key(layout, Keyboard.KEY_DOWN, false);
        assertEquals(MenuState.Action.SETTINGS, state.key(layout, Keyboard.KEY_RETURN, false));
        state.key(layout, Keyboard.KEY_TAB, true);
        assertEquals(MenuState.Action.PLAY, state.focused(layout));
        state.key(layout, Keyboard.KEY_UP, false);
        assertEquals(MenuState.Action.QUIT, state.focused(layout));
        state.releaseInput();
        assertFalse(state.keyboardFocus());
        state.key(layout, Keyboard.KEY_TAB, false);
        state.click(layout, 0, 0, 0);
        assertFalse(state.keyboardFocus());
    }

    @Test public void bootWelcomeAndMainKeepIdenticalPhysicalBrandGeometry() {
        ClientSettings settings = new ClientSettings();
        MenuState state = new MenuState(settings);
        for (int[] size : new int[][]{{352,480},{1920,1080},{3840,2160},{320,180},{200,600}}) {
            var boot = BootScene.layout(size[0], size[1]);
            for (boolean completed : new boolean[]{false,true}) {
                settings.setWelcomeCompleted(completed);
                var menu = state.layout(size[0],size[1]);
                assertEquals((boot.centerX()-45.5f)*boot.scale(), menu.cat().x()*menu.scale(), .001f);
                assertEquals(boot.catY()*boot.scale(), menu.cat().y()*menu.scale(), .001f);
                assertEquals(91*boot.scale(), menu.cat().width()*menu.scale(), .001f);
                assertEquals(150*boot.scale(), menu.cat().height()*menu.scale(), .001f);
                assertEquals(boot.centerX()*boot.scale(), menu.centerX()*menu.scale(), .001f);
                assertEquals(boot.footerBaseline()*boot.scale(), menu.footerBaseline()*menu.scale(), .001f);
                assertEquals(10*boot.scale(), 10*menu.brandScale()*menu.scale(), .001f);
            }
        }
    }

    @Test public void layoutFitsLandscapePortraitAndSmallPhysicalViewports() {
        ClientSettings settings = new ClientSettings(); settings.setWelcomeCompleted(true);
        MenuState state = new MenuState(settings);
        for (int[] size : new int[][]{{352,480},{1920,1080},{3840,2160},{320,180},{200,600}}) {
            var layout = state.layout(size[0],size[1]);
            assertEquals(size[0], layout.width()*layout.scale(), .001f);
            assertEquals(size[1], layout.height()*layout.scale(), .001f);
            for (var c : layout.controls()) {
                var r = c.bounds();
                assertTrue(r.x() >= 0 && r.y() >= 0);
                assertTrue(r.x()+r.width() <= layout.width() && r.y()+r.height() <= layout.height());
            }
            assertTrue(layout.cat().y() > 0);
        }
        assertThrows(IllegalArgumentException.class, () -> state.layout(0,480));
    }

    @Test public void entryAndNavigationUseDeterministicElapsedMotion() {
        ClientSettings settings = new ClientSettings();
        settings.setWelcomeCompleted(true);
        MenuState state = new MenuState(settings);
        state.enter(0);
        assertEquals(0, state.panelOpacity(0), 0);
        assertEquals(7, state.controlOffset(0), 0);
        var layout = state.layout(352, 480);
        var play = layout.controls().getFirst();
        float centerX = play.bounds().x() + play.bounds().width() / 2;
        float centerY = play.bounds().y() + play.bounds().height() / 2;
        assertEquals(MenuState.Action.PLAY, state.click(layout, centerX, centerY + 7, 0, 0));
        state.releasePress(0);
        assertEquals(.5f, state.panelOpacity(90_000_000L), .001f);
        assertEquals(3.5f, state.controlOffset(90_000_000L), .001f);
        assertEquals(1, state.panelOpacity(180_000_000L), 0);
        assertEquals(0, state.controlOffset(180_000_000L), 0);

        state.beginNavigation(MenuState.Action.PLAY, 180_000_000L);
        assertEquals(.5f, state.panelOpacity(240_000_000L), .001f);
        assertNull(state.update(299_000_000L));
        assertEquals(MenuState.Action.PLAY, state.update(300_000_000L));
        assertNull(state.update(400_000_000L));
    }

    @Test public void accountSwapFadesOutThenInAndFocusCancellationDropsNavigation() {
        ClientSettings settings = new ClientSettings();
        MenuState state = new MenuState(settings);
        state.enter(0);
        settings.setWelcomeCompleted(true);
        state.beginAccountSwap(true, settings.username(), 0);
        assertFalse(state.loggedIn());
        assertEquals(0, state.panelOpacity(80_000_000L), 0);
        state.update(80_000_000L);
        assertTrue(state.loggedIn());
        assertEquals(.5f, state.panelOpacity(130_000_000L), .001f);
        assertEquals(1, state.panelOpacity(180_000_000L), 0);

        state.beginNavigation(MenuState.Action.PLAY, 180_000_000L);
        state.cancelPending();
        assertNull(state.update(500_000_000L));
        assertEquals(1, state.panelOpacity(500_000_000L), 0);
    }

    @Test public void reduceMotionSettlesWithoutAnimationAndFullKeepsTheFade() {
        ClientSettings settings = new ClientSettings();
        MenuState state = new MenuState(settings);
        state.enter(0);
        float fading = state.panelOpacity(50_000_000L);
        assertTrue(fading > 0 && fading < 1);

        settings.reduceMotion.setValue(true);
        assertEquals(0, state.controlOffset(50_000_000L), 0);
        assertEquals(1, state.panelOpacity(50_000_000L), 0);
    }
    @Test public void measuredAccountBoundsKeepEqualPaddingAndFollowPresentedHitGeometry() {
        ClientSettings settings=new ClientSettings();settings.setWelcomeCompleted(true);
        MenuState state=new MenuState(settings);
        for(float textWidth:new float[]{84,126,190}) {
            var layout=state.accountLayout(state.layout(704,960),textWidth);
            var rect=layout.controls().stream().filter(c->c.action()==MenuState.Action.LOGOUT).findFirst().orElseThrow().bounds();
            assertEquals(textWidth+16,rect.width(),.001f);
            assertEquals(layout.centerX(),rect.x()+rect.width()/2,.001f);
            assertEquals(20,rect.height(),0);
            assertEquals(MenuState.Action.LOGOUT,state.hit(layout,rect.x()+3,rect.y()+10,0).action());
            assertNull(state.hit(layout,rect.x()-1,rect.y()+10,0));
        }
        assertThrows(IllegalArgumentException.class,()->state.accountLayout(state.layout(704,960),Float.NaN));
    }

}
