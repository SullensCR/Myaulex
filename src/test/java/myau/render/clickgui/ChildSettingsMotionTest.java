package myau.render.clickgui;

import java.util.List;
import myau.config.ClientSettings;
import myau.module.ModuleManager;
import myau.module.modules.combat.AutoClicker;
import myau.property.Property;
import myau.property.PropertyManager;
import myau.render.ui.UiMotion;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

public class ChildSettingsMotionTest {
    private final AutoClicker module = new AutoClicker();
    private ClickGuiState state;

    @Before public void setup() {
        PropertyManager properties = new PropertyManager();
        ModuleManager modules = new ModuleManager(properties);
        modules.register(module);
        properties.register(module, List.of(module.leftClicks, module.leftTargetCPS,
                module.leftRandomize, module.leftExhaust, module.rightClicks));
        state = new ClickGuiState(modules, properties, new ClientSettings().properties());
        rightClick(layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.MODULE).findFirst().orElseThrow());
        frame(0, UiMotion.Mode.FULL);
        frame(200, UiMotion.Mode.FULL);
    }

    private ClickGuiState.Layout layout() { return state.layout(700, 800); }
    private ClickGuiState.Layout frame(long millis, UiMotion.Mode mode) {
        state.frame(millis * 1_000_000, mode);
        return layout();
    }
    private ClickGuiState.Control control(ClickGuiState.Kind kind, Property<?> property) {
        return layout().controls().stream().filter(c -> c.kind() == kind && c.property() == property).findFirst().orElseThrow();
    }
    private void click(ClickGuiState.Control c) {
        state.click(layout(), c.bounds().x() + c.bounds().width() / 2, c.bounds().y() + c.bounds().height() / 2, 0);
    }
    /** The card has no expand button: right click on its title opens the settings. */
    private void rightClick(ClickGuiState.Control c) {
        state.click(layout(), c.bounds().x() + c.bounds().width() / 2, c.bounds().y() + c.bounds().height() / 2, 1);
    }
    private float siblingY() { return control(ClickGuiState.Kind.PROPERTY, module.rightClicks).bounds().y(); }
    private void toggle() { click(control(ClickGuiState.Kind.BRANCH, module.leftClicks)); }

    @Test public void expandsAndCollapsesIn150MillisWithMatchingCardAndRowGeometry() {
        float closed = siblingY(), closedHeight = layout().cards().getFirst().bounds().height();
        toggle();
        assertEquals(closed, siblingY(), .001f);
        frame(275, UiMotion.Mode.FULL);
        float middle = siblingY();
        assertTrue(middle > closed);
        assertEquals(middle - closed, layout().cards().getFirst().bounds().height() - closedHeight, .001f);
        var partial = control(ClickGuiState.Kind.PROPERTY, module.leftRandomize);
        assertFalse(partial.enabled());
        assertTrue(partial.clip().height() < partial.bounds().height());
        frame(350, UiMotion.Mode.FULL);
        float opened = siblingY();
        assertEquals((closed + opened) / 2, middle, .001f);
        assertTrue(control(ClickGuiState.Kind.PROPERTY, module.leftRandomize).enabled());
        toggle();
        assertEquals(opened, siblingY(), .001f);
        frame(425, UiMotion.Mode.FULL);
        assertEquals(middle, siblingY(), .001f);
        assertFalse(control(ClickGuiState.Kind.PROPERTY, module.leftRandomize).enabled());
        frame(500, UiMotion.Mode.FULL);
        assertEquals(closed, siblingY(), .001f);
        assertTrue(layout().controls().stream().noneMatch(c -> c.property() == module.leftRandomize));
    }

    @Test public void rapidReversalKeepsVisiblePositionAndRejectsStaleChildClicks() {
        toggle();
        frame(350, UiMotion.Mode.FULL);
        var shown = layout();
        var child = control(ClickGuiState.Kind.PROPERTY, module.leftRandomize);
        toggle();
        state.click(shown, child.bounds().x() + child.bounds().width() - 8, child.bounds().y() + 12, 0);
        assertTrue(module.leftRandomize.getValue());
        frame(400, UiMotion.Mode.FULL);
        float reversing = siblingY();
        toggle();
        assertEquals(reversing, siblingY(), .001f);
        frame(450, UiMotion.Mode.FULL);
        assertTrue(siblingY() > reversing);
    }

    @Test public void reducedAndOffMotionSnapToTheRequestedState() {
        float closed = siblingY();
        toggle();
        frame(225, UiMotion.Mode.REDUCED);
        assertTrue(siblingY() > closed);
        assertTrue(control(ClickGuiState.Kind.PROPERTY, module.leftRandomize).enabled());
        toggle();
        assertEquals(closed, siblingY(), .001f);
        state.frame(230_000_000, UiMotion.Mode.OFF);
        toggle();
        assertTrue(control(ClickGuiState.Kind.PROPERTY, module.leftRandomize).enabled());
    }
}
