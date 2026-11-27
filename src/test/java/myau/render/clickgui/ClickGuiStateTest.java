package myau.render.clickgui;

import java.util.List;
import myau.config.ClientSettings;
import myau.module.Module;
import myau.module.ModuleCategory;
import myau.module.ModuleManager;
import myau.platform.Keyboard;
import myau.property.Property;
import myau.property.PropertyManager;
import myau.property.properties.BooleanProperty;
import myau.property.properties.FloatProperty;
import myau.property.properties.IntProperty;
import myau.property.properties.ModeProperty;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

public class ClickGuiStateTest {
    private static final class Fixture extends Module {
        Fixture() { super("Aura", false); }
    }
    private Fixture module;
    private BooleanProperty rmb, tools, weapons;
    private BooleanProperty movementCorrection;
    private IntProperty aps;
    private FloatProperty range;
    private ModeProperty mode;
    private ClickGuiState state;

    @Before public void setup() {
        module = new Fixture();
        rmb = new BooleanProperty("auto-block-require-press", false);
        aps = new IntProperty("target-cps", 10, 1, 10);
        range = new FloatProperty("auto-block-range", 6f, 3f, 8f);
        mode = new ModeProperty("auto-block", 2, new String[]{"NONE", "VANILLA", "SPOOF", "HYPIXEL", "BLINK", "INTERACT", "SWAP", "EXTRA"});
        weapons = new BooleanProperty("weapons-only", true);
        movementCorrection = new BooleanProperty("movement-correction", true);
        tools = new BooleanProperty("allow-tools", false, weapons::getValue);
        PropertyManager properties = new PropertyManager();
        List<Property<?>> list = List.of(mode, rmb, aps, range, weapons, tools, movementCorrection,
                new IntProperty("fov", 360, 30, 360), new IntProperty("switch-delay", 150, 0, 1000),
                new FloatProperty("swing-range", 3.5f, 3f, 6f), new FloatProperty("attack-range", 3f, 3f, 6f));
        ModuleManager modules = new ModuleManager(properties);
        modules.register(module);
        properties.register(module, list);
        for (Property<?> property : list) property.setOwner(module);
        state = new ClickGuiState(modules, properties, List.of(new BooleanProperty("rotations", true)));
    }

    private ClickGuiState.Layout layout() { return state.layout(700, 800); }
    private ClickGuiState.Control control(ClickGuiState.Kind kind, Property<?> property) {
        return layout().controls().stream().filter(c -> c.kind() == kind && (property == null || c.property() == property)).findFirst().orElseThrow();
    }
    private void click(ClickGuiState.Control control) {
        state.click(layout(), control.bounds().x() + 4, control.bounds().y() + 12, 0);
    }
    /** The card has no expand button: right click on its title opens the settings. */
    private void expand(ClickGuiState.Control control) {
        state.click(layout(), control.bounds().x() + 4, control.bounds().y() + 12, 1);
    }
    private void openSettings() {
        expand(control(ClickGuiState.Kind.MODULE, null));
        var sections = layout().groups().stream().map(ClickGuiState.Group::section)
                .filter(s -> !s.title().isEmpty()).toList();
        for (var section : sections) click(layout().controls().stream()
                .filter(c -> c.kind() == ClickGuiState.Kind.SECTION && c.section().equals(section)).findFirst().orElseThrow());
    }

    @Test public void modulesAndSectionsStartCollapsedWithoutChangingSavedSettings() {
        assertTrue(layout().cards().stream().noneMatch(ClickGuiState.Card::expanded));
        assertTrue(layout().groups().isEmpty());
        expand(control(ClickGuiState.Kind.MODULE, null));
        assertTrue(layout().groups().stream().filter(g -> !g.section().title().isEmpty()).noneMatch(ClickGuiState.Group::expanded));
        assertFalse(layout().controls().stream().anyMatch(c -> c.property() == aps || c.property() == rmb));
        click(control(ClickGuiState.Kind.SECTION, null));
        assertTrue(layout().groups().getFirst().expanded());
        assertFalse(layout().groups().get(1).expanded());
        assertFalse(module.isEnabled());
        assertFalse(rmb.getValue());
        assertEquals(Integer.valueOf(10),aps.getValue());
        assertEquals(Integer.valueOf(2),mode.getValue());
        assertEquals(6f,range.getValue(),.001f);
    }

    @Test public void moduleCardKeepsOnlyTheBindAndOptionsButtons() {
        var layout = layout();
        var card = layout.cards().getFirst();
        var bounds = card.bounds();
        var bind = control(ClickGuiState.Kind.BIND, null).bounds();
        var more = control(ClickGuiState.Kind.MORE, null).bounds();
        assertEquals(7, bounds.x() + bounds.width() - bind.x() - bind.width(), .001f);
        assertEquals(8, bind.x() - more.x() - more.width(), .001f);
        assertEquals(7, more.y() - bounds.y(), .001f);
        assertEquals(26, more.height(), .001f);
        assertEquals(List.of(ClickGuiState.Kind.MODULE, ClickGuiState.Kind.MORE, ClickGuiState.Kind.BIND),
                layout.controls().stream().filter(c -> c.entry() == card.entry()).map(ClickGuiState.Control::kind).toList());
        assertSame(ClickGuiState.Kind.BIND, state.hit(layout, bind.x() + bind.width() - 1, bind.y() + 10).kind());
        assertSame("collapsed options area belongs to the module card", ClickGuiState.Kind.MODULE,
                state.hit(layout, more.x() + 10, more.y() + 10).kind());
        assertEquals(0, state.optionsButtonAlpha(card.entry()), 0);
        assertNull("the card header has no third button", state.hit(layout, bounds.x() + bounds.width() - 2, bounds.y() + 2));
        expand(control(ClickGuiState.Kind.MODULE, null));
        assertTrue("right click opens the module settings", layout().cards().getFirst().expanded());
        assertEquals(1, state.optionsButtonAlpha(card.entry()), 0);
        assertSame(ClickGuiState.Kind.MORE, state.hit(layout(), more.x() + 10, more.y() + 10).kind());
        assertFalse(module.isEnabled());
        expand(control(ClickGuiState.Kind.MODULE, null));
        assertFalse(layout().cards().getFirst().expanded());
        assertEquals(0, state.optionsButtonAlpha(card.entry()), 0);
        assertFalse(module.isEnabled());
        var hiddenOptions = control(ClickGuiState.Kind.MORE, null).bounds();
        state.click(layout(), hiddenOptions.x() + 10, hiddenOptions.y() + 10, 0);
        assertTrue("clicking the former options area activates the module card", module.isEnabled());
        assertNull("the hidden options area does not open Module Options", state.options());
    }

    @Test public void movementCorrectionIsOnlyExposedThroughModuleOptions() {
        assertFalse(layout().controls().stream().anyMatch(c -> c.property() == movementCorrection));
        expand(control(ClickGuiState.Kind.MODULE, null));
        click(control(ClickGuiState.Kind.MORE, null));

        assertNotNull(state.options());
        assertTrue(state.options().layout(700, 800).controls().stream()
                .anyMatch(c -> c.kind() == ModuleOptionsState.Kind.MOVEMENT_CORRECTION));
    }

    @Test public void togglesUseSavedModuleStateAndSettingsKeepTheirOwner() {
        openSettings();
        var viewport = layout().viewport();
        assertNull(state.hit(layout(),viewport.x()+1,viewport.y()+1));
        click(control(ClickGuiState.Kind.MODULE, null));
        assertTrue(module.isEnabled());
        assertFalse(module.isOperational());
        click(control(ClickGuiState.Kind.PROPERTY, rmb));
        assertTrue(rmb.getValue());
        assertEquals("Target cps", ClickGuiState.propertyLabel(aps));
        assertEquals("target-cps", aps.getName());
    }

    @Test public void autoblockDebuggingUsesTheExistingPointerKeyboardAndSectionControls() {
        var aura = new myau.module.modules.combat.Aura();
        var properties = new PropertyManager();
        var modules = new ModuleManager(properties);
        modules.register(aura);
        try {
            state = new ClickGuiState(modules, properties, List.of());
            expand(control(ClickGuiState.Kind.MODULE, null));
            assertFalse(layout().controls().stream().anyMatch(c -> c.property() == aura.debugging));
            var header = control(ClickGuiState.Kind.SECTION, null);
            assertEquals("Autoblock", header.section().title());
            click(header);
            var visualBlock = control(ClickGuiState.Kind.PROPERTY, aura.forceVisualBlock);
            assertEquals("Autoblock", visualBlock.section().title());
            assertEquals("Force visual block", ClickGuiState.propertyLabel(aura.forceVisualBlock));
            assertFalse(aura.forceVisualBlock.getValue());
            click(visualBlock);
            assertTrue(aura.forceVisualBlock.getValue());
            var debugging = control(ClickGuiState.Kind.PROPERTY, aura.debugging);
            assertEquals("Autoblock", debugging.section().title());
            assertEquals("Debugging", ClickGuiState.propertyLabel(aura.debugging));
            assertFalse(aura.debugging.getValue());
            click(debugging);
            assertTrue(aura.debugging.getValue());

            state.releaseInput();
            layout();
            boolean focused = false;
            for (int tab = 0; tab < layout().controls().size(); tab++) {
                state.key('\0', Keyboard.KEY_TAB);
                if (state.hover(debugging) == 1) { focused = true; break; }
            }
            assertTrue("Tab reaches Debugging with the shared focus indicator", focused);
            state.key('\0', Keyboard.KEY_SPACE);
            assertFalse(aura.debugging.getValue());
            state.key('\0', Keyboard.KEY_RETURN);
            assertTrue(aura.debugging.getValue());
            click(header);
            assertFalse(layout().controls().stream().anyMatch(c -> c.property() == aura.debugging));
            assertTrue("Collapse does not change the saved diagnostic setting", aura.debugging.getValue());
            click(header);
            assertNotNull(control(ClickGuiState.Kind.PROPERTY, aura.debugging));
            assertFalse(aura.isEnabled());
            assertEquals("SPOOF", aura.autoBlock.getModeString());
        } finally {
            myau.event.EventManager.unregister(aura);
        }
    }

    @Test public void sectionCollapseReflowsTheFollowingSettingsAndOnlyItsHeaderToggles() {
        openSettings();
        var before = layout();
        var header = control(ClickGuiState.Kind.SECTION, null);
        float expanded = before.groups().getFirst().bounds().height();
        assertTrue(expanded > ClickGuiState.collapsedSectionHeight());
        click(header);
        var after = layout();
        assertEquals(ClickGuiState.collapsedSectionHeight(), after.groups().getFirst().bounds().height(), .01f);
        assertEquals(expanded - ClickGuiState.collapsedSectionHeight(),
                before.groups().get(1).bounds().y() - after.groups().get(1).bounds().y(), .01f);
        assertTrue(after.controls().stream().noneMatch(c -> c.property() == rmb));
        click(control(ClickGuiState.Kind.SECTION, null));
        assertEquals(expanded, layout().groups().getFirst().bounds().height(), .01f);
    }

    @Test public void sectionHeadersReserveAnIndependentModeControl() {
        expand(control(ClickGuiState.Kind.MODULE, null));
        var before = layout();
        for (var header : before.controls()) if (header.kind() == ClickGuiState.Kind.SECTION) {
            var group = before.groups().stream().filter(g -> g.section() == header.section()).findFirst().orElseThrow();
            var bounds = header.bounds();
            assertEquals(8, group.bounds().x() - before.viewport().x(), .001f);
            assertEquals(339, group.bounds().width(), .001f);
            assertEquals(8, bounds.x() - group.bounds().x(), .001f);
            assertEquals(8, bounds.y() - group.bounds().y(), .001f);
            var modeControl = before.controls().stream()
                    .filter(c -> c.section() == header.section() && c.index() == ClickGuiState.HEADER_MODE)
                    .findFirst().orElse(null);
            if (modeControl == null) assertEquals(323, bounds.width(), .001f);
            else {
                var pill = modeControl.bounds();
                assertTrue(pill.x() > bounds.x() + bounds.width());
                assertSame(modeControl, state.hit(before, pill.x() + 4, pill.y() + 12));
            }
            assertEquals(28, bounds.height(), .001f);
            assertEquals(44, group.bounds().height(), .001f);
            assertSectionHeaderInsets(bounds);
            assertSame(header.section(), state.hit(before, bounds.x() + 2, bounds.y() + 16).section());
            assertSame(header.section(), state.hit(before, bounds.x() + bounds.width() - 2, bounds.y() + 16).section());
        }
        var header = control(ClickGuiState.Kind.SECTION, null);
        state.click(before, header.bounds().x() + 2, header.bounds().y() + 16, 0);
        assertTrue(state.expanded(header.section()));
        state.click(layout(), header.bounds().x() + header.bounds().width() - 2, header.bounds().y() + 16, 0);
        assertFalse(state.expanded(header.section()));
        assertFalse(module.isEnabled());
        assertEquals(Integer.valueOf(2), mode.getValue());
        assertEquals(before.contentHeight(), layout().contentHeight(), .001f);
    }

    @Test public void clientCategoryListsSixPagesAndOpensThemingWithoutSectionHeaders() {
        var properties = new PropertyManager();
        var modules = new ModuleManager(properties);
        var settings = new myau.config.ClientSettings().properties().stream()
                .filter(p -> p.getName().equals("reduce-motion") || p.getName().equals("ui-sound-volume")).toList();
        state = new ClickGuiState(modules, properties, settings);
        click(layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CATEGORY && c.index() == ClickGuiState.CLIENT_CATEGORY)
                .findFirst().orElseThrow());
        var menu = layout();
        assertEquals(List.of("Interactions","Item Model","Discord Rich Presence","Targeting","Miscellaneous","Theming"),
                menu.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CLIENT)
                .map(c -> ClickGuiState.sectionTitle(c.section())).toList());
        assertTrue(menu.cards().isEmpty());
        assertTrue(menu.controls().stream().noneMatch(c -> c.kind() == ClickGuiState.Kind.SECTION));

        var card = menu.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CLIENT && c.section().title().equals("Theming")).findFirst().orElseThrow();
        state.click(menu, card.bounds().x() + 12, card.bounds().y() + 12, 0);
        var page = layout();
        var back = page.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.BACK).findFirst().orElseThrow();
        var rows = page.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.PROPERTY).toList();
        assertEquals(1, rows.size());
        assertEquals("reduce-motion", rows.getFirst().property().getName());
        assertTrue(page.controls().stream().noneMatch(c -> c.property()!=null && c.property().getName().equals("ui-sound-volume")));
        assertEquals("Theming", rows.getFirst().section().title());
        assertEquals(34, rows.getFirst().bounds().height(), .001f);
        assertEquals(page.viewport().y(), back.bounds().y(), .001f);
        assertNotNull(page.page());
        assertEquals(page.viewport().x() + 4, page.page().x(), .001f);
        assertEquals(page.viewport().width() - 8, page.page().width(), .001f);
        assertEquals("Back shares the settings surface edge", page.page().x(), back.bounds().x(), .001f);
        assertTrue("Back and settings keep a clear margin", page.page().y() - (back.bounds().y() + back.bounds().height()) >= 12);
        assertTrue("settings stay inside the surface",
                rows.getFirst().bounds().x() >= back.bounds().x() && rows.getFirst().bounds().x() >= page.page().x());
        assertTrue(page.page().height() < page.viewport().height());
        assertTrue(page.cards().isEmpty());
        assertTrue(page.controls().stream().noneMatch(c -> c.kind() == ClickGuiState.Kind.SECTION));
        assertSame(rows.getFirst().property(), state.hit(page, rows.getFirst().bounds().x() + 12, rows.getFirst().bounds().y() + 12).property());

        state.click(page, back.bounds().x() + 12, back.bounds().y() + 12, 0);
        assertEquals(6, layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CLIENT).count());
    }

    private ClickGuiState clientState(List<Property<?>> extra) {
        var properties = new PropertyManager();
        var modules = new ModuleManager(properties);
        var settings = new java.util.ArrayList<Property<?>>(new myau.config.ClientSettings().properties());
        settings.addAll(extra);
        return new ClickGuiState(modules, properties, settings);
    }
    /** Unrecognized names land on Miscellaneous, so these lengthen that page without touching real settings. */
    private static List<Property<?>> extraRows(int count) {
        var extra = new java.util.ArrayList<Property<?>>();
        for (int i = 0; i < count; i++) extra.add(new BooleanProperty("extra-setting-" + i, false));
        return extra;
    }
    private void openClientPage(String title) {
        click(layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CATEGORY
                && c.index() == ClickGuiState.CLIENT_CATEGORY).findFirst().orElseThrow());
        var card = layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CLIENT
                && c.section().title().equals(title)).findFirst().orElseThrow();
        state.click(layout(), card.bounds().x() + 12, card.bounds().y() + 12, 0);
    }
    @Test public void clientPageScrollsToRevealSettingsBelowTheBackLeadIn() {
        var properties = new PropertyManager();
        var modules = new ModuleManager(properties);
        state = new ClickGuiState(modules, properties, extraRows(15));
        openClientPage("Miscellaneous");
        var initial = layout();
        var rows = initial.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.PROPERTY).toList();
        assertEquals(15, rows.size());
        var last = rows.getLast();
        assertTrue("the last row is drawn past the viewport bottom",
                last.bounds().y() + last.bounds().height() > initial.viewport().y() + initial.viewport().height());
        assertTrue("the Back lead-in makes the page scrollable", initial.contentHeight() > initial.viewport().height());
        assertTrue("a scrollable page shows a thumb smaller than the track",
                initial.thumb().height() < initial.viewport().height());
        state.wheel(initial, initial.viewport().x() + 20, initial.viewport().y() + 100, 100);
        var bottom = layout();
        assertEquals(bottom.contentHeight() - bottom.viewport().height(), state.scroll(), .01f);
        var scrolledLast = bottom.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.PROPERTY
                && c.property() == last.property()).findFirst().orElseThrow();
        assertTrue("the last row scrolls fully into view",
                scrolledLast.bounds().y() + scrolledLast.bounds().height() <= bottom.viewport().y() + bottom.viewport().height() + .01f);
        assertTrue("the settings surface scrolls fully into view",
                bottom.page().y() + bottom.page().height() <= bottom.viewport().y() + bottom.viewport().height() + .01f);
        assertEquals(bottom.viewport().y() + bottom.viewport().height(), bottom.thumb().y() + bottom.thumb().height(), .01f);
        var first = bottom.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.PROPERTY).findFirst().orElseThrow();
        assertEquals("rows stay clipped below the pinned Back lead-in",
                bottom.viewport().y() + ClickGuiState.CLIENT_ROW_TOP, first.clip().y(), .01f);
        var back = bottom.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.BACK).findFirst().orElseThrow();
        assertSame(ClickGuiState.Kind.BACK, state.hit(bottom, back.bounds().x() + 12, back.bounds().y() + 12).kind());
        state.wheel(bottom, bottom.viewport().x() + 20, bottom.viewport().y() + 100, -100);
        assertEquals(0, state.scroll(), .01f);
    }
    @Test public void clientPageScrollbarDragsAndShortPagesStayFixed() {
        state = clientState(extraRows(15));
        openClientPage("Miscellaneous");
        var initial = layout();
        var scrollbar = initial.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.SCROLLBAR).findFirst().orElseThrow();
        float x = scrollbar.bounds().x() + 7;
        state.click(initial, x, initial.viewport().y() + initial.viewport().height() - 4, 0);
        state.drag(layout(), x, initial.viewport().y() + 1);
        assertEquals(0, state.scroll(), .01f);
        state.drag(layout(), x, initial.viewport().y() + initial.viewport().height() - 1);
        var bottom = layout();
        assertEquals(bottom.contentHeight() - bottom.viewport().height(), state.scroll(), .01f);
        var last = bottom.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.PROPERTY)
                .reduce((a, b) -> b).orElseThrow();
        assertTrue("dragging to the track bottom reveals the last row",
                last.bounds().y() + last.bounds().height() <= bottom.viewport().y() + bottom.viewport().height() + .01f);
        state.releasePointer();
        var back = layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.BACK).findFirst().orElseThrow();
        state.click(layout(), back.bounds().x() + 12, back.bounds().y() + 12, 0);
        openClientPage("Theming");
        var shortPage = layout();
        assertTrue(shortPage.contentHeight() <= shortPage.viewport().height());
        float before = state.scroll();
        state.wheel(shortPage, shortPage.viewport().x() + 20, shortPage.viewport().y() + 100, 100);
        assertEquals(before, state.scroll(), .01f);
        assertEquals(shortPage.viewport().height(), shortPage.thumb().height(), .01f);
    }
    @Test public void fittingClientPageDoesNotScroll() {
        state = clientState(List.of());
        openClientPage("Theming");
        var page = layout();
        assertTrue(page.contentHeight() <= page.viewport().height());
        var last = page.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.PROPERTY)
                .reduce((a, b) -> b).orElseThrow();
        assertTrue(last.bounds().y() + last.bounds().height() <= page.viewport().y() + page.viewport().height() + .01f);
        state.wheel(page, page.viewport().x() + 20, page.viewport().y() + 100, 100);
        assertEquals(0, state.scroll(), .01f);
        assertEquals(page.viewport().height(), layout().thumb().height(), .01f);
    }
    @Test public void everyModuleCategoryHasADockSlotIncludingUtilities() {
        class Fast extends Module { Fast() { super("FastPlace", false); } }
        var fast = new Fast();
        var properties = new PropertyManager();
        var modules = new ModuleManager(properties);
        modules.register(fast);
        state = new ClickGuiState(modules, properties, List.of());
        var dock = layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CATEGORY).toList();
        assertEquals(ModuleCategory.values().length + 1, dock.size());
        for (int i = 0; i < ModuleCategory.values().length; i++) {
            assertEquals(i, dock.get(i).index());
            click(dock.get(i));
            assertEquals(ClickGuiState.label(ModuleCategory.values()[i].name()), state.categoryName());
        }
        click(dock.get(ModuleCategory.UTILITIES.ordinal()));
        assertEquals("Utilities", state.categoryName());
        assertTrue(layout().cards().stream().anyMatch(c -> c.entry().module() == fast));
        click(dock.get(ClickGuiState.CLIENT_CATEGORY));
        assertEquals("Client", state.categoryName());
    }

    private static void assertSectionHeaderInsets(myau.render.ui.UiRect header) {
        var content = ClickGuiState.sectionHeaderContentBounds(header);
        assertEquals(4, content.x() - header.x(), .001f);
        assertEquals(4, content.y() - header.y(), .001f);
        assertEquals(4, header.x() + header.width() - content.x() - content.width(), .001f);
        assertEquals(4, header.y() + header.height() - content.y() - content.height(), .001f);
        assertEquals(20, content.height(), .001f);
    }


    @Test public void clientBranchesKeepChildValuesAndIndependentExpansion() {
        var settings = new myau.config.ClientSettings();
        state = new ClickGuiState(new ModuleManager(new PropertyManager()), new PropertyManager(), settings.properties());
        click(layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CATEGORY
                && c.index() == ClickGuiState.CLIENT_CATEGORY).findFirst().orElseThrow());
        click(layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CLIENT
                && c.section().title().equals("Targeting")).findFirst().orElseThrow());

        assertTrue(layout().controls().stream().noneMatch(c -> c.property() == settings.npcDetection));
        var playerRow = control(ClickGuiState.Kind.PROPERTY, settings.targetPlayers);
        state.click(layout(), playerRow.bounds().x() + playerRow.bounds().width() - 8, playerRow.bounds().y() + 12, 1);
        assertTrue("right click does not change the parent value", settings.targetPlayers.getValue());
        click(control(ClickGuiState.Kind.PROPERTY, settings.npcDetection));
        assertTrue(state.branchExpanded(settings.npcDetection));
        var player = control(ClickGuiState.Kind.PROPERTY, settings.targetPlayers).bounds();
        var motion = control(ClickGuiState.Kind.PROPERTY, settings.npcMotion).bounds();
        assertEquals(player.x() + 2 * ClickGuiState.TREE_INDENT, motion.x(), .001f);
        assertEquals(player.x() + player.width(), motion.x() + motion.width(), .001f);
        click(control(ClickGuiState.Kind.PROPERTY, settings.npcMotion));

        click(control(ClickGuiState.Kind.BRANCH, settings.targetPlayers));
        assertTrue(layout().controls().stream().noneMatch(c -> c.property() == settings.npcMotion));
        click(control(ClickGuiState.Kind.BRANCH, settings.targetPlayers));
        assertNotNull(control(ClickGuiState.Kind.PROPERTY, settings.npcMotion));
        assertTrue(settings.npcMotion.getValue());
        click(control(ClickGuiState.Kind.PROPERTY, settings.targetPlayers));
        assertFalse(state.branchExpanded(settings.targetPlayers));
        click(control(ClickGuiState.Kind.PROPERTY, settings.targetPlayers));
        assertTrue(state.branchExpanded(settings.targetPlayers));
    }

    @Test public void unavailableChildrenAnimateWithoutChangingTheirValues() {
        var settings = new myau.config.ClientSettings();
        state = new ClickGuiState(new ModuleManager(new PropertyManager()), new PropertyManager(), settings.properties());
        click(layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CATEGORY
                && c.index() == ClickGuiState.CLIENT_CATEGORY).findFirst().orElseThrow());
        openClientPage("Targeting");
        click(control(ClickGuiState.Kind.BRANCH, settings.targetPlayers));
        state.frame(1_000_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        var child = control(ClickGuiState.Kind.PROPERTY, settings.npcDetection);
        boolean saved = settings.npcDetection.getValue();
        click(control(ClickGuiState.Kind.PROPERTY, settings.targetPlayers));
        state.frame(1_075_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        child = control(ClickGuiState.Kind.PROPERTY, settings.npcDetection);
        assertTrue(child.clip().height() > 0 && child.clip().height() < child.bounds().height());
        assertNull(state.hit(layout(), child.bounds().x() + 5, child.bounds().y() + 5));
        state.frame(1_150_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        assertTrue(layout().controls().stream().noneMatch(c -> c.property() == settings.npcDetection));
        assertEquals(saved, settings.npcDetection.getValue());
        click(control(ClickGuiState.Kind.PROPERTY, settings.targetPlayers));
        state.frame(1_225_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        child = control(ClickGuiState.Kind.PROPERTY, settings.npcDetection);
        assertTrue(child.clip().height() > 0 && child.clip().height() < child.bounds().height());
        state.frame(1_300_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        assertTrue(control(ClickGuiState.Kind.PROPERTY, settings.npcDetection).enabled());
    }

    @Test public void clientPagesFadeOutThenInAndRespectReducedMotion() {
        state = clientState(List.of());
        click(layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CATEGORY
                && c.index() == ClickGuiState.CLIENT_CATEGORY).findFirst().orElseThrow());
        state.frame(1_000_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        state.frame(1_200_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        click(layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CLIENT
                && c.section().title().equals("Theming")).findFirst().orElseThrow());
        assertNull(layout().page());
        state.frame(1_240_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        assertTrue(state.categoryAlpha() > 0 && state.categoryAlpha() < 1);
        assertNull(layout().page());
        state.frame(1_280_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        assertNotNull(layout().page());
        assertEquals(0, state.categoryAlpha(), .001f);
        state.frame(1_380_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        assertEquals(1, state.categoryAlpha(), .001f);
        click(layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.BACK).findFirst().orElseThrow());
        state.frame(1_460_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        assertNull(layout().page());
        state.frame(1_500_000_000L, myau.render.ui.UiMotion.Mode.OFF);
        click(layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CLIENT
                && c.section().title().equals("Theming")).findFirst().orElseThrow());
        assertNotNull(layout().page());
        assertEquals(1, state.categoryAlpha(), .001f);
    }

    @Test public void sliderTrackStaysInsideItsRowAndClearsTheValueIndicator() {
        openSettings();
        var row = control(ClickGuiState.Kind.PROPERTY, aps);
        var slider = control(ClickGuiState.Kind.SLIDER, aps);
        assertEquals(70, row.bounds().height(), .001f);
        assertEquals(row.bounds().x() + 10, slider.bounds().x() + 10, .001f);
        assertEquals(row.bounds().width() - 20, slider.bounds().width() - 20, .001f);
        assertTrue("20 px knob clears the value box", slider.bounds().y() + 2 >= row.bounds().y() + 35 + 7);
        assertEquals("knob has bottom padding", 8, row.bounds().y() + row.bounds().height()
                - (slider.bounds().y() + 22), .001f);
    }

    @Test public void slidersClampQuantizeIntegersAndPreserveContinuousFloats() {
        openSettings();
        var slider = control(ClickGuiState.Kind.SLIDER, aps);
        state.click(layout(), slider.bounds().x() + 10, slider.bounds().y() + 10, 0);
        assertEquals(Integer.valueOf(1), aps.getValue());
        state.drag(layout(), slider.bounds().x() + slider.bounds().width() * .5f, 0);
        assertEquals(Integer.valueOf(6), aps.getValue());
        state.drag(layout(), 10000, 0);
        assertEquals(Integer.valueOf(10), aps.getValue());
        state.releasePointer();
        var continuous = control(ClickGuiState.Kind.SLIDER, range);
        state.click(layout(), continuous.bounds().x() + ClickGuiState.SLIDER_INSET + (continuous.bounds().width() - 2 * ClickGuiState.SLIDER_INSET) * .3721f,
                continuous.bounds().y() + 10, 0);
        assertEquals(4.8605f, range.getValue(), .0001f);
    }

    @Test public void sliderPositionSmoothsAndRespectsReducedMotion() {
        openSettings();
        var slider = control(ClickGuiState.Kind.SLIDER, aps);
        state.frame(1_000_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        assertEquals(0, state.sliderPosition(slider, 0), .001f);
        assertEquals(0, state.sliderPosition(slider, 1), .001f);
        state.frame(1_050_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        float middle = state.sliderPosition(slider, 1);
        assertTrue(middle > 0 && middle < 1);
        state.frame(1_100_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        assertEquals(1, state.sliderPosition(slider, 1), .001f);
        state.frame(1_110_000_000L, myau.render.ui.UiMotion.Mode.OFF);
        assertEquals(0, state.sliderPosition(slider, 0), .001f);
    }

    @Test public void dropdownConsumesOutsideClicksAndSupportsKeyboardAndPointerChoices() {
        openSettings();
        click(control(ClickGuiState.Kind.PROPERTY, mode));
        assertSame(mode, state.dropdown());
        var header = control(ClickGuiState.Kind.MODULE, null);
        click(header);
        assertFalse(module.isEnabled());
        assertNull(state.dropdown());
        click(control(ClickGuiState.Kind.PROPERTY, mode));
        state.key('\0', Keyboard.KEY_DOWN);
        state.key('\0', Keyboard.KEY_RETURN);
        assertEquals(Integer.valueOf(3), mode.getValue());
        assertNull(state.dropdown());
        click(control(ClickGuiState.Kind.PROPERTY, mode));
        var menu = state.dropdownBounds(layout());
        state.click(layout(), menu.x() + 10, menu.y() + 10, 0);
        assertEquals(Integer.valueOf(0), mode.getValue());
    }

    @Test public void dropdownHasRoomForEqualOuterPaddingWithoutShrinkingItsRows() {
        openSettings();
        click(control(ClickGuiState.Kind.PROPERTY, mode));
        var menu = state.dropdownBounds(layout());
        assertEquals(212, menu.width(), .001f);
        assertEquals(4 + 7 * 28 + 6 * 4 + 4, menu.height(), .001f);
        var content = ClickGuiState.dropdownContentBounds(menu);
        assertEquals(4, content.x() - menu.x(), .001f);
        assertEquals(4, content.y() - menu.y(), .001f);
        assertEquals(4, menu.x() + menu.width() - content.x() - content.width(), .001f);
        assertEquals(4, menu.y() + menu.height() - content.y() - content.height(), .001f);
    }

    @Test public void dropdownPointerRowsStartAfterTheTopPadding() {
        openSettings();
        click(control(ClickGuiState.Kind.PROPERTY, mode));
        var menu = state.dropdownBounds(layout());
        state.click(layout(), menu.x() + 10, menu.y() + 35, 0);
        assertEquals(Integer.valueOf(0), mode.getValue());
        click(control(ClickGuiState.Kind.PROPERTY, mode));
        menu = state.dropdownBounds(layout());
        state.click(layout(), menu.x() + 10, menu.y() + 36, 0);
        assertEquals(Integer.valueOf(1), mode.getValue());
    }

    @Test public void dropdownOuterPaddingDismissesWithoutSelectingOrLeakingInput() {
        openSettings();
        for (int edge = 0; edge < 4; edge++) {
            mode.setValue(2);
            click(control(ClickGuiState.Kind.PROPERTY, mode));
            var menu = state.dropdownBounds(layout());
            float x = edge == 0 ? menu.x() + 2 : edge == 1 ? menu.x() + menu.width() - 2 : menu.x() + 10;
            float y = edge == 2 ? menu.y() + 2 : edge == 3 ? menu.y() + menu.height() - 2 : menu.y() + 10;
            state.click(layout(), x, y, 0);
            assertEquals(Integer.valueOf(2), mode.getValue());
            assertFalse(module.isEnabled());
            assertNull(state.dropdown());
        }
    }

    @Test public void dropdownScrollingKeepsTheLastRowSelectableAboveThePadding() {
        openSettings();
        click(control(ClickGuiState.Kind.PROPERTY, mode));
        var menu = state.dropdownBounds(layout());
        float before = state.scroll();
        state.wheel(layout(), menu.x() + 10, menu.y() + 10, 100);
        assertEquals(1, state.dropdownScroll());
        assertEquals(before, state.scroll(), .001f);
        state.click(layout(), menu.x() + 10, menu.y() + menu.height() - 5, 0);
        assertEquals(Integer.valueOf(7), mode.getValue());
        assertNull(state.dropdown());
    }

    @Test public void twoChoiceDropdownKeepsMatchingPaddingAndBothChoices() {
        mode = new ModeProperty("mode", 0, new String[]{"SINGLE", "SWITCH"});
        var properties = new PropertyManager();
        var modules = new ModuleManager(properties);
        modules.register(module);
        properties.register(module, List.of(mode));
        mode.setOwner(module);
        state = new ClickGuiState(modules, properties, List.of());
        openSettings();
        click(control(ClickGuiState.Kind.PROPERTY, mode));
        var menu = state.dropdownBounds(layout());
        assertEquals(4 + 28 + 4 + 28 + 4, menu.height(), .001f);
        state.click(layout(), menu.x() + 10, menu.y() + menu.height() - 5, 0);
        assertEquals(Integer.valueOf(1), mode.getValue());
        click(control(ClickGuiState.Kind.PROPERTY, mode));
        menu = state.dropdownBounds(layout());
        state.click(layout(), menu.x() + 10, menu.y() + 4, 0);
        assertEquals(Integer.valueOf(0), mode.getValue());
    }

    @Test public void visibilityIsReevaluatedWithoutChangingHiddenValues() {
        openSettings();
        var before = layout();
        weapons.setValue(false);
        var after = layout();
        assertTrue(after.contentHeight() < before.contentHeight());
        assertFalse(after.controls().stream().anyMatch(c -> c.property() == tools));
        assertFalse(tools.getValue());
    }

    @Test public void scrollClippingThumbAndCancellationShareTheVisibleGeometry() {
        openSettings();
        var initial = layout();
        float x = initial.viewport().x() + 10, y = initial.viewport().y() + 10;
        state.wheel(initial, x, y, 100);
        var bottom = layout();
        assertEquals(bottom.contentHeight() - bottom.viewport().height(), state.scroll(), .01f);
        assertEquals(bottom.viewport().y() + bottom.viewport().height(), bottom.thumb().y() + bottom.thumb().height(), .01f);
        state.wheel(bottom, x, y, -100);
        var bind = control(ClickGuiState.Kind.BIND, null);
        click(bind);
        state.key('\0', Keyboard.KEY_RSHIFT);
        assertSame(module, state.binding());
        assertEquals(0, module.getKey());
        assertSame(module, state.binding());
        assertFalse(state.key('\0', Keyboard.KEY_ESCAPE));
        assertNull(state.binding());
        click(bind);
        state.key('r', Keyboard.KEY_R);
        assertEquals(Keyboard.KEY_R, module.getKey());
        click(bind);
        state.releaseInput();
        state.click(layout(), 2, 2, 0);
        assertEquals(Keyboard.KEY_R, module.getKey());
        assertNull(state.hit(bottom, bottom.viewport().x() + 10, bottom.viewport().y() - 1));
    }

    @Test public void escapeUnbindsAnAlreadyBoundModuleWithoutClosingTheScreen() {
        openSettings();
        module.setKey(Keyboard.KEY_R);
        click(control(ClickGuiState.Kind.BIND, null));
        assertFalse(state.key('\0', Keyboard.KEY_ESCAPE));
        assertEquals(0, module.getKey());
        assertNull(state.binding());
        assertTrue(state.key('\0', Keyboard.KEY_ESCAPE));
    }

    @Test public void bindSizingUsesTheCurrentLabelAndSharesItsWidthWithHitTesting() {
        var unbound = state.layout(700, 800, text -> text.length() * 8d);
        var bind = unbound.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.BIND).findFirst().orElseThrow();
        assertEquals(48, bind.bounds().width(), .01f);
        assertEquals("Bind", state.bindLabel(module));
        click(bind);
        var capture = state.layout(700, 800, text -> text.length() * 8d);
        var captureButton = control(ClickGuiState.Kind.BIND, null);
        assertTrue(captureButton.bounds().width() > bind.bounds().width());
        assertEquals("Press a key…", state.bindLabel(module));
        assertEquals(ClickGuiState.Kind.BIND, state.hit(capture, captureButton.bounds().x() + captureButton.bounds().width() - 1,
                captureButton.bounds().y() + 10).kind());
        state.key('r', Keyboard.KEY_R);
        state.layout(700, 800, text -> text.length() * 8d);
        var bound = control(ClickGuiState.Kind.BIND, null);
        assertEquals("R", state.bindLabel(module));
        assertTrue(bound.bounds().width() < captureButton.bounds().width());
        var more = control(ClickGuiState.Kind.MORE, null);
        assertEquals(more.bounds().x() + more.bounds().width() + 8, bound.bounds().x(), .01f);
        click(bound);
        state.click(layout(), bound.bounds().x() + 2, bound.bounds().y() + 2, 1);
        assertEquals("M2", state.bindLabel(module));
        state.layout(700, 800, text -> text.length() * 8d);
        assertTrue(control(ClickGuiState.Kind.BIND, null).bounds().width() > bound.bounds().width());
        module.setKey(0);
        state.layout(700, 800, text -> 10000);
        assertEquals(110, control(ClickGuiState.Kind.BIND, null).bounds().width(), .01f);
    }

    @Test public void moreOwnsInputAndCancelDiscardsItsDraftOnEscape() {
        expand(control(ClickGuiState.Kind.MODULE, null));
        click(control(ClickGuiState.Kind.MORE, null));
        assertNotNull(state.options());
        var options = state.options();
        var lock = options.layout(700, 800).controls().stream().filter(c -> c.kind() == ModuleOptionsState.Kind.LOCK).findFirst().orElseThrow();
        state.click(layout(), lock.bounds().x() + 4, lock.bounds().y() + 12, 0);
        assertTrue(options.locked());
        assertFalse(module.isLocked());
        float before = state.scroll();
        state.wheel(layout(), layout().viewport().x(), layout().viewport().y() + 20, 100);
        assertEquals(before, state.scroll(), .01f);
        assertFalse(state.key('\0', Keyboard.KEY_ESCAPE));
        assertNull(state.options());
        assertFalse(module.isLocked());
        click(control(ClickGuiState.Kind.MORE, null));
        state.releaseInput();
        assertNull(state.options());
        assertFalse(module.isEnabled());
    }

    @Test public void focusLossKeepsPresentedPageAndDraft() {
        openSettings();
        assertTrue(layout().controls().stream().noneMatch(c -> c.kind() == ClickGuiState.Kind.SEARCH));
        state.cancelCapture();
        var slider = control(ClickGuiState.Kind.SLIDER, aps);
        state.click(layout(), slider.bounds().x() + 10, slider.bounds().y() + 10, 0);
        Integer dragged = aps.getValue();
        var frozen = layout();
        state.cancelCapture();
        state.drag(frozen, frozen.viewport().x() + frozen.viewport().width(), 0);
        assertEquals(dragged, aps.getValue());
        state.wheel(layout(), layout().viewport().x() + 20, layout().viewport().y() + 20, -100);
        click(control(ClickGuiState.Kind.BIND, null));
        assertSame(module, state.binding());
        state.cancelCapture();
        assertNull(state.binding());
        assertEquals(0, module.getKey());
        click(control(ClickGuiState.Kind.MORE, null));
        var options = state.options();
        var lock = options.layout(700, 800).controls().stream().filter(c -> c.kind() == ModuleOptionsState.Kind.LOCK).findFirst().orElseThrow();
        state.click(layout(), lock.bounds().x() + 4, lock.bounds().y() + 12, 0);
        assertTrue(options.locked());
        state.cancelCapture();
        assertSame(options, state.options());
        assertTrue(options.locked());
        assertFalse(module.isLocked());
    }

    @Test public void focusLossKeepsTheOpenClientPage() {
        var client = layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CATEGORY
                && c.index() == ClickGuiState.CLIENT_CATEGORY).findFirst().orElseThrow();
        click(client);
        assertEquals("Client", state.categoryName());
        var card = layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CLIENT).findFirst().orElseThrow();
        state.click(layout(), card.bounds().x() + 8, card.bounds().y() + 12, 0);
        assertTrue(layout().controls().stream().anyMatch(c -> c.kind() == ClickGuiState.Kind.BACK));
        state.cancelCapture();
        var kept = layout();
        assertTrue(kept.controls().stream().anyMatch(c -> c.kind() == ClickGuiState.Kind.BACK));
        assertTrue(kept.controls().stream().noneMatch(c -> c.kind() == ClickGuiState.Kind.CLIENT));
        assertEquals("Client", state.categoryName());
    }

    @Test public void resizedLayoutReanchorsTheOpenModeMenu() {
        openSettings();
        click(control(ClickGuiState.Kind.PROPERTY, mode));
        assertSame(mode, state.dropdown());
        var resized = state.layout(900, 700);
        var popup = state.dropdownBounds(resized);
        var row = resized.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.PROPERTY && c.property() == mode).findFirst().orElseThrow();
        assertSame(mode, state.dropdown());
        assertEquals(row.bounds().x() + row.bounds().width() - popup.width(), popup.x(), .01f);
        assertTrue(popup.x() >= 12 && popup.x() + popup.width() <= resized.width() - 12);
        assertEquals(row.bounds().y() + 34, popup.y(), .01f);
    }

    @Test public void clientCategoryHasNoSearchBarAndDoesNotLeakSettingsIntoModules() {
        var client = layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CATEGORY && c.index() == ClickGuiState.CLIENT_CATEGORY).findFirst().orElseThrow();
        click(client);
        assertEquals("Client", state.categoryName());
        assertTrue(layout().cards().isEmpty());
        assertEquals(6, layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CLIENT).count());
        assertTrue(layout().controls().stream().noneMatch(c -> c.kind() == ClickGuiState.Kind.SEARCH));
        state.pasteSearch("nothing\n");
        assertEquals("", state.query());
        assertFalse(state.searching());
        assertEquals(6, layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CLIENT).count());
        assertTrue(state.key('\0', Keyboard.KEY_ESCAPE));
        float fit = ClickGuiState.fit(320, 240);
        var small = state.layout(320 / fit, 240 / fit);
        assertTrue(small.dock().y() + small.dock().height() <= small.height() - 12 / fit + .1f);
    }

    @Test public void unavailableClientSettingStaysVisibleDisabledAndKeepsItsValue() {
        ClientSettings client = new ClientSettings();
        var properties = new PropertyManager();
        var state = new ClickGuiState(new ModuleManager(properties), properties, client.properties());
        var layout = state.layout(700, 800);
        var clientCategory = layout.controls().stream()
                .filter(c -> c.kind() == ClickGuiState.Kind.CATEGORY && c.index() == ClickGuiState.CLIENT_CATEGORY)
                .findFirst().orElseThrow();
        state.click(layout, clientCategory.bounds().x() + 4, clientCategory.bounds().y() + 12, 0);
        layout = state.layout(700, 800);
        var interactions = layout.controls().stream()
                .filter(c -> c.kind() == ClickGuiState.Kind.CLIENT
                        && c.index() == ClientSettings.Page.INTERACTIONS.ordinal())
                .findFirst().orElseThrow();
        state.click(layout, interactions.bounds().x() + 8, interactions.bounds().y() + 12, 0);

        state.frame(1_000_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        assertEquals(0, state.settingAvailability(client.optimizedBlockHits), .001f);
        client.itemUseAnimations.setValue(false);
        client.optimizedBlockHits.setValue(false);
        state.frame(1_090_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        assertEquals(0, state.settingAvailability(client.optimizedBlockHits), .001f);
        state.frame(1_180_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        float enabling = state.settingAvailability(client.optimizedBlockHits);
        assertTrue("Availability animates toward enabled", enabling > 0 && enabling < 1);
        state.frame(1_270_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        assertEquals(1, state.settingAvailability(client.optimizedBlockHits), .001f);

        client.itemUseAnimations.setValue(true);
        state.frame(1_270_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        assertEquals(1, state.settingAvailability(client.optimizedBlockHits), .001f);
        state.frame(1_360_000_000L, myau.render.ui.UiMotion.Mode.FULL);
        float disabling = state.settingAvailability(client.optimizedBlockHits);
        assertTrue("Availability animates back toward disabled", disabling > 0 && disabling < 1);
        layout = state.layout(700, 800);
        var setting = layout.controls().stream()
                .filter(c -> c.kind() == ClickGuiState.Kind.PROPERTY && c.property() == client.optimizedBlockHits)
                .findFirst().orElseThrow();
        assertFalse("Unavailable settings remain visible but are disabled", setting.enabled());
        assertFalse("The saved choice is preserved", client.optimizedBlockHits.getValue());
        float x = setting.bounds().x() + 10, y = setting.bounds().y() + 10;
        assertNull("Disabled settings cannot be hit", state.hit(layout, x, y));
        state.click(layout, x, y, 0);
        assertFalse(client.optimizedBlockHits.getValue());

        client.itemUseAnimations.setValue(false);
        layout = state.layout(700, 800);
        setting = layout.controls().stream()
                .filter(c -> c.kind() == ClickGuiState.Kind.PROPERTY && c.property() == client.optimizedBlockHits)
                .findFirst().orElseThrow();
        assertTrue("The setting is enabled again when available", setting.enabled());
        state.click(layout, setting.bounds().x() + 10, setting.bounds().y() + 10, 0);
        assertTrue(client.optimizedBlockHits.getValue());
    }

    @Test public void reopeningReturnsToTheCategoryCardSectionAndClientPageLeftBehind() {
        var memory = new ClickGuiMemory();
        var properties = new PropertyManager();
        var modules = new ModuleManager(properties);
        modules.register(module);
        List<Property<?>> moduleProperties = List.of(mode, rmb, aps);
        properties.register(module, moduleProperties);
        for (Property<?> property : moduleProperties) property.setOwner(module);
        var settings = new myau.config.ClientSettings().properties().stream()
                .filter(p -> p.getName().equals("reduce-motion")).toList();

        state = new ClickGuiState(modules, properties, settings, memory);
        int dock = module.category().ordinal();
        click(layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CATEGORY && c.index() == dock)
                .findFirst().orElseThrow());
        expand(control(ClickGuiState.Kind.MODULE, null));
        click(control(ClickGuiState.Kind.SECTION, null));
        String section = control(ClickGuiState.Kind.PROPERTY, mode).section().title();
        state.teardown();

        state = new ClickGuiState(modules, properties, settings, memory);
        assertEquals(dock, state.category());
        assertEquals(ClickGuiState.label(module.category().name()), state.categoryName());
        assertTrue("the opened card reopens", state.expanded(layout().cards().getFirst().entry()));
        assertEquals(section, control(ClickGuiState.Kind.PROPERTY, mode).section().title());

        click(control(ClickGuiState.Kind.SECTION, null));
        assertFalse(layout().controls().stream().anyMatch(c -> c.property() == aps));
        state.teardown();
        state = new ClickGuiState(modules, properties, settings, memory);
        assertTrue("the collapsed section stays collapsed", layout().controls().stream().noneMatch(c -> c.property() == aps));

        click(layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CATEGORY
                && c.index() == ClickGuiState.CLIENT_CATEGORY).findFirst().orElseThrow());
        var card = layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CLIENT
                && ClickGuiState.sectionTitle(c.section()).equals("Theming")).findFirst().orElseThrow();
        state.click(layout(), card.bounds().x() + 12, card.bounds().y() + 12, 0);
        assertEquals("Theming", layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.PROPERTY)
                .findFirst().orElseThrow().section().title());
        state.teardown();

        state = new ClickGuiState(modules, properties, settings, memory);
        assertEquals("Client", state.categoryName());
        assertTrue("the Client sub-page reopens", layout().controls().stream().anyMatch(c -> c.kind() == ClickGuiState.Kind.BACK));
        assertEquals("Theming", layout().controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.PROPERTY)
                .findFirst().orElseThrow().section().title());
    }
}
