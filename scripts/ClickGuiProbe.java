package myau;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import myau.platform.GlfwProbeContext;
import myau.render.clickgui.ClickGuiScene;
import myau.render.clickgui.ClickGuiState;
import myau.render.clickgui.ModuleOptionsState;
import myau.platform.Keyboard;
import myau.render.ui.UiRenderer;
import myau.render.ui.UiMotion;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** Real ClickGUI shaders, fonts and inputs in a hidden framebuffer; no game or installed config. */
public final class ClickGuiProbe {
    private static final int WIDTH = 1000, HEIGHT = 900;
    private static long probeTime=1_000_000_000L;
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length == 0 ? "target/clickgui" : args[0]);
        Files.createDirectories(output);
        Myau.initializeServices(Files.createTempDirectory("myau-clickgui-probe-"), Runnable::run);
        try (GlfwProbeContext context = new GlfwProbeContext(WIDTH, HEIGHT); UiRenderer ui = new UiRenderer()) {
            OpenGlHelper.initializeTextures();
            ClickGuiState state = new ClickGuiState(Myau.modules(), Myau.properties(), Myau.settings().properties());
            ClickGuiScene scene = new ClickGuiScene();
            if (args.length > 1 && args[1].equals("--module-card-buttons-only")) {
                checkModuleCardButtons(ui, scene, output);
                System.out.println("Module card buttons probe passed: " + GL11.glGetString(GL11.GL_RENDERER));
                return;
            }
            if (args.length > 1 && args[1].equals("--module-options-only")) {
                checkModuleOptions(ui,scene,output);
                checkPolicyOverrides(ui,scene,output);
                checkScalarOverrides(ui,scene,output);
                System.out.println("Module Options probe passed: "+GL11.glGetString(GL11.GL_RENDERER));
                return;
            }
            require(state.layout(WIDTH,HEIGHT).cards().stream().noneMatch(ClickGuiState.Card::expanded),
                    "modules must start collapsed");
            render(ui, scene, state, 1, output.resolve("clickgui-default.png"));
            openAura(state);
            require(state.layout(WIDTH,HEIGHT).groups().stream().filter(g -> !g.section().title().isEmpty())
                    .noneMatch(ClickGuiState.Group::expanded),"sections must start collapsed");
            render(ui, scene, state, 1, output.resolve("clickgui-sections-collapsed.png"));
            openAutoblock(state);
            render(ui, scene, state, 1, output.resolve("clickgui.png"));
            render(ui, scene, state, 1, output.resolve("clickgui-warm.png"));
            int masks = ui.maskUploads(), images = ui.imageUploads();
            render(ui, scene, state, 1, output.resolve("clickgui-warm.png"));
            require(ui.maskUploads() == masks && ui.imageUploads() == images, "warm frames must reuse text and icon uploads");
            var layout = state.layout(WIDTH, HEIGHT);
            render(ui,scene,state,1,output.resolve("clickgui-tooltip-delay.png"),layout.dock().x()+32,layout.dock().y()+32);
            render(ui,scene,state,1,output.resolve("clickgui-tooltip.png"),layout.dock().x()+32,layout.dock().y()+32);
            var module = layout.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.MODULE).findFirst().orElseThrow();
            var card = layout.cards().stream().filter(c -> c.entry() == module.entry()).findFirst().orElseThrow().bounds();
            render(ui, scene, state, 1, output.resolve("clickgui-module-hover.png"), module.bounds().x()+60, module.bounds().y()+20);
            unchangedOutside(output.resolve("clickgui.png"),output.resolve("clickgui-module-hover.png"),card);
            require(module.bounds().width() < card.width(), "the module title leaves the buttons in the same card");
            require(hoverOutlineAt(output.resolve("clickgui-module-hover.png"), card.x() + card.width() - 1, card.y() + 20),
                    "module hover outline wraps the whole card");
            require(!hoverOutlineAt(output.resolve("clickgui-module-hover.png"), module.bounds().x() + module.bounds().width(), card.y() + 20),
                    "module hover outline does not stop at the title control");
            var rmb = layout.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.PROPERTY
                    && c.property().getName().equals("auto-block-require-press")).findFirst().orElseThrow();
            render(ui, scene, state, 1, output.resolve("clickgui-rmb-hover.png"), rmb.bounds().x()+20, rmb.bounds().y()+12);
            unchangedOutside(output.resolve("clickgui.png"),output.resolve("clickgui-rmb-hover.png"),rmb.bounds());
            ClickGuiState scrolled = new ClickGuiState(Myau.modules(), Myau.properties(), Myau.settings().properties());
            openAura(scrolled);
            openAutoblock(scrolled);
            scrolled.wheel(scrolled.layout(WIDTH,HEIGHT),layout.viewport().x()+40,layout.viewport().y()+40,5);
            render(ui, scene, scrolled, 1, output.resolve("clickgui-scrolled.png"));
            var mode = layout.controls().stream().filter(c -> c.property() != null
                    && c.property().getName().equals("auto-block") && c.kind() == ClickGuiState.Kind.PROPERTY).findFirst().orElseThrow();
            state.click(layout, mode.bounds().x() + mode.bounds().width() - 24, mode.bounds().y() + 12, 0);
            require(state.dropdown() != null, "mode value opens its popup");
            render(ui, scene, state, 1, output.resolve("clickgui-dropdown.png"));
            var popup = state.dropdownBounds(layout);
            state.click(layout, popup.x() + 20, popup.y() + 10, 0);
            require(state.dropdown() == null, "choice closes popup");
            layout = state.layout(WIDTH, HEIGHT);
            var header = layout.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.SECTION).findFirst().orElseThrow();
            float before = layout.contentHeight();
            float expandedHeight = layout.groups().stream().filter(g -> g.section() == header.section()).findFirst().orElseThrow().bounds().height();
            state.click(layout, header.bounds().x() + 20, header.bounds().y() + 12, 0);
            var collapsed = state.layout(WIDTH, HEIGHT);
            float collapsedHeight = collapsed.groups().stream().filter(g -> g.section() == header.section()).findFirst().orElseThrow().bounds().height();
            require(expandedHeight > collapsedHeight && Math.abs(before - collapsed.contentHeight() - (expandedHeight - collapsedHeight)) < .01,
                    "section collapse closes exactly its expanded layout gap");
            render(ui, scene, state, 1, output.resolve("clickgui-collapsed.png"));
            for (int scale : new int[]{2, 4}) render(ui, scene, state, scale, output.resolve("clickgui-scale" + scale + ".png"));
            checkAutoblockDebugging(ui, scene, output);
            checkModuleOptions(ui, scene, output);
            checkFocusLoss(ui, scene, output);
            checkMotion(ui,output);
            checkModeDropdownGap(ui, scene, output);
            checkSectionHeaderGap(ui, scene, output);
            checkClientPages(ui, scene, output);
            checkPolicyOverrides(ui, scene, output);
            checkPropertyRowAlignment(ui, scene, output);
            checkModuleCardButtons(ui, scene, output);
            checkScalarOverrides(ui, scene, output);
            state.releaseInput();
            require(state.binding() == null && state.dropdown() == null && !state.searching(), "input teardown");
            System.out.println("ClickGUI probe passed: " + GL11.glGetString(GL11.GL_RENDERER));
            System.out.println(ui.stats());
        } finally { Myau.shutdown(); }
    }

    private static void checkScalarOverrides(UiRenderer ui, ClickGuiScene scene, Path output) throws Exception {
        var number=new myau.config.SharedSetting<>("number","Number",client->3,json->{
            if(!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException("Expected 0-10");
            int value=json.getAsBigDecimal().intValueExact();
            if(value<0 || value>10) throw new IllegalArgumentException("Expected 0-10");
            return value;
        },com.google.gson.JsonPrimitive::new,0,java.util.List.of());
        var text=new myau.config.SharedSetting<>("text","Text",client->"inherited",json->{
            if(!json.isJsonPrimitive() || !json.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("Expected text");
            return json.getAsString();
        },com.google.gson.JsonPrimitive::new,"",java.util.List.of());
        class Consumer extends myau.module.Module {
            Consumer() {super("Aura",false);useClientSettings(number,text);}
        }
        var properties=new myau.property.PropertyManager();
        var modules=new myau.module.ModuleManager(properties);
        var module=new Consumer();modules.register(module);
        for(int scale:new int[]{1,2,4}) {
            module.setSharedOverrides(new myau.config.SettingOverrides());
            var state=new ClickGuiState(modules,properties,java.util.List.of());openAura(state);
            var more=control(state,ClickGuiState.Kind.MORE);
            state.click(state.layout(WIDTH,HEIGHT),more.bounds().x()+12,more.bounds().y()+12,0);
            clickOption(state,ModuleOptionsState.Kind.OVERRIDES);
            clickOption(state,ModuleOptionsState.Kind.SEARCH);state.pasteSearch("Number");state.key('\0',Keyboard.KEY_RETURN);
            clickOption(state,ModuleOptionsState.Kind.INHERIT);clickOption(state,ModuleOptionsState.Kind.VALUE);
            render(ui,scene,state,scale,output.resolve("client-scalar-selected-scale"+scale+".png"));
            state.pasteSearch("11");state.key('\0',Keyboard.KEY_RETURN);
            require(state.options().valueError().equals("Expected 0-10"),"invalid scalar reports codec validation");
            render(ui,scene,state,scale,output.resolve("client-scalar-invalid-scale"+scale+".png"));
            state.key('\0',Keyboard.KEY_ESCAPE);clickOption(state,ModuleOptionsState.Kind.VALUE);
            state.pasteSearch("0");clickOption(state,ModuleOptionsState.Kind.SAVE);
            require(!module.sharedOverrides().has(number),"scalar Save stages without committing");
            clickOption(state,ModuleOptionsState.Kind.OVERRIDES);
            clickOption(state,ModuleOptionsState.Kind.SEARCH);state.pasteSearch("Text");state.key('\0',Keyboard.KEY_RETURN);
            clickOption(state,ModuleOptionsState.Kind.INHERIT);clickOption(state,ModuleOptionsState.Kind.VALUE);
            state.key('\0',Keyboard.KEY_BACK);state.key('\0',Keyboard.KEY_RETURN);
            render(ui,scene,state,scale,output.resolve("client-scalar-empty-scale"+scale+".png"));
            clickOption(state,ModuleOptionsState.Kind.SAVE);clickOption(state,ModuleOptionsState.Kind.APPLY);
            require(module.sharedOverrides().value(number)==0,"Apply retains explicit zero");
            require(module.sharedOverrides().value(text).isEmpty(),"Apply retains explicit empty text");
            state.releaseInput();
        }
    }

    private static void checkPolicyOverrides(UiRenderer ui, ClickGuiScene scene, Path output) throws Exception {
        var module=Myau.modules().getModule(myau.module.modules.combat.Aura.class);
        var setting=myau.config.ClientSettings.ALLOW_MODULES_ON_OVERLAYS;
        var original=module.sharedOverrides();
        try {
            for(int scale:new int[]{1,2,4}) {
                var cleared=module.sharedOverrides();cleared.inherit(setting);module.setSharedOverrides(cleared);
                var state=new ClickGuiState(Myau.modules(),Myau.properties(),Myau.settings().properties());
                openAura(state);
                float fit=ClickGuiState.fit(WIDTH/(float)scale,HEIGHT/(float)scale);
                float width=WIDTH/(scale*fit),height=HEIGHT/(scale*fit);
                var layout=state.layout(width,height);
                layout=state.layout(width,height);
                var more=control(layout,ClickGuiState.Kind.MORE,"Aura");
                state.click(layout,more.bounds().x()+12,more.bounds().y()+12,0);
                clickOption(state,ModuleOptionsState.Kind.OVERRIDES);
                require(state.options().policies(),"More opens Client overrides");
                state.pasteSearch("Allow modules");state.key('\0',Keyboard.KEY_RETURN);
                render(ui,scene,state,scale,output.resolve("client-overrides-inherited-scale"+scale+".png"));
                clickOption(state,ModuleOptionsState.Kind.INHERIT);
                clickOption(state,ModuleOptionsState.Kind.VALUE);
                render(ui,scene,state,scale,output.resolve("client-overrides-local-scale"+scale+".png"));
                clickOption(state,ModuleOptionsState.Kind.SAVE);
                require(!module.sharedOverrides().has(setting),"nested Save does not commit module overrides");
                clickOption(state,ModuleOptionsState.Kind.APPLY);
                require(module.sharedOverrides().has(setting),"Apply commits the override");
                state.releaseInput();
            }
        } finally {module.setSharedOverrides(original);}
    }

    /** The module card keeps only its bind and options buttons; the title opens the settings. */
    private static void checkModuleCardButtons(UiRenderer ui, ClickGuiScene scene, Path output) throws Exception {
        for (int scale : new int[]{1, 2, 4}) {
            ClickGuiState state = new ClickGuiState(Myau.modules(), Myau.properties(), Myau.settings().properties());
            float fit = ClickGuiState.fit(WIDTH / (float) scale, HEIGHT / (float) scale);
            float width = WIDTH / (scale * fit), height = HEIGHT / (scale * fit);
            // The first frame measures the bind labels; later layouts reuse those widths.
            render(ui, scene, state, scale, output.resolve("module-card-scale" + scale + ".png"));
            var layout = state.layout(width, height);
            var title = control(layout, ClickGuiState.Kind.MODULE, "Aura");
            var card = layout.cards().stream().filter(c -> c.entry() == title.entry()).findFirst().orElseThrow().bounds();
            var bind = control(layout, ClickGuiState.Kind.BIND, "Aura").bounds();
            var more = control(layout, ClickGuiState.Kind.MORE, "Aura").bounds();
            require(card.x() + card.width() - bind.x() - bind.width() == 7,
                    "the bind button keeps the card's right padding");
            require(bind.x() - more.x() - more.width() == 8, "the options button precedes the bind button");
            require(title.bounds().width() < card.width(), "the module title leaves the buttons in the same card");
            require(layout.controls().stream().filter(c -> c.entry() == title.entry())
                            .allMatch(c -> c.kind() == ClickGuiState.Kind.MODULE || c.kind() == ClickGuiState.Kind.MORE
                                    || c.kind() == ClickGuiState.Kind.BIND),
                    "the module card keeps only its title, options and bind controls");
            require(state.optionsButtonAlpha(title.entry()) == 0, "collapsed module options are hidden");
            require(!control(layout, ClickGuiState.Kind.MORE, "Aura").enabled(), "collapsed options reject input");
            state.click(layout, title.bounds().x() + 16, title.bounds().y() + 16, 1);
            require(expanded(state, width, height, title.entry()), "right click expands the module settings");
            Path hover = output.resolve("module-card-hover-scale" + scale + ".png");
            render(ui, scene, state, scale, hover, more.x() + 10, more.y() + 12);
            state.click(state.layout(width, height), title.bounds().x() + 16, title.bounds().y() + 16, 1);
            require(!expanded(state, width, height, title.entry()), "right click collapses the module settings");
            long now = 30_000_000_000L;
            state.frame(now, UiMotion.Mode.FULL);
            state.frame(now + 180_000_000L, UiMotion.Mode.FULL);
            layout = state.layout(width, height);
            state.click(layout, title.bounds().x() + 16, title.bounds().y() + 16, 1);
            renderAt(ui, scene, state, scale, output.resolve("module-options-opening-scale" + scale + ".png"), -1, -1, now + 180_000_000L);
            require(state.optionsButtonAlpha(title.entry()) == 0, "options start transparent");
            state.frame(now + 255_000_000L, UiMotion.Mode.FULL);
            renderAt(ui, scene, state, scale, output.resolve("module-options-fade-in-scale" + scale + ".png"), -1, -1, now + 255_000_000L);
            require(Math.abs(state.optionsButtonAlpha(title.entry()) - .5f) < .001f, "options fade in halfway");
            state.frame(now + 400_000_000L, UiMotion.Mode.FULL);
            renderAt(ui, scene, state, scale, output.resolve("module-options-visible-scale" + scale + ".png"), -1, -1, now + 400_000_000L);
            layout = state.layout(width, height);
            state.click(layout, title.bounds().x() + 16, title.bounds().y() + 16, 1);
            state.frame(now + 475_000_000L, UiMotion.Mode.FULL);
            renderAt(ui, scene, state, scale, output.resolve("module-options-fade-out-scale" + scale + ".png"), -1, -1, now + 475_000_000L);
            require(Math.abs(state.optionsButtonAlpha(title.entry()) - .5f) < .001f, "options fade out halfway");
            require(!control(state.layout(width, height), ClickGuiState.Kind.MORE, "Aura").enabled(), "fading-out options reject input");
            state.frame(now + 650_000_000L, UiMotion.Mode.FULL);
            renderAt(ui, scene, state, scale, output.resolve("module-options-hidden-scale" + scale + ".png"), -1, -1, now + 650_000_000L);
            require(state.optionsButtonAlpha(title.entry()) == 0, "options finish hidden");
            state.releaseInput();
        }
    }

    private static boolean expanded(ClickGuiState state, float width, float height, ClickGuiState.Entry entry) {
        return state.layout(width, height).cards().stream().filter(c -> c.entry() == entry)
                .findFirst().orElseThrow().expanded();
    }

    private static ClickGuiState.Control control(ClickGuiState.Layout layout, ClickGuiState.Kind kind, String title) {
        return layout.controls().stream().filter(c -> c.kind() == kind && c.entry().title().equals(title))
                .findFirst().orElseThrow();
    }

    private static void checkModeDropdownGap(UiRenderer ui, ClickGuiScene scene, Path output) throws Exception {
        var aura = Myau.modules().getModule(myau.module.modules.combat.Aura.class);
        for (int scale : new int[]{1, 2, 4}) {
            aura.mode.setValue(0);
            ClickGuiState state = new ClickGuiState(Myau.modules(), Myau.properties(), Myau.settings().properties());
            openAura(state);
            float fit = ClickGuiState.fit(WIDTH / (float) scale, HEIGHT / (float) scale);
            float width = WIDTH / (scale * fit), height = HEIGHT / (scale * fit);
            var layout = state.layout(width, height);
            var mode = layout.controls().stream().filter(c -> c.property() == aura.mode).findFirst().orElseThrow();
            int steps = Math.max(0, (int) Math.ceil((mode.bounds().y() - layout.viewport().y() - 40) / 42));
            state.wheel(layout, layout.viewport().x() + 20, layout.viewport().y() + 20, steps);
            layout = state.layout(width, height);
            mode = layout.controls().stream().filter(c -> c.property() == aura.mode).findFirst().orElseThrow();
            float x = mode.bounds().x() + mode.bounds().width() - 20, y = mode.bounds().y() + 12;
            require(state.hit(layout, x, y).property() == aura.mode, "two-choice mode is visible and clickable");
            state.click(layout, x, y, 0);
            var popup = state.dropdownBounds(layout);
            require(popup.height() == 68, "two 28 px choices, 4 px row gap and matching 4 px outer padding");
            render(ui, scene, state, scale, output.resolve("clickgui-dropdown-two-scale" + scale + ".png"),
                    popup.x() + 20, popup.y() + 48);
            state.click(layout, popup.x() + 20, popup.y() + popup.height() - 5, 0);
            require(state.dropdown() == null && aura.mode.getValue() == 1, "last visible choice selects Switch");
            state.click(layout, x, y, 0);
            state.key('\0', Keyboard.KEY_UP);
            state.key('\0', Keyboard.KEY_RETURN);
            require(state.dropdown() == null && aura.mode.getValue() == 0, "arrows and Enter select Single");
            state.click(layout, x, y, 0);
            require(!state.key('\0', Keyboard.KEY_ESCAPE) && state.dropdown() == null, "Escape dismisses only dropdown");
            state.click(layout, x, y, 0);
            popup = state.dropdownBounds(layout);
            state.click(layout, popup.x() + 20, popup.y() + popup.height() - 2, 0);
            require(state.dropdown() == null && aura.mode.getValue() == 0, "bottom padding cannot select Switch");
            state.releaseInput();
        }
    }

    private static void checkSectionHeaderGap(UiRenderer ui, ClickGuiScene scene, Path output) throws Exception {
        for (int scale : new int[]{1, 2, 4}) {
            ClickGuiState state = new ClickGuiState(Myau.modules(), Myau.properties(), Myau.settings().properties());
            float fit = ClickGuiState.fit(WIDTH / (float) scale, HEIGHT / (float) scale);
            float width = WIDTH / (scale * fit), height = HEIGHT / (scale * fit);
            openAura(state);
            var sections = state.layout(width, height).groups().stream().map(ClickGuiState.Group::section)
                    .filter(s -> !s.title().isEmpty()).toList();
            require(sections.size() == 3, "shared section fixtures cover module headers");
            for (var section : sections) {
                var layout = state.layout(width, height);
                var header = layout.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.SECTION && c.section() == section)
                        .findFirst().orElseThrow();
                String name = section.title().toLowerCase(java.util.Locale.ROOT).replace(' ', '-');
                Path hoverCapture = output.resolve("section-" + name + "-hover-scale" + scale + ".png");
                render(ui, scene, state, scale, hoverCapture,
                        header.bounds().x() + 20, header.bounds().y() + 16);
                BufferedImage image = ImageIO.read(hoverCapture.toFile());
                int buttonX = (int) ((header.bounds().x() + 6) * scale * fit);
                int titleAreaX = (int) ((header.bounds().x() + 31) * scale * fit);
                int sampleY = (int) ((header.bounds().y() + 7) * scale * fit);
                require(image.getRGB(buttonX, sampleY) != image.getRGB(titleAreaX, sampleY),
                        section.title() + " has a visually distinct disclosure segment");
                state.releaseInput();
                boolean focused = false;
                for (int tab = 0; tab < layout.controls().size(); tab++) {
                    state.key('\0', Keyboard.KEY_TAB);
                    if (state.hover(header) == 1) { focused = true; break; }
                }
                require(focused, "Tab reaches " + section.title());
                render(ui, scene, state, scale, output.resolve("section-" + name + "-focus-scale" + scale + ".png"));
                state.key('\0', Keyboard.KEY_RETURN);
                require(state.expanded(section), "Enter expands " + section.title());
                render(ui, scene, state, scale, output.resolve("section-" + name + "-expanded-hover-scale" + scale + ".png"),
                        header.bounds().x() + 20, header.bounds().y() + 16);
                state.key('\0', Keyboard.KEY_SPACE);
                require(!state.expanded(section), "Space collapses " + section.title());
                state.releaseInput();
                layout = state.layout(width, height);
                state.click(layout, header.bounds().x() + header.bounds().width() - 12, header.bounds().y() + 16, 0);
                require(state.expanded(section), "disclosure click expands " + section.title());
                state.click(state.layout(width, height), header.bounds().x() + 20, header.bounds().y() + 16, 0);
                require(!state.expanded(section), "label click collapses " + section.title());
            }
            state.releaseInput();
        }
    }

    private static void checkClientPages(UiRenderer ui, ClickGuiScene scene, Path output) throws Exception {
        for (int scale : new int[]{1, 2, 4}) {
            ClickGuiState state = new ClickGuiState(Myau.modules(), Myau.properties(), Myau.settings().properties());
            float fit = ClickGuiState.fit(WIDTH / (float) scale, HEIGHT / (float) scale);
            float width = WIDTH / (scale * fit), height = HEIGHT / (scale * fit);
            var layout = state.layout(width, height);
            var category = layout.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CATEGORY && c.index() == ClickGuiState.CLIENT_CATEGORY)
                    .findFirst().orElseThrow();
            state.click(layout, category.bounds().x() + 24, category.bounds().y() + 24, 0);
            render(ui, scene, state, scale, output.resolve("clickgui-client-menu-scale" + scale + ".png"));
            var expected=java.util.Arrays.stream(myau.config.ClientSettings.Page.values()).map(myau.config.ClientSettings.Page::title).toList();
            require(state.layout(width,height).controls().stream().filter(c->c.kind()==ClickGuiState.Kind.CLIENT)
                    .map(c->c.section().title()).toList().equals(expected),"Client pages retain their specified order");
            for(int index=0;index<expected.size();index++) {
                final int selected=index;
                var menu=state.layout(width,height);
                var card=menu.controls().stream().filter(c->c.kind()==ClickGuiState.Kind.CLIENT&&c.index()==selected).findFirst().orElseThrow();
                state.click(menu,card.bounds().x()+20,card.bounds().y()+20,0);
                var page=state.layout(width,height);
                require(page.cards().isEmpty()&&page.controls().stream().noneMatch(c->c.kind()==ClickGuiState.Kind.SECTION),
                        "Client pages reuse the unboxed settings layout");
                var rows=page.controls().stream().filter(c->c.kind()==ClickGuiState.Kind.PROPERTY).toList();
                if(rows.isEmpty()) require(!state.clientEmptyMessage().isBlank(),"unimplemented pages explain their status");
                else {
                    var row=rows.getFirst();
                    require(state.hit(page,row.bounds().x()+12,row.bounds().y()+12).property()==row.property(),"settings stay interactive");
                }
                var back=page.controls().stream().filter(c->c.kind()==ClickGuiState.Kind.BACK).findFirst().orElseThrow();
                require(back.bounds().x()==page.page().x(),"Back shares the settings surface edge");
                render(ui,scene,state,scale,output.resolve("clickgui-client-page-"+index+"-scale"+scale+".png"));
                if (scale == 1 && expected.get(index).equals("Targeting")) {
                    var settings = Myau.settings();
                    boolean previous = settings.npcDetection.getValue();
                    try {
                        settings.npcDetection.setValue(true);
                        for (var property : java.util.List.of(settings.targetPlayers, settings.npcDetection)) {
                            var current = state.layout(width, height);
                            var branch = current.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.BRANCH
                                    && c.property() == property).findFirst().orElseThrow();
                            state.click(current, branch.bounds().x() + 10, branch.bounds().y() + 10, 0);
                        }
                        var npc = propertyRow(state.layout(width, height), "npc-detection").bounds();
                        render(ui, scene, state, scale, output.resolve("clickgui-nested-settings.png"),
                                npc.x() + 58, npc.y() + 14);
                    } finally {
                        settings.npcDetection.setValue(previous);
                    }
                }
                state.click(page,back.bounds().x()+12,back.bounds().y()+12,0);
                require(state.layout(width,height).controls().stream().filter(c->c.kind()==ClickGuiState.Kind.CLIENT).count()==expected.size(),
                        "Back returns to every category");
            }
            state.releaseInput();
        }
    }

    /** Real pixels at scale 1: value text and toggle check marks centre in their controls. */
    private static void checkPropertyRowAlignment(UiRenderer ui, ClickGuiScene scene, Path output) throws Exception {
        var aura = Myau.modules().getModule(myau.module.modules.combat.Aura.class);
        var block = aura.autoBlock.getValue();
        boolean press = aura.autoBlockRequirePress.getValue(), debugging = aura.debugging.getValue();
        try {
            aura.autoBlock.setValue(0);
            aura.autoBlockRequirePress.setValue(true);
            aura.debugging.setValue(true);
            ClickGuiState state = new ClickGuiState(Myau.modules(), Myau.properties(), Myau.settings().properties());
            openAura(state);
            openAutoblock(state);
            Path file = output.resolve("clickgui-row-alignment.png");
            render(ui, scene, state, 1, file);
            BufferedImage image = ImageIO.read(file.toFile());
            var layout = state.layout(WIDTH, HEIGHT);
            for (String name : new String[]{"auto-block-range", "auto-block"}) {
                var r = propertyRow(layout, name).bounds();
                int[] pill = colorBounds(image, r.x() + r.width() - 150, r.y(), r.x() + r.width(), r.y() + r.height(), 0x181825);
                int[] value = brightBounds(image, pill);
                require(Math.abs(centreY(pill) - centreY(value)) <= 1,
                        name + " value text sits centred in its pill");
                if (!name.equals("auto-block")) {
                    float topInset = pill[1] - r.y();
                    float rightInset = r.x() + r.width() - pill[2] - 1;
                    require(Math.abs(topInset - 7) <= 1 && Math.abs(topInset - rightInset) <= 1,
                            name + " value pill has matching top and right padding");
                }
                if (name.equals("auto-block")) {
                    var header = layout.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.SECTION
                            && c.section() == propertyRow(layout, name).section()).findFirst().orElseThrow().bounds();
                    int[] label = brightBounds(image, header.x() + 34, header.y(),
                            header.x() + header.width(), header.y() + header.height());
                    require(Math.abs(centreY(pill) - centreY(label)) <= 2, "mode pill sits on the header's title line");
                }
            }
            for (String name : new String[]{"auto-block-require-press", "debugging"}) {
                var r = propertyRow(layout, name).bounds();
                int[] box = colorBounds(image, r.x() + r.width() - 32, r.y(), r.x() + r.width(), r.y() + r.height(), 0x181825);
                int[] ink = brightBounds(image, box);
                require(Math.abs((box[0] + box[2]) / 2f - (ink[0] + ink[2]) / 2f) <= 1
                                && Math.abs((box[1] + box[3]) / 2f - (ink[1] + ink[3]) / 2f) <= 1,
                        name + " check mark sits centred in its toggle");
            }
            state.releaseInput();
        } finally {
            aura.autoBlock.setValue(block);
            aura.autoBlockRequirePress.setValue(press);
            aura.debugging.setValue(debugging);
        }
    }

    private static void verifyOptionButtons(UiRenderer ui, ClickGuiState state) {
        var options=state.options();if(options==null)return;
        float reference=new myau.render.serverlist.ServerListState().layout(WIDTH,HEIGHT).scale();
        var font=myau.render.ui.UiDialog.font(myau.render.ui.UiDialog.BUTTON_TEXT.size()*reference/ui.pixelScale(),400);
        var layouts=options.pickerVisible()?java.util.List.of(options.presented(false),options.presented(true)):
                java.util.List.of(options.presented(false));
        for(var layout:layouts)for(var c:layout.controls()) {
            String label=switch(c.kind()) {
                case OVERRIDES -> "Client overrides ("+options.overrideCount()+")";
                case EDIT -> "Edit";case CANCEL -> "Cancel";case APPLY -> "Apply";case SAVE -> "Save";
                case INHERIT -> options.overridden(c.setting())?"Override":"Use Client settings";
                default -> null;
            };
            if(label==null)continue;
            require(Math.abs((c.bounds().width()-ui.textWidth(label,font))*ui.pixelScale()-20*reference)<.1f,"Module Options padding matches Server List on screen: "+c.kind());
            require(Math.abs(c.bounds().height()*ui.pixelScale()-20*reference)<.1f,"Module Options height matches Server List on screen");
            require(c.bounds().x()>=layout.panel().x() && c.bounds().x()+c.bounds().width()<=layout.panel().x()+layout.panel().width(),"Button stays inside its panel");
        }
    }

    private static ClickGuiState.Control propertyRow(ClickGuiState.Layout layout, String name) {
        return layout.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.PROPERTY
                        && c.property() != null && c.property().getName().equals(name))
                .findFirst().orElseThrow();
    }

    /** True when the hover frame paints its outline near the given scale-1 pixel. */
    private static boolean hoverOutlineAt(Path file, float x, float y) throws Exception {
        BufferedImage image = ImageIO.read(file.toFile());
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) {
            int rgb = image.getRGB(Math.round(x) + dx, Math.round(y) + dy) & 0xffffff;
            int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
            if (b > 112 && b - r > 32 && g > 88 && r < 130) return true;
        }
        return false;
    }

    private static int[] colorBounds(BufferedImage image, float x0, float y0, float x1, float y1, int rgb) {
        return bounds(image, x0, y0, x1, y1, value -> value == rgb);
    }

    private static int[] brightBounds(BufferedImage image, int[] area) {
        return brightBounds(image, area[0], area[1], area[2], area[3]);
    }

    private static int[] brightBounds(BufferedImage image, float x0, float y0, float x1, float y1) {
        return bounds(image, x0, y0, x1, y1,
                value -> (value >> 16 & 255) > 200 && (value >> 8 & 255) > 200 && (value & 255) > 200);
    }

    private static float centreY(int[] bounds) {
        return (bounds[1] + bounds[3]) / 2f;
    }

    private static int[] bounds(BufferedImage image, float x0, float y0, float x1, float y1,
                                java.util.function.IntPredicate match) {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1, maxY = -1;
        for (int y = Math.max(0, (int) Math.floor(y0)); y <= Math.min(image.getHeight() - 1, (int) Math.ceil(y1)); y++)
            for (int x = Math.max(0, (int) Math.floor(x0)); x <= Math.min(image.getWidth() - 1, (int) Math.ceil(x1)); x++) {
                if (!match.test(image.getRGB(x, y) & 0xffffff)) continue;
                minX = Math.min(minX, x); minY = Math.min(minY, y);
                maxX = Math.max(maxX, x); maxY = Math.max(maxY, y);
            }
        require(maxX >= 0, "rendered control pixels at " + x0 + "," + y0 + ".." + x1 + "," + y1);
        return new int[]{minX, minY, maxX, maxY};
    }

    private static void checkAutoblockDebugging(UiRenderer ui, ClickGuiScene scene, Path output) throws Exception {
        var aura = Myau.modules().getModule(myau.module.modules.combat.Aura.class);
        require(!aura.debugging.getValue(), "Autoblock Debugging defaults off");
        ClickGuiState state = new ClickGuiState(Myau.modules(), Myau.properties(), Myau.settings().properties());
        openAura(state);
        openAutoblock(state);
        var layout = state.layout(WIDTH, HEIGHT);
        var debugging = layout.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.PROPERTY
                && c.property() == aura.debugging).findFirst().orElseThrow();
        require(debugging.section().title().equals("Autoblock"), "Debugging belongs to Autoblock");
        render(ui, scene, state, 1, output.resolve("clickgui-debugging-off.png"));
        state.click(layout, debugging.bounds().x() + 20, debugging.bounds().y() + 16, 0);
        require(aura.debugging.getValue(), "Debugging row click changes the ordinary Aura property");
        render(ui, scene, state, 1, output.resolve("clickgui-debugging-on.png"));
        state.releaseInput();
        layout = state.layout(WIDTH, HEIGHT);
        boolean focused = false;
        for (int tab = 0; tab < layout.controls().size(); tab++) {
            state.key('\0', Keyboard.KEY_TAB);
            if (state.hover(debugging) == 1) { focused = true; break; }
        }
        require(focused, "Tab reaches Debugging with shared focus feedback");
        render(ui, scene, state, 1, output.resolve("clickgui-debugging-focus.png"));
        state.key('\0', Keyboard.KEY_SPACE);
        require(!aura.debugging.getValue(), "Space turns focused Debugging off");
        render(ui, scene, state, 1, output.resolve("clickgui-debugging-space-off.png"));
        state.key('\0', Keyboard.KEY_RETURN);
        require(aura.debugging.getValue(), "Enter turns focused Debugging on");
        render(ui, scene, state, 1, output.resolve("clickgui-debugging-enter-on.png"));
        state.releaseInput();
        for (int scale : new int[]{2, 4}) render(ui, scene, state, scale, output.resolve("clickgui-debugging-scale" + scale + ".png"));
        openAutoblock(state);
        require(state.layout(WIDTH, HEIGHT).controls().stream().noneMatch(c -> c.property() == aura.debugging),
                "Collapse hides Debugging input");
        require(aura.debugging.getValue(), "Collapse preserves the saved Debugging property");
        openAutoblock(state);
        require(state.layout(WIDTH, HEIGHT).controls().stream().anyMatch(c -> c.property() == aura.debugging),
                "Reopening restores Debugging input");
        require(!aura.isEnabled(), "Debugging input never toggles Aura");
        aura.debugging.setValue(false);
        state.releaseInput();
    }

    private static void checkModuleOptions(UiRenderer ui, ClickGuiScene scene, Path output) throws Exception {
        ClickGuiState state = new ClickGuiState(Myau.modules(), Myau.properties(), Myau.settings().properties());
        openAura(state);
        var layout = state.layout(WIDTH, HEIGHT);
        render(ui, scene, state, 1, output.resolve("clickgui-bind.png"));
        var bind = control(state, ClickGuiState.Kind.BIND);
        float unboundWidth = bind.bounds().width();
        state.click(state.layout(WIDTH, HEIGHT), bind.bounds().x() + 4, bind.bounds().y() + 12, 0);
        render(ui, scene, state, 1, output.resolve("clickgui-bind-capture.png"));
        require(control(state, ClickGuiState.Kind.BIND).bounds().width() > unboundWidth, "capture label grows its actual button");
        state.key('r', Keyboard.KEY_R);
        render(ui, scene, state, 1, output.resolve("clickgui-bind-bound.png"));
        bind = control(state, ClickGuiState.Kind.BIND);
        require(bind.bounds().width() >= 26, "bound key fits a measured button");
        state.click(state.layout(WIDTH, HEIGHT), bind.bounds().x() + 4, bind.bounds().y() + 12, 0);
        require(!state.key('\0', Keyboard.KEY_ESCAPE), "Escape clears binding without closing GUI");
        require(Myau.modules().getModule("Aura").getKey() == 0, "Escape unbinds an existing key");
        render(ui, scene, state, 1, output.resolve("clickgui-bind.png"));
        var more = control(state, ClickGuiState.Kind.MORE);
        require(more.bounds().x() + more.bounds().width() + 8 <= control(state, ClickGuiState.Kind.BIND).bounds().x(), "More precedes the bind button");
        state.click(state.layout(WIDTH, HEIGHT), more.bounds().x() + 4, more.bounds().y() + 12, 0);
        require(state.options() != null, "More opens shared module settings");
        render(ui, scene, state, 1, output.resolve("clickgui-options.png"));
        require(ui.stats().contains("blur passes 4"), "More performs uniform Figma-radius-20 Gaussian background blur");
        for(var kind:java.util.List.of(ModuleOptionsState.Kind.OVERRIDES,ModuleOptionsState.Kind.EDIT)) {
            var target=state.options().presented(false).controls().stream().filter(c->c.kind()==kind).findFirst().orElseThrow().bounds();
            Path hover=output.resolve("module-options-"+kind.name().toLowerCase()+"-hover.png");
            for(int i=0;i<2;i++)render(ui,scene,state,1,hover,target.x()+target.width()/2,target.y()+target.height()/2);
            var current=state.options().presented(false).controls().stream().filter(c->c.kind()==kind).findFirst().orElseThrow();
            require(state.options().buttonHover(current)>.99f,"Module Options button uses shared hover: "+kind);
        }
        for(int i=0;i<2;i++)render(ui,scene,state,1,output.resolve("clickgui-options.png"));
        var lock=state.options().layout(WIDTH,HEIGHT).controls().stream().filter(c->c.kind()==ModuleOptionsState.Kind.LOCK).findFirst().orElseThrow();
        render(ui,scene,state,1,output.resolve("clickgui-options-lock-hover.png"),lock.bounds().x()+80,lock.bounds().y()+16);
        clickOption(state, ModuleOptionsState.Kind.LOCK);
        require(!Myau.modules().getModule("Aura").isLocked(), "draft lock does not mutate module before Apply");
        clickOption(state, ModuleOptionsState.Kind.EDIT);
        render(ui, scene, state, 1, output.resolve("clickgui-links.png"));
        require(ui.stats().contains("blur passes 12"), "link editor captures its lower composition and scroll edge: " + ui.stats());
        var picker = state.options().layout(WIDTH, HEIGHT);
        float underlyingScroll = state.scroll();
        state.wheel(state.layout(WIDTH, HEIGHT), picker.list().x() + 20, picker.list().y() + 20, 100);
        render(ui,scene,state,1,output.resolve("clickgui-links-scrolled.png"));
        require(state.options().linkPicker().scrollOffset() > 0, "link picker scrolls its module list");
        require(state.scroll() == underlyingScroll, "link picker wheel cannot scroll lower GUI");
        clickOption(state, ModuleOptionsState.Kind.SEARCH);
        state.pasteSearch("Sprint");
        render(ui,scene,state,1,output.resolve("clickgui-links-filtered.png"));
        var choice = state.options().layout(WIDTH, HEIGHT).controls().stream().filter(c -> c.kind() == ModuleOptionsState.Kind.CHOICE
                && c.module().getName().equals("Sprint")).findFirst().orElseThrow();
        state.click(state.layout(WIDTH, HEIGHT), choice.bounds().x() + 4, choice.bounds().y() + 12, 0);
        render(ui, scene, state, 1, output.resolve("clickgui-links-search.png"));
        state.key('\0', Keyboard.KEY_ESCAPE);
        render(ui, scene, state, 1, output.resolve("clickgui-options-selected.png"));
        clickOption(state, ModuleOptionsState.Kind.APPLY);
        var aura = Myau.modules().getModule("Aura");
        var sprint = Myau.modules().getModule("Sprint");
        require(state.options() == null && aura.isLocked(), "Apply saves the lock and closes popup");
        require(Myau.modules().linkedModules(aura).contains(sprint), "Apply saves selected links");
        require(!aura.toggle(), "linked locked group rejects toggle");
        aura.setLocked(false);
        require(aura.toggle() && aura.isEnabled() == sprint.isEnabled(), "linked toggle enables whole group");
        require(sprint.toggle() && !aura.isEnabled() && !sprint.isEnabled(), "reverse linked toggle disables whole group");
        state.click(state.layout(WIDTH, HEIGHT), more.bounds().x() + 4, more.bounds().y() + 12, 0);
        for (int scale : new int[]{2, 4}) render(ui, scene, state, scale, output.resolve("clickgui-options-scale" + scale + ".png"));
        state.releaseInput();
        require(state.options() == null, "closing discards all module popup drafts");
    }

    /** A lost window focus or a resize must not replay the opening transition or drop nested state. */
    private static void checkFocusLoss(UiRenderer ui, ClickGuiScene scene, Path output) throws Exception {
        long now = 20_000_000_000L;
        ClickGuiState state = new ClickGuiState(Myau.modules(), Myau.properties(), Myau.settings().properties());
        state.frame(now, UiMotion.Mode.FULL);
        state.frame(now + 180_000_000L, UiMotion.Mode.FULL);
        openAura(state);
        state.frame(now + 400_000_000L, UiMotion.Mode.FULL);
        var viewport = state.layout(WIDTH, HEIGHT).viewport();
        state.frame(now + 560_000_000L, UiMotion.Mode.FULL);
        var more = control(state, ClickGuiState.Kind.MORE);
        state.click(state.layout(WIDTH, HEIGHT), more.bounds().x() + 4, more.bounds().y() + 12, 0);
        state.frame(now + 760_000_000L, UiMotion.Mode.FULL);
        var options = state.options();
        require(options != null, "More opens before focus loss");
        clickOption(state, ModuleOptionsState.Kind.LOCK);
        require(options.locked(), "draft lock is staged before focus loss");
        state.cancelCapture();
        state.frame(now + 780_000_000L, UiMotion.Mode.FULL);
        require(state.opacity() == 1 && state.offset() == 0, "focus loss must not replay the screen transition");
        require(state.options() == options && options.locked(), "focus loss keeps the open module popup draft");
        require(!Myau.modules().getModule("Aura").isLocked(), "focus loss keeps the draft unsaved");
        renderAt(ui, scene, state, 1, output.resolve("clickgui-focus-loss-options.png"), -1, -1, now + 780_000_000L);
        state.releaseInput();
        require(state.options() == null, "closing discards the kept draft");

        ClickGuiState client = new ClickGuiState(Myau.modules(), Myau.properties(), Myau.settings().properties());
        client.frame(now, UiMotion.Mode.FULL);
        client.frame(now + 180_000_000L, UiMotion.Mode.FULL);
        var category = client.layout(WIDTH, HEIGHT).controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CATEGORY
                && c.index() == ClickGuiState.CLIENT_CATEGORY).findFirst().orElseThrow();
        client.click(client.layout(WIDTH, HEIGHT), category.bounds().x() + 24, category.bounds().y() + 24, 0);
        client.frame(now + 330_000_000L, UiMotion.Mode.FULL);
        var card = client.layout(WIDTH, HEIGHT).controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.CLIENT).findFirst().orElseThrow();
        client.click(client.layout(WIDTH, HEIGHT), card.bounds().x() + 12, card.bounds().y() + 12, 0);
        client.frame(now + 400_000_000L, UiMotion.Mode.FULL);
        require(client.layout(WIDTH, HEIGHT).controls().stream().anyMatch(c -> c.kind() == ClickGuiState.Kind.BACK), "client page opens");
        client.cancelCapture();
        client.frame(now + 420_000_000L, UiMotion.Mode.FULL);
        require(client.opacity() == 1 && client.offset() == 0, "focus loss keeps the client page transition settled");
        require(client.layout(WIDTH, HEIGHT).controls().stream().anyMatch(c -> c.kind() == ClickGuiState.Kind.BACK),
                "focus loss keeps the open client page");
        renderAt(ui, scene, client, 1, output.resolve("clickgui-focus-loss-client-page.png"), -1, -1, now + 420_000_000L);
        client.releaseInput();
    }

    private static ClickGuiState.Control control(ClickGuiState state, ClickGuiState.Kind kind) {
        return state.layout(WIDTH, HEIGHT).controls().stream().filter(c -> c.kind() == kind && c.entry().title().equals("Aura"))
                .findFirst().orElseThrow();
    }

    private static void clickOption(ClickGuiState state, ModuleOptionsState.Kind kind) {
        state.options().present(WIDTH,HEIGHT,state.optionsAppearance().scale());
        var c = state.options().layout(WIDTH, HEIGHT).controls().stream().filter(control -> control.kind() == kind).findFirst().orElseThrow();
        state.click(state.layout(WIDTH,HEIGHT),c.bounds().x()+c.bounds().width()/2,c.bounds().y()+c.bounds().height()/2,0);
    }

    private static void openAura(ClickGuiState state) {
        var layout = state.layout(WIDTH,HEIGHT);
        var control = layout.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.MODULE
                && c.entry().title().equals("Aura")).findFirst().orElseThrow();
        state.click(layout,control.bounds().x()+12,control.bounds().y()+12,1);
    }

    private static void openAutoblock(ClickGuiState state) {
        var layout = state.layout(WIDTH,HEIGHT);
        var control = layout.controls().stream().filter(c -> c.kind() == ClickGuiState.Kind.SECTION
                && c.section().title().equals("Autoblock")).findFirst().orElseThrow();
        state.click(layout,control.bounds().x()+12,control.bounds().y()+12,0);
    }

    private static void render(UiRenderer ui, ClickGuiScene scene, ClickGuiState state, int guiScale, Path file) throws Exception {
        render(ui,scene,state,guiScale,file,-1,-1);
    }
    private static void render(UiRenderer ui, ClickGuiScene scene, ClickGuiState state, int guiScale, Path file, float mouseX, float mouseY) throws Exception {
        renderAt(ui,scene,state,guiScale,file,mouseX,mouseY,probeTime+=500_000_000L);
    }
    private static void renderAt(UiRenderer ui,ClickGuiScene scene,ClickGuiState state,float guiScale,Path file,float mouseX,float mouseY,long now) throws Exception {
        GL11.glClearColor(.035f, .04f, .07f, 1);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        float fit = ClickGuiState.fit(WIDTH / (float) guiScale, HEIGHT / (float) guiScale);
        float width = WIDTH / (guiScale * fit), height = HEIGHT / (guiScale * fit);
        ui.enterSurface(UiRenderer.Surface.SCREEN, state);
        try {
            ui.beginFrame(WIDTH, HEIGHT, width, height);
            try {ui.beginComposite(state.opacity());scene.render(ui,state,scene.layout(ui,state,width,height),mouseX,mouseY,now);verifyOptionButtons(ui,state);ui.endComposite();}
            finally { ui.endFrame(); }
        } finally { ui.leaveSurface(); }
        int error = GL11.glGetError();
        require(error == GL11.GL_NO_ERROR, "GL error after " + file + ": " + Integer.toHexString(error));
        ByteBuffer pixels = BufferUtils.createByteBuffer(WIDTH * HEIGHT * 4);
        GL11.glReadPixels(0, 0, WIDTH, HEIGHT, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        int bright=0,cutoff=Math.round(150*state.opacity());
        for (int y = 0; y < HEIGHT; y++) for (int x = 0; x < WIDTH; x++) {
            int at = ((HEIGHT - 1 - y) * WIDTH + x) * 4;
            int r = pixels.get(at) & 255, g = pixels.get(at + 1) & 255, b = pixels.get(at + 2) & 255;
            image.setRGB(x, y, 0xff000000 | r << 16 | g << 8 | b);
            if(r>cutoff && g>cutoff && b>cutoff) bright++;
        }
        require(state.opacity()<.1f || bright>200,"visible fonts/icons in "+file);
        ImageIO.write(image, "png", file.toFile());
    }

    private static void unchangedOutside(Path before,Path after,myau.render.ui.UiRect bounds) throws Exception {
        BufferedImage a=ImageIO.read(before.toFile()),b=ImageIO.read(after.toFile());
        int changed=0;
        for(int y=0;y<HEIGHT;y++) for(int x=0;x<WIDTH;x++) {
            boolean within=x>=bounds.x()-8&&x<=bounds.x()+bounds.width()+8&&y>=bounds.y()-8&&y<=bounds.y()+bounds.height()+8;
            if(!within && a.getRGB(x,y)!=b.getRGB(x,y)) changed++;
        }
        require(changed==0,"ineligible hover must not add a tooltip outside its control: "+changed);
    }
    private static void checkMotion(UiRenderer ui,Path output) throws Exception {
        for(float scale:new float[]{1,1.25f,2}) {
            ClickGuiState state=new ClickGuiState(Myau.modules(),Myau.properties(),Myau.settings().properties());
            ClickGuiScene scene=new ClickGuiScene();long now=10_000_000_000L;
            state.frame(now,UiMotion.Mode.FULL);
            renderAt(ui,scene,state,scale,output.resolve("motion-"+scale+"-opening.png"),-1,-1,now);
            state.frame(now+90_000_000L,UiMotion.Mode.FULL);
            renderAt(ui,scene,state,scale,output.resolve("motion-"+scale+"-midpoint.png"),-1,-1,now+90_000_000L);
            state.frame(now+180_000_000L,UiMotion.Mode.FULL);openAura(state);
            state.frame(now+290_000_000L,UiMotion.Mode.FULL);
            renderAt(ui,scene,state,scale,output.resolve("motion-"+scale+"-expanding.png"),-1,-1,now+290_000_000L);
            openAura(state);state.frame(now+345_000_000L,UiMotion.Mode.FULL);
            renderAt(ui,scene,state,scale,output.resolve("motion-"+scale+"-reversal.png"),-1,-1,now+345_000_000L);
            state.frame(now+600_000_000L,UiMotion.Mode.FULL);openAura(state);
            state.frame(now+820_000_000L,UiMotion.Mode.FULL);
            var l=state.layout(WIDTH,HEIGHT);
            state.frame(now+940_000_000L,UiMotion.Mode.FULL);l=state.layout(WIDTH,HEIGHT);
            var more=control(state,ClickGuiState.Kind.MORE);state.click(l,more.bounds().x()+8,more.bounds().y()+12,0);
            state.frame(now+1_030_000_000L,UiMotion.Mode.FULL);
            renderAt(ui,scene,state,scale,output.resolve("motion-"+scale+"-options-midpoint.png"),-1,-1,now+1_030_000_000L);
            state.frame(now+1_120_000_000L,UiMotion.Mode.FULL);clickOption(state,ModuleOptionsState.Kind.EDIT);
            state.frame(now+1_210_000_000L,UiMotion.Mode.FULL);
            renderAt(ui,scene,state,scale,output.resolve("motion-"+scale+"-nested-midpoint.png"),-1,-1,now+1_210_000_000L);
            state.frame(now+1_300_000_000L,UiMotion.Mode.FULL);
            renderAt(ui,scene,state,scale,output.resolve("motion-"+scale+"-settled.png"),-1,-1,now+1_300_000_000L);
            require(ui.compositionTargets()<=4,"bounded group targets");
        }
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
