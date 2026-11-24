package myau.render.clickgui;

import java.util.List;
import java.util.Set;
import myau.module.Module;
import myau.module.ModuleManager;
import myau.platform.Keyboard;
import myau.property.PropertyManager;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

public class ModuleOptionsStateTest {
    private static final class Aura extends Module { Aura() { super("Aura", false); } }
    private static final class Sprint extends Module { Sprint() { super("Sprint", false); } }
    private static final class Scaffold extends Module { Scaffold() { super("Scaffold", false); } }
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
        return state.click(700, 800, c.bounds().x() + 4, c.bounds().y() + 12, 0);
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
