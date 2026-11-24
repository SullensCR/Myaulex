package myau.render.clickgui;

import java.util.*;
import myau.module.Module;
import myau.module.ModuleManager;
import myau.property.*;
import myau.property.properties.*;
import myau.platform.Keyboard;
import myau.render.ui.*;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

public class ClickGuiMotionTest {
    static final class Aura extends Module {Aura(){super("Aura",false);}}
    static final class Sprint extends Module {Sprint(){super("Sprint",false);}}
    Module module;ModuleManager modules;ClickGuiState state;
    BooleanProperty rmb=new BooleanProperty("auto-block-require-press",false);
    IntProperty aps=new IntProperty("auto-block-target-cps",5,1,10);
    ModeProperty mode=new ModeProperty("auto-block",0,new String[]{"NONE","SPOOF","A","B","C","D","E","F","G","H","I","J"});
    List<UiSounds.Cue> cues=new ArrayList<>();
    @Before public void setup() {
        PropertyManager properties=new PropertyManager();modules=new ModuleManager(properties);module=new Aura();
        modules.register(module);modules.register(new Sprint());properties.register(module,List.of(rmb,aps,mode));
        state=new ClickGuiState(modules,properties,new myau.config.ClientSettings().properties());state.feedback(cues::add);
    }
    ClickGuiState.Layout layout(){return state.layout(700,800,t->t.length()*8d);}
    ClickGuiState.Layout frame(long millis){state.frame(millis*1_000_000,UiMotion.Mode.FULL);var l=layout();if(state.options()!=null) state.options().present(l.width(),l.height(),state.optionsAlpha());return l;}
    ClickGuiState.Control find(ClickGuiState.Kind kind){return layout().controls().stream().filter(c->c.kind()==kind).findFirst().orElseThrow();}
    void click(ClickGuiState.Control c){state.click(layout(),c.bounds().x()+c.bounds().width()/2,c.bounds().y()+c.bounds().height()/2,0);}
    void open(){click(find(ClickGuiState.Kind.EXPAND));click(find(ClickGuiState.Kind.SECTION));}
    @Test public void expansionReversesFromVisibleHeightAndClippedContentCannotActivate() {
        frame(0);frame(180);click(find(ClickGuiState.Kind.EXPAND));
        float start=layout().cards().getFirst().bounds().height();assertEquals(40,start,.01f);
        var half=frame(290);float middle=half.cards().getFirst().bounds().height();assertTrue(middle>40);
        frame(400);
        var section=find(ClickGuiState.Kind.SECTION);click(section);
        var reveal=frame(460);var property=reveal.controls().stream().filter(c->c.property()==rmb).findFirst().orElseThrow();
        assertFalse(property.clip().contains(property.bounds().x()+10,property.bounds().y()+30));
        state.click(reveal,property.bounds().x()+10,property.bounds().y()+30,0);assertFalse(rmb.getValue());
        click(find(ClickGuiState.Kind.EXPAND));float reversal=layout().cards().getFirst().bounds().height();
        assertEquals(reversal,layout().cards().getFirst().bounds().height(),0);
        var closing=frame(515);assertTrue(closing.cards().getFirst().bounds().height()<reversal);
        assertTrue(closing.controls().stream().filter(c->c.property()!=null).noneMatch(ClickGuiState.Control::enabled));
        assertEquals(40,frame(680).cards().getFirst().bounds().height(),.001f);
    }
    @Test public void directDraggingChangesSettingsImmediatelyAndEmitsOnlyOneReleaseCue() {
        open();cues.clear();var c=find(ClickGuiState.Kind.SLIDER);var l=layout();
        state.click(l,c.bounds().x()+10,c.bounds().y()+10,0);assertEquals(Integer.valueOf(1),aps.getValue());
        state.drag(l,10000,0);assertEquals(Integer.valueOf(10),aps.getValue());assertTrue(cues.isEmpty());
        state.releasePointer();state.releasePointer();assertEquals(List.of(UiSounds.Cue.TAP),cues);
        cues.clear();module.setLocked(true);click(find(ClickGuiState.Kind.MODULE));assertTrue(cues.isEmpty());
    }
    @Test public void dropdownExitOwnsInputAndOffModeFinishesIt() {
        open();frame(0);frame(180);
        var c=layout().controls().stream().filter(v->v.property()==mode).findFirst().orElseThrow();click(c);frame(360);
        assertFalse(state.key('\0',Keyboard.KEY_ESCAPE));assertSame(mode,state.dropdown());
        click(find(ClickGuiState.Kind.MODULE));assertFalse(module.isEnabled());
        assertFalse(state.key('\0',Keyboard.KEY_ESCAPE));
        state.frame(370_000_000,UiMotion.Mode.OFF);assertNull(state.dropdown());
        assertTrue(state.key('\0',Keyboard.KEY_ESCAPE));
    }
    @Test public void categorySwapAndBindWidthUsePresentedIntermediateGeometry() {
        click(find(ClickGuiState.Kind.EXPAND));layout();frame(0);frame(180);
        var bind=find(ClickGuiState.Kind.BIND);click(bind);layout();
        var middle=frame(255);var animated=middle.controls().stream().filter(c->c.kind()==ClickGuiState.Kind.BIND).findFirst().orElseThrow();
        assertTrue(animated.bounds().width()>64 && animated.bounds().width()<112);
        var more=middle.controls().stream().filter(c->c.kind()==ClickGuiState.Kind.MORE).findFirst().orElseThrow();
        assertEquals(animated.bounds().x()-8-more.bounds().width(),more.bounds().x(),.001f);
        assertFalse(state.key('\0',Keyboard.KEY_ESCAPE));assertEquals(0,module.getKey());
        var category=layout().controls().stream().filter(c->c.kind()==ClickGuiState.Kind.CATEGORY&&c.index()==ClickGuiState.CLIENT_CATEGORY).findFirst().orElseThrow();click(category);
        assertEquals("Aura",frame(295).cards().getFirst().entry().title());
        var client=frame(335);assertTrue(client.controls().stream().anyMatch(c->c.kind()==ClickGuiState.Kind.CLIENT));
        assertEquals(0,state.categoryAlpha(),0);frame(385);assertEquals(.5f,state.categoryAlpha(),.001f);
        var settled=frame(500);assertTrue(settled.cards().isEmpty());
        assertTrue(settled.controls().stream().noneMatch(c->c.kind()==ClickGuiState.Kind.SECTION));
    }
    @Test public void nestedPickerAndApplyAreSingleShotAndTeardownDiscardsDraft() {
        click(find(ClickGuiState.Kind.EXPAND));frame(0);frame(180);click(find(ClickGuiState.Kind.MORE));frame(360);
        var options=state.options();optionClick(options,ModuleOptionsState.Kind.EDIT);frame(540);
        optionClick(options,ModuleOptionsState.Kind.CHOICE);options.key('\0',Keyboard.KEY_ESCAPE);
        assertTrue(options.pickerVisible());assertTrue(modules.linkedModules(module).isEmpty());
        assertFalse(options.key('\0',Keyboard.KEY_ESCAPE));frame(660);
        optionClick(options,ModuleOptionsState.Kind.APPLY);assertEquals(1,modules.linkedModules(module).size());
        int emitted=cues.size();assertFalse(options.click(700,800,600,600,0));assertEquals(emitted,cues.size());
        state.teardown();assertNull(state.options());assertFalse(state.closeReady());
    }
    @Test public void keyboardActivationUsesSameGestureAndLinkedTogglesEmitOneCue() {
        layout();state.key('\0',Keyboard.KEY_TAB);
        state.key('\0',Keyboard.KEY_RETURN);assertTrue(module.isEnabled());assertEquals(List.of(UiSounds.Cue.ON),cues);
        module.setEnabled(false);cues.clear();
        modules.setLinkedModules(module,List.of(modules.getModule("Sprint")));
        click(find(ClickGuiState.Kind.MODULE));
        assertTrue(module.isEnabled());assertTrue(modules.getModule("Sprint").isEnabled());assertEquals(List.of(UiSounds.Cue.ON),cues);
    }
    @Test public void stalePresentedSettingsAreBlockedImmediatelyAfterCollapse() {
        open();var shown=layout();var setting=shown.controls().stream().filter(c->c.property()==rmb).findFirst().orElseThrow();
        click(find(ClickGuiState.Kind.SECTION));
        state.click(shown,setting.bounds().x()+10,setting.bounds().y()+10,0);assertFalse(rmb.getValue());
    }
    @Test public void newPickerBlocksStaleParentApplyBeforeItsFirstPresentation() {
        ModuleOptionsState options=new ModuleOptionsState(modules,module);options.frame(0,UiMotion.Mode.FULL);options.present(700,800,1);
        var parent=options.presented(false);var edit=parent.controls().stream().filter(c->c.kind()==ModuleOptionsState.Kind.EDIT).findFirst().orElseThrow();
        var apply=parent.controls().stream().filter(c->c.kind()==ModuleOptionsState.Kind.APPLY).findFirst().orElseThrow();
        options.click(700,800,edit.bounds().x()+5,edit.bounds().y()+5,0);
        assertTrue(options.editing());assertFalse(options.click(700,800,apply.bounds().x()+5,apply.bounds().y()+5,0));
        assertTrue(options.editing());assertTrue(modules.linkedModules(module).isEmpty());
    }
    @Test public void lockedLinkedPeerShowsFeedbackWithoutASuccessCueEvenWithMotionOff() {
        modules.setLinkedModules(module,List.of(modules.getModule("Sprint")));modules.getModule("Sprint").setLocked(true);
        var entry=layout().cards().getFirst().entry();click(find(ClickGuiState.Kind.MODULE));
        assertFalse(module.isEnabled());assertTrue(cues.isEmpty());assertEquals(1,state.lockFlash(entry),0);
        state.frame(300_000_000,UiMotion.Mode.OFF);assertEquals(0,state.lockFlash(entry),0);
    }
    @Test public void dropdownWheelAndHitsShareTheAnimatedRowOffset() {
        open();frame(0);frame(180);
        var control=layout().controls().stream().filter(c->c.property()==mode).findFirst().orElseThrow();click(control);frame(360);
        var menu=state.dropdownBounds(layout());state.wheel(layout(),menu.x()+10,menu.y()+10,3);
        assertEquals(0,state.dropdownPosition(),0);frame(420);assertEquals(1.5f,state.dropdownPosition(),.001f);
        state.click(layout(),menu.x()+20,menu.y()+4+16,0);assertEquals(Integer.valueOf(2),mode.getValue());
    }
    @Test public void focusLossKeepsThePresentedScreenAndItsMotionTracks() {
        frame(0);frame(180);
        click(find(ClickGuiState.Kind.EXPAND));
        frame(700);
        float expanded=layout().cards().getFirst().bounds().height();
        assertTrue(expanded>40);
        assertEquals(1,state.opacity(),0);
        click(find(ClickGuiState.Kind.MORE));
        frame(900);
        var options=state.options();
        assertNotNull(options);
        state.cancelCapture();
        var after=frame(910);
        assertEquals(1,state.opacity(),0);
        assertEquals(0,state.offset(),0);
        assertEquals(1,state.categoryAlpha(),0);
        assertSame(options,state.options());
        assertTrue(state.expanded(after.cards().getFirst().entry()));
        assertEquals(expanded,after.cards().getFirst().bounds().height(),.01f);
    }
    private void optionClick(ModuleOptionsState options,ModuleOptionsState.Kind kind) {
        var c=options.layout(700,800).controls().stream().filter(v->v.kind()==kind).findFirst().orElseThrow();
        if(options.click(700,800,c.bounds().x()+5,c.bounds().y()+12,0)) state.key('\0',Keyboard.KEY_ESCAPE);
    }
}
