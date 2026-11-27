package myau.render.clickgui;

import java.util.List;
import java.util.Set;
import myau.module.Module;
import myau.module.ModuleManager;
import myau.platform.Keyboard;
import myau.property.PropertyManager;
import myau.property.properties.BooleanProperty;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

public class ModuleOptionsStateTest {
    private static final class Aura extends Module { Aura() { super("Aura", false); } }
    private static final class Sprint extends Module { Sprint() { super("Sprint", false); } }
    private static final class Scaffold extends Module { Scaffold() { super("Scaffold", false); } }
    private static final class MovementModule extends Module {
        final BooleanProperty movementCorrection = new BooleanProperty("movement-correction", true);
        MovementModule() { super("Movement", false); }
    }
    private ModuleManager modules;
    private Module aura, sprint, scaffold;
    private ModuleOptionsState state;

    @Before public void setup() {
        modules = new ModuleManager(new PropertyManager());
        aura = new Aura(); sprint = new Sprint(); scaffold = new Scaffold();
        modules.register(aura); modules.register(sprint); modules.register(scaffold);
        state = new ModuleOptionsState(modules, aura);
    }

    private boolean click(ModuleOptionsState.Kind kind) {
        state.present(700,800,1);
        var c = state.layout(700, 800).controls().stream().filter(control -> control.kind() == kind).findFirst().orElseThrow();
        return state.click(700, 800, c.bounds().x()+c.bounds().width()/2,c.bounds().y()+c.bounds().height()/2, 0);
    }

    @Test public void measuredFooterUsesTheSameSmallBoundsForInput() {
        state.measureButtons(text -> text.equals("Cancel") ? 62 : 48);
        state.present(700,800,1);
        var layout=state.layout(700,800);
        var cancel=layout.controls().stream().filter(c->c.kind()==ModuleOptionsState.Kind.CANCEL).findFirst().orElseThrow().bounds();
        var apply=layout.controls().stream().filter(c->c.kind()==ModuleOptionsState.Kind.APPLY).findFirst().orElseThrow().bounds();
        float height=20*700f/854;
        assertEquals(62+height,cancel.width(),.001f);
        assertEquals(48+height,apply.width(),.001f);
        assertFalse(cancel.contains(layout.panel().x()+20,cancel.y()+cancel.height()/2));
        assertFalse(state.click(700,800,layout.panel().x()+20,cancel.y()+cancel.height()/2,0));
        assertTrue(state.click(700,800,apply.x()+apply.width()/2,apply.y()+apply.height()/2,0));
    }

    @Test public void standaloneButtonsUseMeasuredWidthsAndTheirVisiblePositionsForInput() {
        state.measureButtons(text->text.equals("Edit")?25:text.startsWith("Client overrides")?170:50);
        state.present(700,800,1);
        var layout=state.presented(false);
        var overrides=layout.controls().stream().filter(c->c.kind()==ModuleOptionsState.Kind.OVERRIDES).findFirst().orElseThrow().bounds();
        var edit=layout.controls().stream().filter(c->c.kind()==ModuleOptionsState.Kind.EDIT).findFirst().orElseThrow().bounds();
        float height=20*700f/854;
        assertEquals(170+height,overrides.width(),.001f);assertEquals(25+height,edit.width(),.001f);
        assertEquals(height,overrides.height(),.001f);assertEquals(height,edit.height(),.001f);
        assertEquals(layout.panel().x()+layout.panel().width()/2,overrides.x()+overrides.width()/2,.001f);
        assertFalse(state.click(700,800,layout.panel().x()+21,layout.panel().y()+85,0));
        assertFalse(state.editing());
        assertFalse(state.click(700,800,overrides.x()+overrides.width()/2,overrides.y()+4,0));
        assertTrue(state.policies());
    }

    @Test public void nestedButtonsKeepTheirHoverTracksSeparateFromTheParent() {
        click(ModuleOptionsState.Kind.OVERRIDES);choosePolicy("Allow modules");
        state.frame(0,myau.render.ui.UiMotion.Mode.FULL);state.present(700,800,1);
        var parent=state.presented(false).controls().stream().filter(c->c.kind()==ModuleOptionsState.Kind.CANCEL).findFirst().orElseThrow();
        var nested=state.presented(true).controls().stream().filter(c->c.kind()==ModuleOptionsState.Kind.CANCEL).findFirst().orElseThrow();
        state.pointer(-1,-1);assertEquals(0,state.buttonHover(parent),0);assertEquals(0,state.buttonHover(nested),0);
        pointerAt(nested.bounds());
        assertEquals(0,state.buttonHover(nested),0);
        state.frame(50_000_000,myau.render.ui.UiMotion.Mode.FULL);state.present(700,800,1);
        parent=state.presented(false).controls().stream().filter(c->c.kind()==ModuleOptionsState.Kind.CANCEL).findFirst().orElseThrow();
        nested=state.presented(true).controls().stream().filter(c->c.kind()==ModuleOptionsState.Kind.CANCEL).findFirst().orElseThrow();
        pointerAt(nested.bounds());
        assertEquals(0,state.buttonHover(parent),0);
        assertEquals(.5f,state.buttonHover(nested),.001f);
    }

    private void pointerAt(myau.render.ui.UiRect bounds) {
        float scale=state.presentationScale();
        state.pointer(350+(bounds.x()+bounds.width()/2-350)*scale,
                400+(bounds.y()+bounds.height()/2-400)*scale);
    }

    @Test public void scaledModalKeepsItsCentreAndVisibleButtonHitArea() {
        state.frame(0,myau.render.ui.UiMotion.Mode.FULL);state.present(700,800,.975f);
        var panel=state.presented(false).panel();
        assertEquals(350,panel.x()+panel.width()/2,.001f);
        assertEquals(400,panel.y()+panel.height()/2,.001f);
        var button=state.presented(false).controls().stream().filter(c->c.kind()==ModuleOptionsState.Kind.OVERRIDES).findFirst().orElseThrow().bounds();
        float scale=state.presentationScale();
        float x=350+(button.x()+1-350)*scale,y=400+(button.y()+1-400)*scale;
        state.click(700,800,x,y,0);
        assertTrue(state.policies());
    }

    @Test public void buttonsMatchServerListPhysicalSizeAcrossGuiScales() {
        var servers=new myau.render.serverlist.ServerListState();
        for(int[] size:new int[][]{{854,480},{1000,900},{1920,1080},{3840,2160}})for(int gui:new int[]{1,2,3,4}) {
            float guiWidth=(float)Math.ceil(size[0]/(double)gui),guiHeight=(float)Math.ceil(size[1]/(double)gui);
            float fit=ClickGuiState.fit(guiWidth,guiHeight),w=guiWidth/fit,h=guiHeight/fit,pixels=size[1]/h;
            float reference=servers.layout(size[0],size[1]).scale();
            state.measureButtons(text->text.length()*5.5f*reference/pixels);
            var layout=state.layout(w,h);
            var buttons=layout.controls().stream().filter(c->c.kind()==ModuleOptionsState.Kind.CANCEL
                    ||c.kind()==ModuleOptionsState.Kind.APPLY||c.kind()==ModuleOptionsState.Kind.OVERRIDES
                    ||c.kind()==ModuleOptionsState.Kind.EDIT).toList();
            for(int i=0;i<buttons.size();i++) {
                var r=buttons.get(i).bounds();
                assertEquals(20*reference,r.height()*pixels,.1f);
                assertTrue(r.x()>=layout.panel().x() && r.x()+r.width()<=layout.panel().x()+layout.panel().width()+.01f);
                for(int j=0;j<i;j++)assertTrue(r.intersect(buttons.get(j).bounds()).empty());
            }
            var cancel=buttons.stream().filter(c->c.kind()==ModuleOptionsState.Kind.CANCEL).findFirst().orElseThrow().bounds();
            assertEquals(("Cancel".length()*5.5f+20)*reference,cancel.width()*pixels,.1f);
        }
    }

    @Test public void lockIsAppliedOnlyWithApplyAndStillAllowsUnlocking() {
        click(ModuleOptionsState.Kind.LOCK);
        assertTrue(state.locked());
        assertFalse(aura.isLocked());
        assertTrue(click(ModuleOptionsState.Kind.APPLY));
        assertTrue(aura.isLocked());
        assertFalse(aura.toggle());
        state = new ModuleOptionsState(modules, aura);
        click(ModuleOptionsState.Kind.LOCK);
        click(ModuleOptionsState.Kind.APPLY);
        assertFalse(aura.isLocked());
        assertTrue(aura.toggle());
    }

    @Test public void movementCorrectionIsAnOptionsDraftAndAppliesOnlyWithApply() {
        var module=new MovementModule();modules.register(module);
        state=new ModuleOptionsState(modules,module,module.movementCorrection);
        assertTrue(state.layout(700,800).controls().stream()
                .anyMatch(control->control.kind()==ModuleOptionsState.Kind.MOVEMENT_CORRECTION));

        click(ModuleOptionsState.Kind.MOVEMENT_CORRECTION);
        assertFalse(state.movementCorrection());
        assertTrue(module.movementCorrection.getValue());
        click(ModuleOptionsState.Kind.CANCEL);
        assertTrue(module.movementCorrection.getValue());

        state=new ModuleOptionsState(modules,module,module.movementCorrection);
        click(ModuleOptionsState.Kind.MOVEMENT_CORRECTION);
        click(ModuleOptionsState.Kind.APPLY);
        assertFalse(module.movementCorrection.getValue());
    }

    @Test public void linkPickerSearchesAndStagesSymmetricLinksWithoutToggling() {
        click(ModuleOptionsState.Kind.EDIT);
        assertTrue(state.editing());
        click(ModuleOptionsState.Kind.SEARCH);
        state.pasteSearch("Sprint\n");
        var choices = state.layout(700, 800).controls().stream().filter(c -> c.kind() == ModuleOptionsState.Kind.CHOICE).toList();
        assertEquals(1, choices.size());
        assertSame(sprint, choices.getFirst().module());
        click(ModuleOptionsState.Kind.CHOICE);
        assertTrue(state.selected(sprint));
        assertTrue(modules.linkedModules(aura).isEmpty());
        state.key('\0',Keyboard.KEY_ESCAPE);
        assertEquals(Set.of(sprint), state.links());
        assertTrue(modules.linkedModules(aura).isEmpty());
        click(ModuleOptionsState.Kind.APPLY);
        assertEquals(Set.of(sprint), modules.linkedModules(aura));
        assertEquals(Set.of(aura), modules.linkedModules(sprint));
        assertFalse(aura.isEnabled() || sprint.isEnabled());
        aura.toggle();
        assertTrue(aura.isEnabled() && sprint.isEnabled());
        assertFalse(scaffold.isEnabled());
    }

    @Test public void escapeStagesPickerChangesAndCancellingTheParentRetainsSavedLinks() {
        modules.setLinkedModules(aura, List.of(sprint));
        state = new ModuleOptionsState(modules, aura);
        click(ModuleOptionsState.Kind.EDIT);
        click(ModuleOptionsState.Kind.CHOICE);
        assertFalse(state.key('\0', Keyboard.KEY_ESCAPE));
        assertFalse(state.editing());
        assertEquals(Set.of(sprint, scaffold), state.links());
        click(ModuleOptionsState.Kind.LINKING);
        assertTrue(state.links().isEmpty());
        assertTrue(state.key('\0', Keyboard.KEY_ESCAPE));
        assertEquals(Set.of(sprint), modules.linkedModules(aura));
    }

    @Test public void outsideClicksOnlyCloseTheTopPopupAndConsumeTheirAction() {
        click(ModuleOptionsState.Kind.EDIT);
        state.present(700,800,1);
        assertFalse(state.click(700, 800, 1, 1, 0));
        assertFalse(state.editing());
        state.present(700,800,1);
        assertTrue(state.click(700, 800, 1, 1, 0));
        assertFalse(aura.isEnabled());
        assertFalse(aura.isLocked());
    }

    @Test public void overrideEditorStagesSaveAndOnlyApplyCommits() {
        var client=new myau.config.ClientSettings();
        var setting=myau.config.ClientSettings.ALLOW_MODULES_ON_OVERLAYS;
        state=new ModuleOptionsState(modules,aura,client);
        click(ModuleOptionsState.Kind.OVERRIDES);choosePolicy("Allow modules");
        assertTrue(state.policies());
        assertFalse(state.overridden(setting));
        client.allowModulesOnOverlays.setValue(true);
        assertEquals(true,state.policyEffectiveValue(setting));
        click(ModuleOptionsState.Kind.INHERIT);
        click(ModuleOptionsState.Kind.VALUE);
        assertEquals(false,state.policyEffectiveValue(setting));
        click(ModuleOptionsState.Kind.SAVE);
        assertFalse(aura.sharedOverrides().has(setting));
        assertEquals(1,state.overrideCount());
        click(ModuleOptionsState.Kind.APPLY);
        assertTrue(aura.sharedOverrides().has(setting));
        assertFalse(setting.effective(client,aura));
        assertTrue(client.allowModulesOnOverlays.getValue());
        assertFalse(aura.isEnabled());
    }

    @Test public void nestedAndParentCancellationDiscardOnlyTheirOwnDrafts() {
        var setting=myau.config.ClientSettings.ALLOW_MODULES_ON_OVERLAYS;
        click(ModuleOptionsState.Kind.LOCK);
        click(ModuleOptionsState.Kind.OVERRIDES);choosePolicy("Allow modules");
        click(ModuleOptionsState.Kind.INHERIT);
        click(ModuleOptionsState.Kind.VALUE);
        click(ModuleOptionsState.Kind.SAVE);
        click(ModuleOptionsState.Kind.OVERRIDES);choosePolicy("Allow modules");
        click(ModuleOptionsState.Kind.INHERIT);
        assertFalse(state.key('\0',Keyboard.KEY_ESCAPE));
        assertEquals(1,state.overrideCount());
        assertTrue(state.locked());
        assertTrue(state.key('\0',Keyboard.KEY_ESCAPE));
        assertFalse(aura.sharedOverrides().has(setting));
        assertFalse(aura.isLocked());
    }

    @Test public void parentChangesDisableStaleValueControlsWithoutClearingChildren() {
        var parent=myau.config.ClientSettings.ALLOW_MODULES_ON_OVERLAYS;
        var child=myau.config.SharedSetting.bool("child","Child",c->true,List.of(parent));
        class Consumer extends Module {
            Consumer() {super("Consumer",false);useClientSettings(child);}
        }
        var module=new Consumer();modules.register(module);
        var values=module.sharedOverrides();values.set(child,true);module.setSharedOverrides(values);
        var client=new myau.config.ClientSettings();client.allowModulesOnOverlays.setValue(true);
        state=new ModuleOptionsState(modules,module,client);
        click(ModuleOptionsState.Kind.OVERRIDES);choosePolicy("Child");
        var layout=state.layout(700,800);
        var control=layout.controls().stream().filter(c->c.kind()==ModuleOptionsState.Kind.VALUE&&c.setting()==child).findFirst().orElseThrow();
        assertTrue(state.enabled(control));
        client.allowModulesOnOverlays.setValue(false);
        assertFalse(state.enabled(control));
        state.click(700,800,control.bounds().x()+10,control.bounds().y()+12,0);
        assertEquals(true,state.policySavedValue(child));
        assertEquals(false,state.policyEffectiveValue(child));
        client.allowModulesOnOverlays.setValue(true);
        assertEquals(true,state.policyEffectiveValue(child));
    }

    @Test public void sharedSettingAvailabilityHasAReversibleVisualTransition() {
        var parent=myau.config.ClientSettings.ALLOW_MODULES_ON_OVERLAYS;
        var child=myau.config.SharedSetting.bool("child-availability","Child",c->true,List.of(parent));
        class Consumer extends Module {
            Consumer() {super("Consumer",false);useClientSettings(child);}
        }
        var module=new Consumer();modules.register(module);
        var values=module.sharedOverrides();values.set(child,true);module.setSharedOverrides(values);
        var client=new myau.config.ClientSettings();client.allowModulesOnOverlays.setValue(true);
        state=new ModuleOptionsState(modules,module,client);
        click(ModuleOptionsState.Kind.OVERRIDES);choosePolicy("Child");
        state.frame(1_000_000_000L,myau.render.ui.UiMotion.Mode.FULL);
        assertEquals(1,state.policyAvailability(child),.001f);

        client.allowModulesOnOverlays.setValue(false);
        state.frame(1_000_000_000L,myau.render.ui.UiMotion.Mode.FULL);
        assertEquals(1,state.policyAvailability(child),.001f);
        state.frame(1_090_000_000L,myau.render.ui.UiMotion.Mode.FULL);
        float disabling=state.policyAvailability(child);
        assertTrue(disabling>0&&disabling<1);
        var control=state.layout(700,800).controls().stream()
                .filter(c->c.kind()==ModuleOptionsState.Kind.VALUE&&c.setting()==child).findFirst().orElseThrow();
        assertFalse("The shared value becomes non-interactive immediately",state.enabled(control));

        state.frame(1_180_000_000L,myau.render.ui.UiMotion.Mode.FULL);
        assertEquals(0,state.policyAvailability(child),.001f);
        client.allowModulesOnOverlays.setValue(true);
        state.policyAvailability(child);
        state.frame(1_270_000_000L,myau.render.ui.UiMotion.Mode.FULL);
        float enabling=state.policyAvailability(child);
        assertTrue(enabling>0&&enabling<1);
        assertEquals(true,state.policySavedValue(child));
    }

    private myau.config.SharedSetting<Integer> number(List<myau.config.SharedSetting<Boolean>> parents) {
        return new myau.config.SharedSetting<>("number","Number",c->3,json->{
            if(!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException("Expected 0-10");
            int value=json.getAsBigDecimal().intValueExact();
            if(value<0 || value>10) throw new IllegalArgumentException("Expected 0-10");
            return value;
        },com.google.gson.JsonPrimitive::new,0,parents);
    }

    private void searchPolicy(String query) {
        state.present(700,800,1);click(ModuleOptionsState.Kind.SEARCH);state.pasteSearch(query);
        state.key('\0',Keyboard.KEY_RETURN);state.present(700,800,1);
    }

    private void choosePolicy(String query) {state.pasteSearch(query);state.key('\0',Keyboard.KEY_RETURN);state.present(700,800,1);}

    @Test public void scalarValuesStageExplicitZeroAndEmptyTextUntilApply() {
        var number=number(List.of());
        var text=new myau.config.SharedSetting<>("text","Text",c->"inherited",json->{
            if(!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()) throw new IllegalArgumentException();
            return json.getAsString();
        },com.google.gson.JsonPrimitive::new,"",List.of());
        class Consumer extends Module {
            Consumer() {super("Consumer",false);useClientSettings(number,text);}
        }
        var module=new Consumer();modules.register(module);state=new ModuleOptionsState(modules,module);
        click(ModuleOptionsState.Kind.OVERRIDES);searchPolicy("Number");
        click(ModuleOptionsState.Kind.INHERIT);click(ModuleOptionsState.Kind.VALUE);
        state.key('0',Keyboard.KEY_0);click(ModuleOptionsState.Kind.SAVE);
        assertFalse(module.sharedOverrides().has(number));
        state.present(700,800,1);click(ModuleOptionsState.Kind.OVERRIDES);searchPolicy("Text");
        click(ModuleOptionsState.Kind.INHERIT);click(ModuleOptionsState.Kind.VALUE);
        state.key('\0',Keyboard.KEY_BACK);state.key('\0',Keyboard.KEY_RETURN);
        assertEquals("",state.policySavedValue(text));
        click(ModuleOptionsState.Kind.SAVE);state.present(700,800,1);click(ModuleOptionsState.Kind.APPLY);
        assertEquals(Integer.valueOf(0),module.sharedOverrides().value(number));
        assertEquals("",module.sharedOverrides().value(text));
    }

    @Test public void invalidScalarValueBlocksSaveAndEscapeDiscardsOnlyTheField() {
        var number=number(List.of());
        class Consumer extends Module {
            Consumer() {super("Consumer",false);useClientSettings(number);}
        }
        var module=new Consumer();modules.register(module);state=new ModuleOptionsState(modules,module);
        click(ModuleOptionsState.Kind.OVERRIDES);searchPolicy("Number");
        click(ModuleOptionsState.Kind.INHERIT);click(ModuleOptionsState.Kind.VALUE);
        state.pasteSearch("11");click(ModuleOptionsState.Kind.SAVE);
        assertTrue(state.editingValue(number));assertEquals("Expected 0-10",state.valueError());
        assertTrue(state.policies());assertFalse(module.sharedOverrides().has(number));
        assertFalse(state.key('\0',Keyboard.KEY_ESCAPE));assertFalse(state.editingValue(number));
        assertTrue(state.policies());assertEquals(Integer.valueOf(3),state.policySavedValue(number));
        click(ModuleOptionsState.Kind.VALUE);state.pasteSearch("2");click(ModuleOptionsState.Kind.SAVE);
        state.present(700,800,1);click(ModuleOptionsState.Kind.APPLY);
        assertEquals(Integer.valueOf(2),module.sharedOverrides().value(number));
    }

    @Test public void unavailableDependencyCancelsScalarEditingWithoutClearingSavedValue() {
        var number=number(List.of(myau.config.ClientSettings.ALLOW_MODULES_ON_OVERLAYS));
        class Consumer extends Module {
            Consumer() {super("Consumer",false);useClientSettings(number);}
        }
        var module=new Consumer();modules.register(module);
        var values=module.sharedOverrides();values.set(number,7);module.setSharedOverrides(values);
        var client=new myau.config.ClientSettings();client.allowModulesOnOverlays.setValue(true);
        state=new ModuleOptionsState(modules,module,client);click(ModuleOptionsState.Kind.OVERRIDES);searchPolicy("Number");
        click(ModuleOptionsState.Kind.VALUE);state.key('2',Keyboard.KEY_2);
        client.allowModulesOnOverlays.setValue(false);state.present(700,800,1);
        assertFalse(state.editingValue(number));assertEquals(Integer.valueOf(7),state.policySavedValue(number));
        assertEquals(Integer.valueOf(0),state.policyEffectiveValue(number));
        click(ModuleOptionsState.Kind.SAVE);state.present(700,800,1);click(ModuleOptionsState.Kind.APPLY);
        assertEquals(Integer.valueOf(7),module.sharedOverrides().value(number));
    }

    @Test public void shiftTabStartsAtApplyAndCommitsTheDraft() {
        click(ModuleOptionsState.Kind.LOCK);
        state.present(700,800,1);
        Keyboard.keyEvent(org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_SHIFT,org.lwjgl.glfw.GLFW.GLFW_PRESS);
        try {
            state.key('\0',Keyboard.KEY_TAB);
            assertTrue(state.key('\0',Keyboard.KEY_RETURN));
            assertTrue(aura.isLocked());
        } finally {
            Keyboard.keyEvent(org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_SHIFT,org.lwjgl.glfw.GLFW.GLFW_RELEASE);
        }
    }

    @Test public void keyboardOperatesOverridesAndEscapeDoesNotApply() {
        click(ModuleOptionsState.Kind.OVERRIDES);choosePolicy("Allow modules");
        state.key('\0',Keyboard.KEY_TAB);
        state.key('\0',Keyboard.KEY_RETURN);
        assertTrue(state.overridden(myau.config.ClientSettings.ALLOW_MODULES_ON_OVERLAYS));
        state.present(700,800,1);
        assertFalse(state.key('\0',Keyboard.KEY_ESCAPE));
        state.present(700,800,1);
        assertTrue(state.key('\0',Keyboard.KEY_ESCAPE));
        assertFalse(aura.sharedOverrides().has(myau.config.ClientSettings.ALLOW_MODULES_ON_OVERLAYS));
    }
}
